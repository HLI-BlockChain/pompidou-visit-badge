package com.study.pompidou.service

import com.study.pompidou.repo.BadgeRecordEntity
import com.study.pompidou.repo.BadgeRecordRepository
import com.study.pompidou.repo.BadgeStatus
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 담당 C 몫 — 뱃지 발급 트랜잭션 상태를 PostgreSQL 에 영속화한다. VisitLedger 와
 * 같은 패턴이다. "contractAddress|visitorAddress" 합성 키를 쓰는 이유는
 * BadgeRecordEntity 의 클래스 주석 참고 — ExhibitionBadge 재배포 시 옛 기록이
 * 새 컨트랙트에서의 발급을 막지 않게 하기 위해서다.
 */
@Service
class BadgeLedger(private val repo: BadgeRecordRepository) {

    private fun compositeId(contractAddress: String, visitorAddress: String): String =
        "${contractAddress.lowercase()}|${visitorAddress.lowercase()}"

    @Transactional
    fun save(visitorAddress: String, contractAddress: String, txHash: String, status: BadgeStatus): BadgeRecordEntity =
        repo.save(
            BadgeRecordEntity(
                id = compositeId(contractAddress, visitorAddress),
                visitorAddress = visitorAddress.lowercase(),
                contractAddress = contractAddress,
                txHash = txHash,
                status = status,
            )
        )

    @Transactional
    fun update(visitorAddress: String, contractAddress: String, transform: (BadgeRecordEntity) -> Unit): BadgeRecordEntity {
        val id = compositeId(contractAddress, visitorAddress)
        val entity = repo.findById(id).orElseThrow {
            IllegalStateException("badge ledger 에 없는 기록을 갱신하려 했다: $id")
        }
        transform(entity)
        entity.updatedAt = Instant.now()
        return repo.save(entity)
    }

    @Transactional(readOnly = true)
    fun find(visitorAddress: String, contractAddress: String): BadgeRecordEntity? =
        repo.findById(compositeId(contractAddress, visitorAddress)).orElse(null)
}
