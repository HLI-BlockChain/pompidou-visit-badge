package com.study.pompidou.service

import java.security.MessageDigest
import java.util.UUID
import org.springframework.stereotype.Component
import org.web3j.utils.Numeric

/**
 * QR 토큰 한 장의 지문(visitHash)을 만든다. 1주차 Hashes.sha256 과 원리가
 * 같다 — SHA-256 은 결과가 정확히 32바이트라서 Solidity bytes32 에
 * 변환 없이 그대로 들어간다(4주차 DocumentHasher 와 같은 이유).
 *
 * 2주차 "서명 대상 직렬화"의 교훈을 그대로 가져왔다 — 필드를 구분자
 * 없이 이어 붙이면 서로 다른 입력이 같은 바이트열이 될 수 있다. 그래서
 * 값에 등장할 수 없는 ASCII Unit Separator 로 필드를 나눈다.
 */
@Component
class VisitHasher {

    private val sep = '\u001F'

    /** QR 한 장을 새로 발급할 때 쓰는 1회용 토큰. 같은 관람객·같은 전시라도 nonce 가 다르면 전혀 다른 해시가 된다. */
    fun newNonce(): String = UUID.randomUUID().toString()

    fun visitHash(visitorAddress: String, exhibitionId: String, nonce: String): ByteArray {
        val payload = listOf(visitorAddress.lowercase(), exhibitionId, nonce).joinToString(sep.toString())
        return MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
    }

    fun toHex(hash: ByteArray): String = Numeric.toHexString(hash)

    fun fromHex(hex: String): ByteArray {
        val bytes = Numeric.hexStringToByteArray(hex)
        require(bytes.size == 32) { "visitHash 는 32바이트(64자리 16진수)여야 한다. 받은 크기=${bytes.size}" }
        return bytes
    }
}
