package com.study.pompidou.service

/**
 * 데모 전용 — CheckInController 와 BadgeController 가 각각 배포한
 * VisitRegistry / ExhibitionBadge 주소를 별도 DB·설정 없이 프로세스
 * 메모리에서 공유하기 위한 최소한의 장치. BadgeService 가 완주 판정을
 * "지금 살아있는 VisitRegistry 주소" 기준으로 하려면 이 주소를 알아야 한다.
 *
 * 운영에서는 배포 주소를 설정이나 전용 테이블에 고정해 둬야 한다 —
 * 프로세스를 재시작하면 이 값은 사라진다.
 */
object DeployedContracts {
    @Volatile
    var visitRegistry: String? = null

    @Volatile
    var exhibitionBadge: String? = null
}
