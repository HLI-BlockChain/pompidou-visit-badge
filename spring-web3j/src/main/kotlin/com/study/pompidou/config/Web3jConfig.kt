package com.study.pompidou.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.web3j.crypto.Credentials
import org.web3j.protocol.Web3j
import org.web3j.protocol.http.HttpService
import org.web3j.tx.RawTransactionManager
import org.web3j.tx.TransactionManager
import org.web3j.tx.response.PollingTransactionReceiptProcessor

/**
 * Web3j 클라이언트 + 체크인 백엔드(operator) 지갑 설정.
 * blockchain-java-basics 4주차 Web3jConfig 와 같은 구성이다.
 */
@Configuration
class Web3jConfig(private val props: ChainProperties) {

    /** JSON-RPC 클라이언트. 체인 상태를 읽는 모든 서비스가 이걸 쓴다. */
    @Bean
    fun web3j(): Web3j = Web3j.build(HttpService(props.rpcUrl))

    /** 체크인·뱃지 발급 트랜잭션에 전부 서명하는 operator 지갑. */
    @Bean
    fun credentials(): Credentials = Credentials.create(props.privateKey)

    /**
     * 빈 이름을 "transactionManager" 로 두면 안 된다 — PostgreSQL 을 붙이면서
     * Spring 이 자동 등록하는 JPA 의 PlatformTransactionManager(DB 트랜잭션)
     * 와 이름이 충돌한다(4주차 §9 에서 실제로 겪은 버그). "체인 트랜잭션"과
     * "DB 트랜잭션"은 완전히 다른 보장을 가진 별개의 개념이라는 점이
     * 빈 이름 충돌이라는 형태로 그대로 드러난다.
     */
    @Bean
    fun web3jTransactionManager(web3j: Web3j, credentials: Credentials): TransactionManager =
        RawTransactionManager(
            web3j,
            credentials,
            props.chainId,
            PollingTransactionReceiptProcessor(
                web3j,
                props.receiptPollIntervalMs,
                props.receiptPollAttempts,
            ),
        )
}
