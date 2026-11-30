#!/usr/bin/env bash
# 로컬 테스트 체인을 띄운다 (blockchain-java-basics 4주차와 동일한 스크립트).
#
#   bash scripts/anvil.sh          블록 즉시 생성 (빠른 개발용)
#   bash scripts/anvil.sh 12       12초마다 블록 생성 (pending 상황 재현용)
#
# 동시 입장 요청 경합(추가 구현 후보)을 테스트하려면 두 번째 모드로 띄울 것 —
# 즉시 생성 모드로는 "두 QR 스캔이 같은 블록 전에 동시에 들어오는" 상황을
# 재현할 수 없다.
set -euo pipefail

ANVIL="${HOME}/.foundry/bin/anvil"
command -v anvil >/dev/null && ANVIL=anvil

if [ ! -x "$ANVIL" ] && ! command -v anvil >/dev/null; then
  echo "anvil 이 없습니다. 아래로 설치하세요:"
  echo "  curl -L https://foundry.paradigm.xyz | bash && foundryup"
  exit 1
fi

if [ $# -ge 1 ]; then
  echo ">> ${1}초마다 블록 생성"
  exec "$ANVIL" --block-time "$1"
else
  echo ">> 트랜잭션이 오면 즉시 블록 생성"
  exec "$ANVIL"
fi
