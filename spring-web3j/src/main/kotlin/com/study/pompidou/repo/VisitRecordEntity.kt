package com.study.pompidou.repo

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 담당 C(PostgreSQL · 트랜잭션 상태 관리)의 체크인 원장.
 *
 * ⚠ 이 테이블에 들어가는 건 "체인 데이터"가 아니라 "우리가 체인에 무엇을
 * 보냈고 그 결과가 어떻게 됐는지"에 대한 우리 쪽 기록이다(4주차
 * DocumentRecordEntity 와 같은 설계). 진실의 원천은 여전히 VisitRegistry.sol
 * 이고, 이 테이블이 체인과 어긋나면 체인이 맞다.
 *
 * visitHash 를 기본키로 쓰는 이유 — VisitRegistry.sol 자체가 "같은 해시는
 * 한 번만 등록 가능"을 강제하므로, 우리 쪽 테이블도 같은 제약을 걸어 두면
 * 체인과 DB가 같은 규칙을 공유하게 된다.
 */
@Entity
@Table(name = "visit_record")
class VisitRecordEntity(

    /** "0x" + 64자리 16진수(SHA-256) — visitorAddress|exhibitionId|nonce 의 지문. QR 한 장과 1:1 대응. */
    @Id
    @Column(name = "visit_hash", length = 66, nullable = false)
    val visitHash: String,

    @Column(name = "contract_address", length = 42, nullable = false)
    var contractAddress: String,

    /** 영수증이 아니라 접수증. awaitReceipt 보다 먼저 저장되는 값. */
    @Column(name = "tx_hash", length = 66, nullable = false)
    var txHash: String,

    /** register() 를 실제로 호출한 체크인 백엔드(operator) 지갑. */
    @Column(name = "registrant", length = 42, nullable = false)
    var registrant: String,

    /** 관람객 지갑 주소. "누가 봤는가"는 해시 안이 아니라 이 칼럼에서 조회한다(3주차: 체인엔 WHERE 가 없다). */
    @Column(name = "visitor_address", length = 42, nullable = false)
    var visitorAddress: String,

    /** 체크인한 전시 코드. BadgeService 의 완주 판정 집계 키. */
    @Column(name = "exhibition_id", length = 64, nullable = false)
    var exhibitionId: String,

    /** SUBMITTED → CONFIRMED/REVERTED, 혹은 → UNKNOWN. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 16, nullable = false)
    var status: VisitTxStatus,

    @Column(name = "block_number")
    var blockNumber: Long? = null,

    @Column(name = "gas_used")
    var gasUsed: Long? = null,

    /** register() 가 revert 됐을 때의 사유. 보통 "Visit already registered." — 동일 QR 중복 입장 시도. */
    @Column(name = "revert_reason", length = 255)
    var revertReason: String? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now(),
) {
    /** JPA/Hibernate 가 프록시를 만들 때 쓰는 생성자. kotlin-jpa 플러그인이 자동으로 채워 준다. */
    protected constructor() : this(
        visitHash = "",
        contractAddress = "",
        txHash = "",
        registrant = "",
        visitorAddress = "",
        exhibitionId = "",
        status = VisitTxStatus.UNKNOWN,
    )
}

/**
 * SUBMITTED  해시만 받고 영수증 대기 중 (멤풀에 있을 수 있음)
 * CONFIRMED  영수증 status=0x1 — 체인에 실제로 등록됨 (= 입장 승인)
 * REVERTED   영수증 status=0x0 — 보통 "같은 QR 재스캔(중복 입장 시도)"
 * UNKNOWN    영수증 polling 타임아웃. 제출 여부조차 불확실.
 *            ⚠ 이 상태는 자동 재시도하면 안 된다.
 */
enum class VisitTxStatus { SUBMITTED, CONFIRMED, REVERTED, UNKNOWN }
