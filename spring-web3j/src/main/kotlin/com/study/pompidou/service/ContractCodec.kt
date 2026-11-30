package com.study.pompidou.service

import org.springframework.stereotype.Component
import org.web3j.abi.FunctionEncoder
import org.web3j.abi.FunctionReturnDecoder
import org.web3j.abi.TypeReference
import org.web3j.abi.datatypes.Address
import org.web3j.abi.datatypes.Bool
import org.web3j.abi.datatypes.Function
import org.web3j.abi.datatypes.Type
import org.web3j.abi.datatypes.generated.Bytes32
import org.web3j.abi.datatypes.generated.Uint256

/**
 * VisitRegistry / ExhibitionBadge 의 함수 선택자(4바이트) + 인자 ABI 인코딩을
 * 직접 다룬다. 4주차 ContractCodec 과 같은 이유로 web3j 가 생성하는 래퍼를
 * 쓰지 않는다 — 함수 호출이 체인에서 어떻게 인코딩되는지를 계속 눈으로
 * 보기 위해서다.
 */
@Component
class ContractCodec {

    // ------------------------------------------------------ VisitRegistry

    fun encodeRegisterVisit(visitHash: ByteArray): String {
        require(visitHash.size == 32) { "visitHash 는 32바이트여야 한다. size=${visitHash.size}" }
        return FunctionEncoder.encode(Function("register", listOf(Bytes32(visitHash)), emptyList()))
    }

    /** verify 는 4개짜리 튜플(bool,address,uint256,uint256)을 돌려준다. decodeAll() 로 받는다. */
    fun verifyVisitFunction(visitHash: ByteArray): Function {
        require(visitHash.size == 32) { "visitHash 는 32바이트여야 한다. size=${visitHash.size}" }
        return Function(
            "verify",
            listOf(Bytes32(visitHash)),
            listOf(
                object : TypeReference<Bool>() {},
                object : TypeReference<Address>() {},
                object : TypeReference<Uint256>() {},
                object : TypeReference<Uint256>() {},
            ),
        )
    }

    // ----------------------------------------------------- ExhibitionBadge

    fun encodeMintBadge(visitor: String): String =
        FunctionEncoder.encode(Function("mint", listOf(Address(visitor)), emptyList()))

    /** mint() 는 트랜잭션이라 반환값을 못 읽는다 — 발급 뒤 badgeOf(visitor) 를 eth_call 로 다시 물어볼 때 쓴다. */
    fun badgeOfFunction(visitor: String): Function =
        Function("badgeOf", listOf(Address(visitor)), listOf(object : TypeReference<Uint256>() {}))

    // ------------------------------------------------------------ 공통

    /** 함수 선택자 4바이트만 뽑는다. Etherscan 의 Input Data 맨 앞에 보이는 그것. */
    fun selectorOf(function: Function): String = FunctionEncoder.encode(function).take(10)

    /** eth_call 의 반환 바이트열을 ABI 로 디코딩한다. 반환값이 하나든 여럿(튜플)이든 이걸로 받는다. */
    fun decodeAll(function: Function, rawValue: String): List<Type<*>> {
        val decoded: List<Type<*>> = FunctionReturnDecoder.decode(rawValue, function.outputParameters)
        check(decoded.isNotEmpty()) { "디코딩 결과가 비어 있다. revert 되었을 수 있다. raw=$rawValue" }
        return decoded
    }
}
