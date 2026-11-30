package com.study.pompidou.repo

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

/**
 * 뱃지(ERC-721) 발급 상태를 PostgreSQL 에 기록한다.
 *
 * 기본키를 "contractAddress|visitorAddress" 합성 키로 쓴다 — visitorAddress
 * 단독 키였다면, ExhibitionBadge 가 재배포됐을 때 옛 컨트랙트에 대해 쌓인
 * CONFIRMED 행이 새 컨트랙트에서의 발급 시도까지 "이미 발급됨"으로 막아버린다
 * (VisitRecordEntity 를 contractAddress 로도 스코핑한 것과 같은 이유 — 3주차
 * "배포 = 새 컨트랙트"). "1인 1뱃지"는 컨트랙트 한 배포본 안에서의 규칙이지
 * 모든 배포 이력을 통틀어 전역으로 적용되는 규칙이 아니다.
 */
@Entity
@Table(name = "badge_record")
class BadgeRecordEntity(

    /** "contractAddress|visitorAddress" (둘 다 소문자) — BadgeLedger.compositeId() 가 만든다. */
    @Id
    @Column(name = "id", length = 90, nullable = false)
    val id: String,

    @Column(name = "visitor_address", length = 42, nullable = false)
    val visitorAddress: String,

    @Column(name = "contract_address", length = 42, nullable = false)
    var contractAddress: String,

    @Column(name = "tx_hash", length = 66, nullable = false)
    var txHash: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 16, nullable = false)
    var status: BadgeStatus,

    /** ExhibitionBadge.badgeOf(visitor) 로 발급 직후 다시 조회해 채운다 — mint() 트랜잭션 자체는 반환값을 못 읽기 때문. */
    @Column(name = "token_id")
    var tokenId: Long? = null,

    @Column(name = "block_number")
    var blockNumber: Long? = null,

    @Column(name = "gas_used")
    var gasUsed: Long? = null,

    @Column(name = "revert_reason", length = 255)
    var revertReason: String? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now(),
) {
    protected constructor() : this(
        id = "",
        visitorAddress = "",
        contractAddress = "",
        txHash = "",
        status = BadgeStatus.UNKNOWN,
    )
}

enum class BadgeStatus { SUBMITTED, CONFIRMED, REVERTED, UNKNOWN }
