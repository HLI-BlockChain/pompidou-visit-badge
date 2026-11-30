package com.study.pompidou.service

import com.study.pompidou.repo.VisitRecordEntity
import com.study.pompidou.repo.VisitRecordRepository
import com.study.pompidou.repo.VisitTxStatus
import java.time.Instant
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 담당 C 몫 — 체크인 트랜잭션 상태를 PostgreSQL 에 영속화한다(4주차
 * DocumentLedger 와 같은 역할 분담).
 *
 * DB 트랜잭션(@Transactional)과 체인 트랜잭션을 하나로 묶지 않는다.
 * VisitRegistryService.register() 가 영수증을 기다리기 '전에' save() 를
 * 호출해 즉시 커밋해 두는 구조를 그대로 따른다 — 영수증을 기다리다 서버가
 * 죽어도 "제출은 했다"는 기록이 남아야 나중에 복구할 수 있기 때문이다.
 */
@Service
class VisitLedger(private val repo: VisitRecordRepository) {

    @Transactional
    fun save(
        visitHash: String,
        contractAddress: String,
        txHash: String,
        registrant: String,
        visitorAddress: String,
        exhibitionId: String,
        status: VisitTxStatus,
    ): VisitRecordEntity =
        repo.save(
            VisitRecordEntity(
                visitHash = visitHash.lowercase(),
                contractAddress = contractAddress,
                txHash = txHash,
                registrant = registrant,
                visitorAddress = visitorAddress.lowercase(),
                exhibitionId = exhibitionId,
                status = status,
            )
        )

    @Transactional
    fun update(visitHash: String, transform: (VisitRecordEntity) -> Unit): VisitRecordEntity {
        val entity = repo.findById(visitHash.lowercase()).orElseThrow {
            IllegalStateException("ledger 에 없는 visitHash 를 갱신하려 했다: $visitHash")
        }
        transform(entity)
        entity.updatedAt = Instant.now()
        return repo.save(entity)
    }

    @Transactional(readOnly = true)
    fun find(visitHash: String): VisitRecordEntity? = repo.findById(visitHash.lowercase()).orElse(null)

    /**
     * 이 관람객이 "지금 살아있는" contractAddress 기준으로 CONFIRMED 체크인한
     * 전시 ID 집합 — 뱃지 완주 판정(BadgeService)의 입력이다. VisitRegistry 가
     * 재배포되면 옛 컨트랙트 주소로 쌓인 기록은 집계에서 자동으로 빠진다.
     */
    @Transactional(readOnly = true)
    fun confirmedExhibitionsOf(visitorAddress: String, contractAddress: String): Set<String> =
        repo.findByVisitorAddressIgnoreCaseAndContractAddressIgnoreCaseAndStatus(
            visitorAddress, contractAddress, VisitTxStatus.CONFIRMED,
        )
            .map { it.exhibitionId }
            .toSet()

    @Transactional(readOnly = true)
    fun all(): List<VisitRecordEntity> = repo.findAll()
}
