# 퐁피두 전시 관람 인증 "도장깨기" + NFT 뱃지

NFT 기반 전시 관람 인증 및 수집형 뱃지 발급 시스템 — 초기 버전.

## 개념

전시장 QR 체크인으로 "관람 완료"를 블록체인에 등록(앵커링)하고, 필수 전시를
전부 완료한 관람객에게 수집형 NFT 뱃지(ERC-721)를 발급한다. 퐁피두센터
한화의 현재/예정 전시를 체크포인트로 매핑했다(`application.yml` 의
`badge.required-exhibitions` 참고).

## 기술 스택

Java 21 · Spring Boot · Web3j · Solidity · Foundry(Anvil) · PostgreSQL

## 구조

```
contracts/
  VisitRegistry.sol      체크인 해시 등록·검증 (중복 입장 방지)
  ExhibitionBadge.sol     완주 뱃지 — 자체 구현 ERC-721

spring-web3j/
  contracts, scripts, src/main, src/test   — Spring Boot API 본체
```

## 실행

```bash
cd spring-web3j
bash scripts/anvil.sh        # 로컬 체인
bash scripts/postgres.sh     # PostgreSQL (최초 1회)
bash scripts/compile.sh      # 컨트랙트 → ABI/BIN
./gradlew test               # 체크인 → 중복 거부 → 완주 뱃지 발급 흐름 테스트
./gradlew bootRun
```

## 역할 분담

- A — Solidity 컨트랙트 (`contracts/`)
- B — Spring Boot API, Web3j 연동, QR 체크인 (`service/`, `web/`)
- C — PostgreSQL 원장, 트랜잭션 상태 관리 (`repo/`, `*Ledger.kt`)

## 아직 없는 것 (다음 단계)

- 프론트엔드(QR 생성/스캔 UI)
- 고객 유입용 미니게임
- NFT 양도, QR 유효시간, 동시 입장 경합 처리 등 고급 기능
