package com.study.pompidou.repo

import org.springframework.data.jpa.repository.JpaRepository

/**
 * Spring Data JPA 가 구현체를 자동 생성한다. findByVisitorAddressIgnoreCaseAndStatus 가
 * 바로 "인덱서가 만들어 주는 검색 가능한 사본"의 가장 단순한 형태다 —
 * 체인 자체에는 이런 WHERE 조건 조회가 없다(3주차에서 반복해 다룬 내용).
 */
interface VisitRecordRepository : JpaRepository<VisitRecordEntity, String> {
    /**
     * contractAddress 까지 조건에 넣는 이유 — VisitRegistry 가 재배포되면
     * 예전 배포본에 등록됐던 visitHash 는 지금 살아있는 컨트랙트 입장에서는
     * "등록된 적 없음"이다(3주차: 배포 = 새 컨트랙트, 옛 상태는 그대로 남지만
     * 분리된다). 재배포 이후에도 옛 기록이 뱃지 완주 판정에 섞여 들어가면
     * "체인이 보증하지 않는 과거 기록"으로 뱃지가 나가는 셈이라 앵커링
     * 패턴의 의미가 깨진다.
     */
    fun findByVisitorAddressIgnoreCaseAndContractAddressIgnoreCaseAndStatus(
        visitorAddress: String,
        contractAddress: String,
        status: VisitTxStatus,
    ): List<VisitRecordEntity>
}
