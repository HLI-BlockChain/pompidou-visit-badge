package com.study.pompidou.service

import com.study.pompidou.config.BadgeProperties
import com.study.pompidou.config.ChainProperties
import com.study.pompidou.repo.BadgeRecordEntity
import com.study.pompidou.repo.BadgeStatus
import java.math.BigInteger
import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service
import org.web3j.abi.FunctionEncoder
import org.web3j.abi.datatypes.generated.Uint256
import org.web3j.crypto.Credentials
import org.web3j.crypto.RawTransaction
import org.web3j.crypto.TransactionEncoder
import org.web3j.protocol.Web3j
import org.web3j.protocol.core.DefaultBlockParameterName
import org.web3j.protocol.core.methods.request.Transaction
import org.web3j.utils.Numeric

/**
 * 전시 "도장깨기" 완주 판정 + 뱃지(ERC-721, ExhibitionBadge.sol) 발급.
 *
 * 완주 판정은 체인이 아니라 여기(PostgreSQL 집계, 담당 C)에서 한다 —
 * "VisitRegistry 체크인 기록 중 CONFIRMED 상태의 exhibitionId 가 필수
 * 목록(badge.required-exhibitions)을 전부 포함하는가"는 SQL 이 체인보다
 * 압도적으로 싸고 빠르다(3주차: 체인에는 WHERE 가 없다). 체인(mint)은
 * 그 판정 결과를 실행하고 "1인 1뱃지"만 최종 방어한다.
 */
