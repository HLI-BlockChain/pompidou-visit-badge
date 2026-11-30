package com.study.pompidou.web

import com.study.pompidou.service.BadgeService
import com.study.pompidou.service.DeployedContracts
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.web3j.crypto.Credentials

/**
 * 전시 완주 뱃지(ERC-721, ExhibitionBadge.sol) API.
 *
 *   POST /api/badges/deploy            — ExhibitionBadge 배포 (최초 1회)
 *   GET  /api/badges/{visitorAddress}  — 진행 상황(스탬프 개수) + 뱃지 보유 여부 조회
 *   POST /api/badges/{visitorAddress}/issue — 완주했는데 아직 못 받았다면 수동으로 재시도
 *
 * 평소에는 CheckInController.scan() 이 체크인 성공 직후 자동으로
 * BadgeService.tryIssueBadge() 를 호출한다 — 아래 /issue 는 재시도·디버깅용이다.
 */
@RestController
@RequestMapping("/api/badges")
class BadgeController(
    private val badgeService: BadgeService,
    private val operator: Credentials,
) {
    @PostMapping("/deploy")
    fun deploy(): Map<String, Any> {
        val address = badgeService.deploy(operator)
        DeployedContracts.exhibitionBadge = address
        return mapOf("contractAddress" to address)
    }

    @GetMapping("/{visitorAddress}")
    fun progress(@PathVariable visitorAddress: String): BadgeService.Progress = badgeService.progressOf(visitorAddress)

    @PostMapping("/{visitorAddress}/issue")
    fun issue(@PathVariable visitorAddress: String): ResponseEntity<Map<String, Any?>> {
        val contract = DeployedContracts.exhibitionBadge
            ?: return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(mapOf("error" to "아직 ExhibitionBadge 가 배포되지 않았다. POST /api/badges/deploy 를 먼저 호출할 것."))

        val (result, record) = badgeService.tryIssueBadge(contract, operator, visitorAddress)
        return ResponseEntity.ok(mapOf("result" to result.name, "record" to record))
    }
}
