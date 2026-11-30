package com.study.pompidou.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * application.yml 의 chain.* 설정 (blockchain-java-basics 4주차와 동일한 구조).
 *
 * 개인키가 설정 파일에 있는 건 로컬 실습이라서다. 운영에서는 HSM 이나
 * KMS 로 빼야 한다 — 이 지갑이 바로 QR 체크인과 뱃지 발급을 모두 서명하는
 * "operator" 지갑이라, 유출되면 누구나 가짜 입장 기록과 가짜 뱃지를
 * 찍어낼 수 있게 된다.
 */
@ConfigurationProperties(prefix = "chain")
data class ChainProperties(
    val rpcUrl: String,
    val chainId: Long,
    val privateKey: String,
    val receiptPollIntervalMs: Long = 300,
    val receiptPollAttempts: Int = 40,
)
