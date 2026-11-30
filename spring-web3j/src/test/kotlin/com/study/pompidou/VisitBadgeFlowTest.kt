package com.study.pompidou

import com.study.pompidou.config.BadgeProperties
import com.study.pompidou.repo.VisitTxStatus
import com.study.pompidou.service.BadgeService
import com.study.pompidou.service.DeployedContracts
import com.study.pompidou.service.VisitHasher
import com.study.pompidou.service.VisitRegistryService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.web3j.crypto.Credentials
import org.web3j.protocol.Web3j

/**
 * "5. 시연 시나리오" 전체 흐름을 자동으로 검증한다.
 *
 *   1) NFT 티켓(뱃지) 발급 준비 — VisitRegistry / ExhibitionBadge 배포
 *   2) 관람객이 QR 토큰을 발급받는다
 *   3) 관리자가 QR 을 스캔한다 → 최초 입장 승인
 *   4) 동일 QR 재스캔 시 중복 입장 거부
 *   5) 모든 전시를 다 돌면 수집형 NFT 뱃지 발급
 *
 * Anvil 과 PostgreSQL 이 둘 다 떠 있어야 돈다(4주차와 같은 이유 — JPA 가
 * DataSource 를 필요로 해서 체인 전용 테스트도 DB 없이는 컨텍스트가 안 뜬다).
 */
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("전시 관람 인증 도장깨기 + NFT 뱃지")
class VisitBadgeFlowTest {

    @Autowired private lateinit var web3j: Web3j
    @Autowired private lateinit var hasher: VisitHasher
    @Autowired private lateinit var registry: VisitRegistryService
    @Autowired private lateinit var badgeService: BadgeService
    @Autowired private lateinit var badgeProps: BadgeProperties
    @Autowired private lateinit var operator: Credentials

    private lateinit var visitRegistryAddress: String
    private lateinit var badgeAddress: String

    /** Anvil 이 콘솔에 찍어 주는 1번 테스트 계정 — "관람객"역을 맡는다. operator(0번 계정)와는 다른 지갑이어야 한다. */
    private val visitor = "0x70997970C51812dc3A010C7d01b50e0d17dc79C8"

    @BeforeAll
    fun chainMustBeUp() {
        val up = runCatching { web3j.ethBlockNumber().send().blockNumber }.isSuccess
        assumeTrue(up, "로컬 체인이 없어 건너뜀 — bash scripts/anvil.sh 로 띄우세요")
    }

    @BeforeEach
    fun deployFreshContracts() {
        // 테스트마다 새로 배포한다 — 3주차 "배포 = 새 컨트랙트"를 이용해 테스트끼리 상태가 섞이지 않게 한다.
        // DeployedContracts 도 함께 갱신해야 한다 — BadgeService.progressOf() 가 "지금 살아있는
        // VisitRegistry 주소" 기준으로 집계하므로, 갱신하지 않으면 이전 테스트에서 같은 visitor
        // 주소로 쌓인(다른 컨트랙트 배포분의) 체크인 기록이 섞여 들어온다.
        visitRegistryAddress = registry.deploy(operator)
        badgeAddress = badgeService.deploy(operator)
        DeployedContracts.visitRegistry = visitRegistryAddress
        DeployedContracts.exhibitionBadge = badgeAddress
    }

    private fun checkIn(exhibitionId: String): Triple<String, String, String> {
        val nonce = hasher.newNonce()
        val visitHash = hasher.toHex(hasher.visitHash(visitor, exhibitionId, nonce))
        return Triple(exhibitionId, nonce, visitHash)
    }

    @Test
    @DisplayName("2+3. QR 을 발급받아 스캔하면 CONFIRMED 로 입장 승인된다")
    fun firstScanApprovesEntry() {
        val (exhibitionId, nonce, visitHash) = checkIn("CHAGALL")

        val record = registry.register(visitRegistryAddress, operator, hasher.fromHex(visitHash), visitor, exhibitionId)

        assertThat(record.status).isEqualTo(VisitTxStatus.CONFIRMED)
        assertThat(record.txHash).startsWith("0x")
        println("  입장 승인 — exhibition=$exhibitionId visitHash=$visitHash nonce=$nonce block=${record.blockNumber}")
    }

    @Test
    @DisplayName("4. 동일 QR(visitHash)을 재스캔하면 두 번째는 REVERTED — 중복 입장 거부")
    fun duplicateScanIsRejected() {
        val (exhibitionId, _, visitHash) = checkIn("CHAGALL")
        val hashBytes = hasher.fromHex(visitHash)

        val first = registry.register(visitRegistryAddress, operator, hashBytes, visitor, exhibitionId)
        assertThat(first.status).isEqualTo(VisitTxStatus.CONFIRMED)

        val second = registry.register(visitRegistryAddress, operator, hashBytes, visitor, exhibitionId)
        assertThat(second.status).isEqualTo(VisitTxStatus.REVERTED)
        assertThat(second.revertReason).contains("already registered")
        println("  재스캔 거부 사유: ${second.revertReason}")
    }

    @Test
    @DisplayName("5. 필수 전시를 전부 돌면 수집형 NFT 뱃지가 발급된다")
    fun completingAllExhibitionsMintsBadge() {
        badgeProps.requiredExhibitions.forEachIndexed { i, exhibitionId ->
            val (_, _, visitHash) = checkIn(exhibitionId)
            val record = registry.register(visitRegistryAddress, operator, hasher.fromHex(visitHash), visitor, exhibitionId)
            assertThat(record.status).isEqualTo(VisitTxStatus.CONFIRMED)

            val (result, badge) = badgeService.tryIssueBadge(badgeAddress, operator, visitor)
            val expectComplete = i == badgeProps.requiredExhibitions.lastIndex
            if (expectComplete) {
                assertThat(result).isEqualTo(BadgeService.IssueResult.ISSUED)
                assertThat(badge).isNotNull()
                assertThat(badge!!.tokenId).isNotNull()
                println("  전시 전체 완주 — 뱃지 발급됨 tokenId=${badge.tokenId}")
            } else {
                assertThat(result).isEqualTo(BadgeService.IssueResult.NOT_ELIGIBLE)
            }
        }

        // 같은 관람객에게 다시 발급을 시도해도 중복 발급은 안 된다 — ExhibitionBadge.sol 의 1인 1뱃지 규칙.
        val (retryResult, _) = badgeService.tryIssueBadge(badgeAddress, operator, visitor)
        assertThat(retryResult).isEqualTo(BadgeService.IssueResult.ALREADY_ISSUED)
    }

    @Test
    @DisplayName("일부 전시만 돈 상태에서는 아직 뱃지를 받을 수 없다")
    fun partialProgressIsNotEligible() {
        val firstExhibition = badgeProps.requiredExhibitions.first()
        val (_, _, visitHash) = checkIn(firstExhibition)
        registry.register(visitRegistryAddress, operator, hasher.fromHex(visitHash), visitor, firstExhibition)

        val progress = badgeService.progressOf(visitor)
        assertThat(progress.eligible).isFalse()
        assertThat(progress.completed).contains(firstExhibition)
        assertThat(progress.missing).isNotEmpty()
        println("  진행 상황 — 완료=${progress.completed} 미완료=${progress.missing}")
    }
}
