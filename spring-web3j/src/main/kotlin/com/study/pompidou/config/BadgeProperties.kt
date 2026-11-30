package com.study.pompidou.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * application.yml 의 badge.* 설정 — "도장깨기 완주"의 기준이 되는 필수
 * 전시 체크포인트 목록. 퐁피두센터 한화의 현재/예정 전시 구성(2026-11
 * 기준)을 그대로 체크포인트로 매핑했다. 전시가 교체되면 이 목록만 바꾸면
 * 되고, 코드(VisitRegistry/BadgeService)는 건드릴 필요가 없다 — exhibitionId
 * 는 문자열 코드일 뿐 컨트랙트나 서비스 로직에 하드코딩돼 있지 않다.
 */
@ConfigurationProperties(prefix = "badge")
data class BadgeProperties(
    val requiredExhibitions: List<String>,
)
