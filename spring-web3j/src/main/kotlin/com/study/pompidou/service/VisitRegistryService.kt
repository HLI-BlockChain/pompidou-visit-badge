package com.study.pompidou.service

import com.study.pompidou.config.ChainProperties
import com.study.pompidou.repo.VisitRecordEntity
import com.study.pompidou.repo.VisitTxStatus
import java.math.BigInteger
import org.slf4j.LoggerFactory
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Service
import org.web3j.abi.FunctionEncoder
import org.web3j.abi.datatypes.Address
import org.web3j.abi.datatypes.Bool
import org.web3j.abi.datatypes.generated.Uint256
import org.web3j.crypto.Credentials
import org.web3j.crypto.RawTransaction
import org.web3j.crypto.TransactionEncoder
import org.web3j.protocol.Web3j
import org.web3j.protocol.core.DefaultBlockParameterName
import org.web3j.protocol.core.methods.request.Transaction
import org.web3j.utils.Numeric

/**
 * 전시 관람 인증 "도장깨기" 의 핵심 서비스 — QR 스캔 한 건을
 * VisitRegistry.sol 에 등록하고, 등록 여부로 중복 입장을 판정한다.
 * 패턴은 4주차 DocumentRegistryService 와 같다 — 배포 / 상태 변경(register)
 * / 읽기(verify), 그리고 **영수증을 기다리기 전에 txHash 를 먼저 저장**하는
 * 순서까지 동일하다.
 *
 * 역할 분담
 *   A  contracts/VisitRegistry.sol        — 온체인 저장 규칙
 *   B  이 서비스 + web/CheckInController   — Web3j 연동, QR 검증
 *   C  repo/VisitRecordEntity + PostgreSQL — 체크인 상태 영속화 (VisitLedger)
 */
