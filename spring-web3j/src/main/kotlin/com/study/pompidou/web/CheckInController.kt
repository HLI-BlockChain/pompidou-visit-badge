package com.study.pompidou.web

import com.study.pompidou.repo.VisitRecordEntity
import com.study.pompidou.repo.VisitTxStatus
import com.study.pompidou.service.BadgeService
import com.study.pompidou.service.DeployedContracts
import com.study.pompidou.service.VisitHasher
import com.study.pompidou.service.VisitRegistryService
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.web3j.crypto.Credentials

/**
 * 전시 관람 인증 "도장깨기" API — 시연 시나리오 그대로 대응한다.
 *
 *   1) POST /api/checkins/deploy     — VisitRegistry 배포 (최초 1회)
 *   2) POST /api/checkins/qr-token   — 관람객 화면에 QR 로 띄울 토큰 발급
 *   3) POST /api/checkins/scan       — 관리자가 QR 스캔 → 최초 입장 승인
 *   4) POST /api/checkins/scan       — 동일 QR 재스캔 → 409 로 중복 입장 거부
 *
 * 역할 분담
 *   A  contracts/VisitRegistry.sol             — 온체인 저장 규칙
 *   B  이 컨트롤러 + service/VisitRegistryService — Web3j 연동, QR 토큰 검증
 *   C  repo/VisitRecordEntity + PostgreSQL       — 체크인 상태 영속화
 */
@RestController
@RequestMapping("/api/checkins")
class CheckInController(
    private val hasher: VisitHasher,
    private val registry: VisitRegistryService,
    private val badges: BadgeService,
    private val operator: Credentials,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private fun requireContract(): String =
        DeployedContracts.visitRegistry
            ?: error("아직 VisitRegistry 가 배포되지 않았다. POST /api/checkins/deploy 를 먼저 호출할 것.")

    @PostMapping("/deploy")
    fun deploy(): Map<String, Any> {
        val address = registry.deploy(operator)
        DeployedContracts.visitRegistry = address
        return mapOf("contractAddress" to address)
    }

    // ----------------------------------------------- 2. QR 토큰 발급 (관람객)

    data class QrTokenRequest(val visitorAddress: String, val exhibitionId: String)

    /**
     * 관람객 화면(visitor.html)이 호출한다. 돌려준 JSON 을 그대로 QR 코드로
     * 그린다 — 원본 데이터(주소·전시ID·nonce)는 QR 안에만 있고, 체인에는
     * 이 데이터의 해시(visitHash)만 올라간다.
     */
    @PostMapping("/qr-token")
    fun issueQrToken(@RequestBody req: QrTokenRequest): Map<String, String> {
        val nonce = hasher.newNonce()
        val visitHash = hasher.visitHash(req.visitorAddress, req.exhibitionId, nonce)
        return mapOf(
            "visitorAddress" to req.visitorAddress,
            "exhibitionId" to req.exhibitionId,
            "nonce" to nonce,
            "visitHash" to hasher.toHex(visitHash),
        )
    }

    // ------------------------------------------------- 3·4. QR 스캔 (관리자)

    data class ScanRequest(
        val visitorAddress: String,
        val exhibitionId: String,
        val nonce: String,
        val visitHash: String,
    )

    /**
     * 관리자 화면(admin.html)이 QR 을 스캔해 디코딩한 JSON 을 그대로 보낸다.
     *
     * ① visitHash 재계산 — QR 내용이 변조되지 않았는지 확인한다.
     * ② PostgreSQL 선조회 — 이미 CONFIRMED 면 체인에 묻지도 않고 바로 409.
     * ③ register() — 체인에도 동일 방어선이 있다(require). 두 서버가 동시에
     *    같은 QR 을 스캔하는 경합 상황에서는 결국 ③이 최종 승자를 가른다.
     * ④ 성공(CONFIRMED)하면 BadgeService 로 완주 여부를 확인해 뱃지까지 함께 발급한다.
     */
    @PostMapping("/scan")
    fun scan(@RequestBody req: ScanRequest): ResponseEntity<Map<String, Any?>> {
        val recomputed = hasher.toHex(hasher.visitHash(req.visitorAddress, req.exhibitionId, req.nonce))
        if (!recomputed.equals(req.visitHash, ignoreCase = true)) {
            return ResponseEntity.badRequest().body(
                mapOf("error" to "QR 내용이 변조되었거나 유효하지 않다. 재발급이 필요하다.")
            )
        }

        val existing = registry.ledgerOf(req.visitHash)
        if (existing != null && existing.status == VisitTxStatus.CONFIRMED) {
            log.info("중복 입장 시도 차단 — visitHash={}", req.visitHash)
            return ResponseEntity.status(HttpStatus.CONFLICT).body(
                mapOf("error" to "이미 입장 처리된 티켓입니다 — 재입장을 거부합니다.", "checkIn" to existing.toResponse())
            )
        }

        val record = registry.register(
            contract = requireContract(),
            operator = operator,
            visitHash = hasher.fromHex(req.visitHash),
            visitorAddress = req.visitorAddress,
            exhibitionId = req.exhibitionId,
        )

        if (record.status != VisitTxStatus.CONFIRMED) {
            val status = if (record.status == VisitTxStatus.REVERTED) HttpStatus.CONFLICT else HttpStatus.SERVICE_UNAVAILABLE
            return ResponseEntity.status(status).body(mapOf("checkIn" to record.toResponse()))
        }

        val badgeContract = DeployedContracts.exhibitionBadge
        val (issueResult, badgeRecord) = if (badgeContract == null) {
            BadgeService.IssueResult.NOT_ELIGIBLE to null
        } else {
            runCatching {
                badges.tryIssueBadge(badgeContract, operator, req.visitorAddress)
            }.getOrElse { e ->
                log.warn("뱃지 발급 시도 중 오류 — visitor={}", req.visitorAddress, e)
                BadgeService.IssueResult.FAILED to null
            }
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(
            mapOf(
                "checkIn" to record.toResponse(),
                "progress" to badges.progressOf(req.visitorAddress),
                "badge" to mapOf("result" to issueResult.name, "record" to badgeRecord),
            )
        )
    }

    // --------------------------------------------------------- 진행 상황

    /** 이 관람객이 지금까지 CONFIRMED 로 체크인한 전시 목록(스탬프 투어 현황)을 조회한다. 가스가 들지 않는다. */
    @GetMapping("/{visitorAddress}")
    fun progress(@PathVariable visitorAddress: String): Map<String, Any> =
        mapOf(
            "visitorAddress" to visitorAddress,
            "completedExhibitions" to registry.confirmedExhibitionsOf(visitorAddress, requireContract()),
        )

    private fun VisitRecordEntity.toResponse(): Map<String, Any?> = mapOf(
        "visitHash" to visitHash,
        "contractAddress" to contractAddress,
        "txHash" to txHash,
        "visitorAddress" to visitorAddress,
        "exhibitionId" to exhibitionId,
        "status" to status.name,
        "blockNumber" to blockNumber,
        "gasUsed" to gasUsed,
        "revertReason" to revertReason,
    )
}
