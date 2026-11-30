#!/usr/bin/env bash
# ../contracts/*.sol 을 컴파일해 ABI 와 바이트코드를 뽑는다.
# (blockchain-java-basics 4주차 compile.sh 와 동일 — 경로만 ../contracts 로 조정됐다.)
set -euo pipefail
cd "$(dirname "$0")/.."

FORGE="${HOME}/.foundry/bin/forge"
command -v forge >/dev/null && FORGE=forge

"$FORGE" build

python3 - <<'PY'
import json, pathlib
out = pathlib.Path('src/main/resources/contracts'); out.mkdir(parents=True, exist_ok=True)

# ../contracts/*.sol 을 전부 훑는다. 파일 이름 = 컨트랙트 이름이라고 가정한다.
for sol in sorted(pathlib.Path('../contracts').glob('*.sol')):
    name = sol.stem
    build_json = pathlib.Path(f'build/contracts/{name}.sol/{name}.json')
    if not build_json.exists():
        print(f'  (건너뜀) {name} — 빌드 산출물 없음'); continue
    j = json.loads(build_json.read_text())
    (out / f'{name}.abi').write_text(json.dumps(j['abi'], indent=2, ensure_ascii=False) + '\n')
    (out / f'{name}.bin').write_text(j['bytecode']['object'].removeprefix('0x') + '\n')
    print(f'  {name}.abi / {name}.bin  ({len(j["bytecode"]["object"])//2 - 1} bytes)')
PY
echo "완료 — src/main/resources/contracts/"
