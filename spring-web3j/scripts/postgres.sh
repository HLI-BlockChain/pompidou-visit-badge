#!/usr/bin/env bash
# 이 프로젝트가 쓰는 PostgreSQL 을 준비한다. docker 없이 brew 로 띄운다
# (blockchain-java-basics 4주차와 같은 방식 — DB 는 pompidou_visit 하나만 다르다).
#
#   bash scripts/postgres.sh          최초 1회 — 설치·계정·DB 생성까지
#   bash scripts/postgres.sh start    이미 설치돼 있으면 그냥 기동
set -euo pipefail

PSQL_BIN=/opt/homebrew/opt/postgresql@16/bin
export PATH="$PSQL_BIN:$PATH"

if [ "${1:-}" = "start" ]; then
  brew services start postgresql@16
  exit 0
fi

if ! command -v psql >/dev/null; then
  echo ">> PostgreSQL 16 설치 (brew)"
  brew install postgresql@16
fi

echo ">> 서비스 기동"
brew services start postgresql@16
sleep 2

OS_USER="$(whoami)"

echo ">> 애플리케이션 기본값과 맞춘 postgres/postgres 계정 생성 (이미 있으면 건너뜀)"
psql -U "$OS_USER" -d postgres -tc "SELECT 1 FROM pg_roles WHERE rolname='postgres'" | grep -q 1 || \
  psql -U "$OS_USER" -d postgres -c "CREATE USER postgres WITH SUPERUSER PASSWORD 'postgres';"

echo ">> pompidou_visit DB 생성 (이미 있으면 건너뜀)"
psql -U "$OS_USER" -d postgres -tc "SELECT 1 FROM pg_database WHERE datname='pompidou_visit'" | grep -q 1 || \
  psql -U "$OS_USER" -d postgres -c "CREATE DATABASE pompidou_visit OWNER postgres;"

echo ">> 접속 확인"
PGPASSWORD=postgres psql -h 127.0.0.1 -U postgres -d pompidou_visit -c "select current_user, current_database();"

echo
echo "완료. application.yml 기본값(postgres/postgres, pompidou_visit) 그대로 쓰면 된다."