@Service
class BadgeService(
    private val web3j: Web3j,
    private val codec: ContractCodec,
    private val tx: ChainTxGateway,
    private val chainProps: ChainProperties,
    private val badgeProps: BadgeProperties,
    private val registry: VisitRegistryService,
    private val badges: BadgeLedger,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val bytecode: String by lazy {
        "0x" + ClassPathResource("contracts/ExhibitionBadge.bin").inputStream
            .bufferedReader().readText().trim()
    }

    fun deploy(deployer: Credentials): String {
        val nonce = web3j.ethGetTransactionCount(deployer.address, DefaultBlockParameterName.PENDING)
            .send().transactionCount
        val gasPrice = web3j.ethGasPrice().send().gasPrice

        val raw = RawTransaction.createContractTransaction(
            nonce, gasPrice, BigInteger.valueOf(1_500_000), BigInteger.ZERO, bytecode,
        )
        val signed = TransactionEncoder.signMessage(raw, chainProps.chainId, deployer)
        val hash = tx.sendRaw(Numeric.toHexString(signed))

        val receipt = tx.requireSuccess(tx.awaitReceipt(hash))
        val address = receipt.contractAddress ?: error("배포 영수증에 contractAddress 가 없다.")
        log.info("ExhibitionBadge 배포 완료 address={} gasUsed={}", address, receipt.gasUsed)
        return address
    }

    data class Progress(
        val visitorAddress: String,
        val completed: Set<String>,
        val required: Set<String>,
        val missing: Set<String>,
        val eligible: Boolean,
        val hasBadge: Boolean,
        val tokenId: Long?,
    )

    /** 지금까지의 체크인 기록만으로 진행 상황(스탬프 투어 현황)을 계산한다. 가스가 들지 않는다 — 전부 DB 조회다. */
    fun progressOf(visitorAddress: String): Progress {
        val visitRegistryAddress = DeployedContracts.visitRegistry
            ?: error("아직 VisitRegistry 가 배포되지 않았다. POST /api/checkins/deploy 를 먼저 호출할 것.")
        val completed = registry.confirmedExhibitionsOf(visitorAddress, visitRegistryAddress)
        val required = badgeProps.requiredExhibitions.toSet()
        val missing = required - completed
        val record = DeployedContracts.exhibitionBadge?.let { badges.find(visitorAddress, it) }
        return Progress(
            visitorAddress = visitorAddress,
            completed = completed,
            required = required,
            missing = missing,
            eligible = missing.isEmpty(),
            hasBadge = record?.status == BadgeStatus.CONFIRMED,
            tokenId = record?.tokenId,
        )
    }

    enum class IssueResult { NOT_ELIGIBLE, ALREADY_ISSUED, ISSUED, FAILED }

    /**
     * 완주 조건을 만족하면 뱃지를 발급한다. 멱등적이다 — 이미 뱃지가 있으면
     * 다시 mint 를 시도하지 않고 ALREADY_ISSUED 를 돌려준다. (설령 이 체크를
     * 건너뛰어도 ExhibitionBadge.sol 의 `require(badgeOf[visitor] == 0)` 이
     * 최종 방어선이다 — VisitRegistry 의 중복 입장 방지와 같은 이중 방어 구조.)
     *
     * hasBadge 판정은 여기서 받은 `contract` 파라미터 기준으로 다시 확인한다 —
     * progressOf() 의 DeployedContracts 참조와는 별개로, "지금 mint 하려는
     * 바로 그 컨트랙트"에 이미 발급된 적이 있는지를 확인해야 하기 때문이다.
     */
    fun tryIssueBadge(contract: String, operator: Credentials, visitorAddress: String): Pair<IssueResult, BadgeRecordEntity?> {
        val visitRegistryAddress = DeployedContracts.visitRegistry
            ?: error("아직 VisitRegistry 가 배포되지 않았다. POST /api/checkins/deploy 를 먼저 호출할 것.")
        val completed = registry.confirmedExhibitionsOf(visitorAddress, visitRegistryAddress)
        val eligible = completed.containsAll(badgeProps.requiredExhibitions)
        if (!eligible) return IssueResult.NOT_ELIGIBLE to null

        val existing = badges.find(visitorAddress, contract)
        if (existing?.status == BadgeStatus.CONFIRMED) return IssueResult.ALREADY_ISSUED to existing

        val data = codec.encodeMintBadge(visitorAddress)
        val nonce = web3j.ethGetTransactionCount(operator.address, DefaultBlockParameterName.PENDING)
            .send().transactionCount
        val gasPrice = web3j.ethGasPrice().send().gasPrice
        val gasLimit = BigInteger.valueOf(200_000)

        val raw = RawTransaction.createTransaction(nonce, gasPrice, gasLimit, contract, BigInteger.ZERO, data)
        val signed = TransactionEncoder.signMessage(raw, chainProps.chainId, operator)
        val txHash = tx.sendRaw(Numeric.toHexString(signed))

        badges.save(visitorAddress, contract, txHash, BadgeStatus.SUBMITTED)

        val receipt = try {
            tx.awaitReceipt(txHash)
        } catch (e: IllegalStateException) {
            log.warn("뱃지 영수증 미도착 — visitor={} txHash={} 를 UNKNOWN 으로 남긴다", visitorAddress, txHash)
            return IssueResult.FAILED to badges.update(visitorAddress, contract) { it.status = BadgeStatus.UNKNOWN }
        }

        if (!tx.isSuccess(receipt)) {
            val reason = runCatching { tx.revertReasonOf(receipt, data) }.getOrNull()
            val entity = badges.update(visitorAddress, contract) {
                it.status = BadgeStatus.REVERTED
                it.gasUsed = receipt.gasUsed.toLong()
                it.revertReason = reason
            }
            return IssueResult.FAILED to entity
        }

        val tokenId = fetchBadgeOf(contract, visitorAddress)
        val entity = badges.update(visitorAddress, contract) {
            it.status = BadgeStatus.CONFIRMED
            it.tokenId = tokenId
            it.blockNumber = receipt.blockNumber.toLong()
            it.gasUsed = receipt.gasUsed.toLong()
        }
        return IssueResult.ISSUED to entity
    }

    /** mint() 는 트랜잭션이라 반환값을 직접 못 읽는다 — badgeOf(visitor) 를 eth_call 로 다시 물어본다. */
    private fun fetchBadgeOf(contract: String, visitorAddress: String): Long {
        val fn = codec.badgeOfFunction(visitorAddress)
        val resp = web3j.ethCall(
            Transaction.createEthCallTransaction(null, contract, FunctionEncoder.encode(fn)),
            DefaultBlockParameterName.LATEST,
        ).send()
        val decoded = codec.decodeAll(fn, resp.value)
        return (decoded[0] as Uint256).value.toLong()
    }
}
