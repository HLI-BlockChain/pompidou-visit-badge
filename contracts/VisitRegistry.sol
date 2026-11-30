// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

/**
 * 전시 관람 인증 "도장깨기" 의 온체인 부분.
 *
 * blockchain-java-basics 4주차 DocumentRegistry.sol 과 완전히 같은
 * "앵커링" 패턴이다. 바뀐 건 저장하는 지문이 "문서 해시"에서
 * "관람(visit) 한 건의 지문"으로 바뀐 것뿐이다 — require·mapping·event
 * 구조는 한 글자도 다르지 않다.
 *
 *   관람 원본 데이터          -----  온체인에 안 올린다. visitorAddress ·
 *   (관람객 주소, 전시ID,            exhibitionId · nonce 를 그대로 올리면
 *    1회용 nonce)                   누가 언제 어떤 전시를 봤는지 전부
 *                                   공개되고 영구히 지울 수도 없기 때문이다.
 *
 *   위 데이터의 해시          -----  이것만 올린다. 32바이트(visitHash).
 *   (VisitHasher.kt, 담당 B)        원본은 역산 불가.
 *
 * 그래서 이 컨트랙트가 저장하는 건 "누가 봤다"가 아니라 "이 QR 한 장이
 * 이미 쓰였다"는 사실 하나다. 같은 visitHash 를 두 번 등록하면 막는다 —
 * 이게 바로 "동일 티켓(QR) 중복 입장 방지"의 최종 방어선이다. PostgreSQL
 * 쪽(담당 C)에서 먼저 한 번 걸러도, 두 스캐너가 같은 QR 을 동시에 올리는
 * 경합 상황에서는 결국 이 require 하나가 승자를 가른다.
 *
 * "누가/어느 전시를" 같은 조회 가능한 정보는 체인이 아니라 PostgreSQL
 * (visit_record 테이블)이 들고 있는다 — 체인에는 WHERE 가 없고(3주차),
 * 집계 조회는 DB가 압도적으로 싸고 빠르기 때문이다.
 */
contract VisitRegistry {

    /// 등록 한 건의 기록. registeredAt 이 0 이면 "등록된 적 없음" 이다.
    struct Record {
        address registrant;     // 등록을 호출한 체크인 백엔드 지갑(담당 B, 항상 operator)
        uint256 registeredAt;   // block.timestamp
        uint256 blockNumber;    // 어느 블록에서 등록됐는지
    }

    /// visitHash -> 등록 기록. key 가 "관람 내용"이 아니라 "관람 내용의 해시"라는 점이 핵심이다.
    mapping(bytes32 => Record) private records;

    /// 체크인 백엔드가 구독하는 로그. 컨트랙트 자신은 이 이벤트를 못 읽는다.
    event VisitRegistered(
        bytes32 indexed visitHash,
        address indexed registrant,
        uint256 registeredAt
    );

    /**
     * QR 스캔 한 건을 등록한다. 상태를 바꾸므로 트랜잭션이 필요하다(가스 소모).
     *
     * require 가 막는 경우 — 같은 visitHash 가 이미 등록돼 있을 때.
     * "다른 두 관람이 우연히 같은 해시를 가질 확률"은 사실상 0 이므로,
     * 이 체크는 사실상 "이 QR 은 이미 입장 처리됐다"는 뜻과 같다.
     */
    function register(bytes32 visitHash) external {
        require(records[visitHash].registeredAt == 0, "Visit already registered.");

        records[visitHash] = Record({
            registrant: msg.sender,
            registeredAt: block.timestamp,
            blockNumber: block.number
        });

        emit VisitRegistered(visitHash, msg.sender, block.timestamp);
    }

    /**
     * visitHash 로 등록 여부를 확인한다. 읽기만 하므로 가스가 들지 않는다.
     *
     * exists 가 true 면 "이 QR 은 이미 입장에 쓰였다"는 뜻이다. 재스캔을
     * 막을 때는 이 함수를 부르기 전에 PostgreSQL 조회로 먼저 걸러
     * 불필요한 트랜잭션(가스)을 아끼고, 최종 확인만 체인에 맡긴다.
     */
    function verify(bytes32 visitHash)
        external
        view
        returns (bool exists, address registrant, uint256 registeredAt, uint256 blockNumber)
    {
        Record memory r = records[visitHash];
        exists = r.registeredAt != 0;
        registrant = r.registrant;
        registeredAt = r.registeredAt;
        blockNumber = r.blockNumber;
    }
}