@Service
class VisitRegistryService(
    private val web3j: Web3j,
    private val codec: ContractCodec,
    private val tx: ChainTxGateway,
    private val props: ChainProperties,
    private val ledger: VisitLedger,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private val bytecode: String by lazy {
        "0x" + ClassPathResource("contracts/VisitRegistry.bin").inputStream
            .bufferedReader().readText().trim()
    }

    // ------------------------------------------------------------- 배포

    fun deploy(deployer: Credentials): String {
        val nonce = web3j.ethGetTransactionCount(deployer.address, DefaultBlockParameterName.PENDING)
            .send().transactionCount
        val gasPrice = web3j.ethGasPrice().send().gasPrice

        val raw = RawTransaction.createContractTransaction(
            nonce, gasPrice, BigInteger.valueOf(1_000_000), BigInteger.ZERO, bytecode,
        )
        val signed = TransactionEncoder.signMessage(raw, props.chainId, deployer)
        val hash = tx.sendRaw(Numeric.toHexString(signed))

        val receipt = tx.requireSuccess(tx.awaitReceipt(hash))
        val address = receipt.contractAddress ?: error("배포 영수증에 contractAddress 가 없다.")
        log.info("VisitRegistry 배포 완료 address={} gasUsed={}", address, receipt.gasUsed)
        return address
    }

    // -------------------------------------------------------- 체크인 (TX)

    /**
     * QR 스캔 한 건을 체인에 등록한다.
     *
     * 순서가 중요하다 — ① 서명 → ② 전송(txHash 받음) → ③ **ledger 에 SUBMITTED
     * 로 즉시 저장** → ④ 영수증 대기 → ⑤ 결과에 따라 CONFIRMED/REVERTED/UNKNOWN
     * 으로 갱신. ③을 ④보다 먼저 하는 이유 — 영수증을 기다리는 동안(④) 서버가
     * 죽어도 ③에서 저장해 둔 txHash 로 나중에 "진짜로 들어갔는지" 확인할 수 있다.
     */
    fun register(
        contract: String,
        operator: Credentials,
        visitHash: ByteArray,
        visitorAddress: String,
        exhibitionId: String,
    ): VisitRecordEntity {
        val visitHashHex = Numeric.toHexString(visitHash)
        val data = codec.encodeRegisterVisit(visitHash)

        val nonce = web3j.ethGetTransactionCount(operator.address, DefaultBlockParameterName.PENDING)
            .send().transactionCount
        val gasPrice = web3j.ethGasPrice().send().gasPrice
        val gasLimit = estimateGas(operator.address, contract, data)

        val raw = RawTransaction.createTransaction(nonce, gasPrice, gasLimit, contract, BigInteger.ZERO, data)
        val signed = TransactionEncoder.signMessage(raw, props.chainId, operator)
        val txHash = tx.sendRaw(Numeric.toHexString(signed))

        ledger.save(
            visitHash = visitHashHex,
            contractAddress = contract,
            txHash = txHash,
            registrant = operator.address,
            visitorAddress = visitorAddress,
            exhibitionId = exhibitionId,
            status = VisitTxStatus.SUBMITTED,
        )

        val receipt = try {
            tx.awaitReceipt(txHash)
        } catch (e: IllegalStateException) {
            log.warn("영수증 미도착 — visitHash={} txHash={} 를 UNKNOWN 으로 남긴다", visitHashHex, txHash)
            return ledger.update(visitHashHex) { it.status = VisitTxStatus.UNKNOWN }
        }

        return if (tx.isSuccess(receipt)) {
            ledger.update(visitHashHex) {
                it.status = VisitTxStatus.CONFIRMED
                it.blockNumber = receipt.blockNumber.toLong()
                it.gasUsed = receipt.gasUsed.toLong()
            }
        } else {
            // 가장 흔한 revert 사유 — "Visit already registered." = 동일 QR 중복 입장 시도
            val reason = runCatching { tx.revertReasonOf(receipt, data) }.getOrNull()
            ledger.update(visitHashHex) {
                it.status = VisitTxStatus.REVERTED
                it.gasUsed = receipt.gasUsed.toLong()
                it.revertReason = reason
            }
        }
    }

    private fun estimateGas(from: String, to: String, data: String): BigInteger {
        val call = Transaction.createEthCallTransaction(from, to, data)
        val resp = web3j.ethEstimateGas(call).send()
        if (resp.hasError()) {
            log.debug("가스 추정 실패(revert 예상) — 기본값 사용: {}", resp.error.message)
            return BigInteger.valueOf(150_000)
        }
        return resp.amountUsed.multiply(BigInteger.valueOf(120)).divide(BigInteger.valueOf(100))
    }

    // --------------------------------------------------- 검증 (eth_call)

    data class VerifyResult(
        val exists: Boolean,
        val registrant: String,
        val registeredAt: BigInteger,
        val blockNumber: BigInteger,
    )

    /** visitHash 로 등록 여부를 확인한다. 가스가 들지 않는다 — exists=true 면 "이 QR 은 이미 입장에 쓰였다"는 뜻이다. */
    fun verify(contract: String, visitHash: ByteArray): VerifyResult {
        val fn = codec.verifyVisitFunction(visitHash)
        val raw = callFunction(contract, FunctionEncoder.encode(fn))
        val decoded = codec.decodeAll(fn, raw)
        return VerifyResult(
            exists = (decoded[0] as Bool).value,
            registrant = (decoded[1] as Address).value,
            registeredAt = (decoded[2] as Uint256).value,
            blockNumber = (decoded[3] as Uint256).value,
        )
    }

    private fun callFunction(contract: String, data: String): String {
        val resp = web3j.ethCall(
            Transaction.createEthCallTransaction(null, contract, data),
            DefaultBlockParameterName.LATEST,
        ).send()
        if (resp.isReverted) error("eth_call revert: ${resp.revertReason}")
        return resp.value
    }

    // ---------------------------------------------------------- 원장 조회

    /** PostgreSQL 에 쌓인 "우리 쪽 기록"만 조회한다. 체인을 다시 묻지 않는다 — 가스도 네트워크 호출도 없다. */
    fun ledgerOf(visitHashHex: String): VisitRecordEntity? = ledger.find(visitHashHex)

    /** 이 관람객이 지금 살아있는 컨트랙트 기준 CONFIRMED 로 체크인한 전시 ID 집합. 뱃지 완주 판정(BadgeService)의 입력이다. */
    fun confirmedExhibitionsOf(visitorAddress: String, contractAddress: String): Set<String> =
        ledger.confirmedExhibitionsOf(visitorAddress, contractAddress)
}
