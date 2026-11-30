package com.study.pompidou

import com.study.pompidou.config.BadgeProperties
import com.study.pompidou.config.ChainProperties
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.runApplication

@SpringBootApplication
@EnableConfigurationProperties(ChainProperties::class, BadgeProperties::class)
class PompidouApplication

fun main(args: Array<String>) {
    runApplication<PompidouApplication>(*args)
}
