package com.study.pompidou.service

import com.study.pompidou.config.ChainProperties
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.web3j.protocol.Web3j
import org.web3j.protocol.core.DefaultBlockParameter
import org.web3j.protocol.core.methods.request.Transaction
import org.web3j.protocol.core.methods.response.TransactionReceipt

/**
 * 원시 트랜잭션 전송 + 영수증 대기를 담당하는 공통 게이트웨이.
 * 4주차 ValueTransferService 의 sendRaw/awaitReceipt 부분만 남긴 것이다 —
 * 이 프로젝트에는 "값 전송" 기능이 없고 컨트랙트 호출(register/mint)만
 * 있어서 이름을 그 용도에 맞게 바꿨다.
 */
@Service
class ChainTxGateway(
    private val web3j: Web3j,
    private val props: ChainProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * 서명된 raw 트랜잭션을 전송한다. 돌려주는 건 영수증이 아니라 접수증(txHash) —
     * 이 값을 받는 즉시 저장해야(VisitLedger/BadgeLedger) 서버가 죽어도
     * "보냈다"는 사실만큼은 복구할 수 있다.
     */
    fun sendRaw(rawTransaction: String): String {
        val resp = web3j.ethSendRawTransaction(rawTransaction).send()
        if (resp.hasError()) {
            throw IllegalStateException("제출 거부: ${resp.error.message}")
        }
        log.debug("제출됨 txHash={}", resp.transactionHash)
        return resp.transactionHash
    }

    /** 영수증을 기다린다. 블로킹이다 — 실제 네트워크에서는 워커 스레드에서 불러야 한다. */
    fun awaitReceipt(txHash: String): TransactionReceipt {
        repeat(props.receiptPollAttempts) {
            val r = web3j.ethGetTransactionReceipt(txHash).send().transactionReceipt
            if (r.isPresent) return r.get()
            Thread.sleep(props.receiptPollIntervalMs)
        }
        throw IllegalStateException("영수증 미도착 — 상태를 UNKNOWN 으로 두고 사람이 확인해야 한다. txHash=$txHash")
    }

    /** ⚠ require 실패(revert)는 예외로 오지 않는다. status 필드를 반드시 확인해야 한다. */
    fun isSuccess(receipt: TransactionReceipt): Boolean = receipt.status == "0x1"

    fun requireSuccess(receipt: TransactionReceipt): TransactionReceipt {
        check(isSuccess(receipt)) {
            "트랜잭션이 revert 됨. txHash=${receipt.transactionHash} gasUsed=${receipt.gasUsed}"
        }
        return receipt
    }

    /** revert 사유를 알아낸다 — 같은 입력으로 그 블록 시점을 되감아 eth_call 을 다시 실행한다. */
    fun revertReasonOf(receipt: TransactionReceipt, originalCallData: String): String? {
        if (isSuccess(receipt)) return null
        val call = Transaction.createEthCallTransaction(receipt.from, receipt.to, originalCallData)
        val resp = web3j.ethCall(call, DefaultBlockParameter.valueOf(receipt.blockNumber)).send()
        return if (resp.isReverted) resp.revertReason else null
    }
}
