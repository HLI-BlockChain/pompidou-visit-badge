// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

/**
 * 전시 "도장깨기"를 완주한 관람객에게 발급하는 수집형 뱃지 — ERC-721.
 *
 * OpenZeppelin 을 쓰지 않고 직접 작성했다. blockchain-java-basics 전체의
 * 원칙과 같다 — "ABI 래퍼를 일부러 생성하지 않았다"(4주차)와 같은 이유로,
 * 여기서도 라이브러리 뒤에 숨기지 않고 ERC-721 의 핵심 로직(소유권 매핑,
 * Transfer 이벤트, approve)을 눈으로 본다.
 *
 * 완주 판정은 이 컨트랙트가 하지 않는다. "방문자가 필요한 전시를 전부
 * VisitRegistry 에 등록했는가"는 PostgreSQL 의 집계 쿼리(BadgeService,
 * 담당 C)가 판정하고, 그 결과로만 mint() 를 호출한다. 그래서 여기 로직은
 * "1인 1개, 발급은 operator 만" 두 가지 규칙만 지키면 된다.
 */
contract ExhibitionBadge {

    string public constant name = "Pompidou Hanwha Visit Badge";
    string public constant symbol = "PHVB";

    /// 체크인 백엔드 지갑(담당 B). 생성자 호출자로 고정 — 운영에서는 멀티시그로 바꿔야 한다.
    address public operator;

    uint256 private nextTokenId = 1; // 0 은 "토큰 없음"과 헷갈리므로 1부터 시작한다.

    mapping(uint256 => address) private _owners;
    mapping(address => uint256) private _balances;
    mapping(uint256 => address) private _tokenApprovals;
    mapping(address => mapping(address => bool)) private _operatorApprovals;

    /// 관람객 주소 -> 발급받은 tokenId. 0 이면 "아직 없음" — mint 의 1인 1개 제약에 쓰인다.
    mapping(address => uint256) public badgeOf;

    event Transfer(address indexed from, address indexed to, uint256 indexed tokenId);
    event Approval(address indexed owner, address indexed approved, uint256 indexed tokenId);
    event ApprovalForAll(address indexed owner, address indexed operator, bool approved);
    event BadgeMinted(address indexed visitor, uint256 indexed tokenId);

    modifier onlyOperator() {
        require(msg.sender == operator, "not operator");
        _;
    }

    constructor() {
        operator = msg.sender;
    }

    // ------------------------------------------------------------ 발급

    /**
     * 전시 전체를 완주한 관람객에게 뱃지를 1인 1개 발급한다.
     * require 가 막는 경우 — 이미 뱃지를 가진 주소에게 다시 발급을 시도할 때.
     * (완주 여부 자체는 호출하는 쪽, 즉 BadgeService 가 이미 확인했다고 전제한다.)
     */
    function mint(address visitor) external onlyOperator returns (uint256 tokenId) {
        require(visitor != address(0), "mint to zero address");
        require(badgeOf[visitor] == 0, "already minted");

        tokenId = nextTokenId++;
        _owners[tokenId] = visitor;
        _balances[visitor] += 1;
        badgeOf[visitor] = tokenId;

        emit Transfer(address(0), visitor, tokenId);
        emit BadgeMinted(visitor, tokenId);
    }

    // ------------------------------------------------------- 조회 (ERC-721)

    function balanceOf(address owner) external view returns (uint256) {
        require(owner != address(0), "zero address");
        return _balances[owner];
    }

    function ownerOf(uint256 tokenId) public view returns (address owner) {
        owner = _owners[tokenId];
        require(owner != address(0), "nonexistent token");
    }

    // --------------------------------------------- 양도 (추가 구현 후보 ①)
    //
    // "NFT 티켓 양도" 요구사항을 뱃지에 그대로 적용한 것 — 표준 ERC-721
    // transferFrom 이다. 받는 쪽이 이미 뱃지를 가지고 있으면 막는다 —
    // "1인 1뱃지" 규칙이 양도 이후에도 깨지지 않게 하기 위해서다.

    function approve(address to, uint256 tokenId) external {
        address owner = ownerOf(tokenId);
        require(msg.sender == owner || _operatorApprovals[owner][msg.sender], "not authorized");
        _tokenApprovals[tokenId] = to;
        emit Approval(owner, to, tokenId);
    }

    function getApproved(uint256 tokenId) external view returns (address) {
        ownerOf(tokenId); // 존재하지 않는 토큰이면 여기서 revert
        return _tokenApprovals[tokenId];
    }

    function setApprovalForAll(address op, bool approved) external {
        _operatorApprovals[msg.sender][op] = approved;
        emit ApprovalForAll(msg.sender, op, approved);
    }

    function isApprovedForAll(address owner, address op) external view returns (bool) {
        return _operatorApprovals[owner][op];
    }

    function transferFrom(address from, address to, uint256 tokenId) public {
        require(ownerOf(tokenId) == from, "from is not owner");
        require(
            msg.sender == from ||
            msg.sender == _tokenApprovals[tokenId] ||
            _operatorApprovals[from][msg.sender],
            "not authorized"
        );
        require(to != address(0), "transfer to zero address");
        require(badgeOf[to] == 0, "recipient already holds a badge");

        delete _tokenApprovals[tokenId];
        _balances[from] -= 1;
        _balances[to] += 1;
        _owners[tokenId] = to;

        if (badgeOf[from] == tokenId) {
            badgeOf[from] = 0;
        }
        badgeOf[to] = tokenId;

        emit Transfer(from, to, tokenId);
    }

    function supportsInterface(bytes4 interfaceId) external pure returns (bool) {
        return interfaceId == 0x80ac58cd // ERC-721
            || interfaceId == 0x01ffc9a7; // ERC-165
    }
}
