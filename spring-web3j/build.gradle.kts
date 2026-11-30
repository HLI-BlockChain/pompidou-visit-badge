plugins {
    kotlin("jvm") version "2.1.0"
    kotlin("plugin.spring") version "2.1.0"
    // @Entity 클래스에 자동으로 open + no-arg 생성자를 만들어 준다 (blockchain-java-basics 4주차와 동일한 이유).
    kotlin("plugin.jpa") version "2.1.0"
    id("org.springframework.boot") version "3.4.1"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.study"
version = "0.0.1-SNAPSHOT"

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
}

repositories { mavenCentral() }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-web")
    // QR 토큰 JSON(qr-token/scan 요청 바디)을 Kotlin data class 로 바로 받기 위함
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin")

    // Web3j — VisitRegistry / ExhibitionBadge 호출에 쓰는 JSON-RPC SDK (4주차와 동일)
    implementation("org.web3j:core:4.14.0")

    // 담당 C 몫 — 체크인·뱃지 트랜잭션 상태를 PostgreSQL 에 영속화한다.
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    runtimeOnly("org.postgresql:postgresql")

    // QR 토큰 발급에 쓰는 nonce — java.util.UUID 로 충분해 별도 의존성 없음

    implementation("org.jetbrains.kotlin:kotlin-reflect")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(kotlin("test"))
}

kotlin {
    compilerOptions { freeCompilerArgs.add("-Xjsr305=strict") }
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = true
    }
}
