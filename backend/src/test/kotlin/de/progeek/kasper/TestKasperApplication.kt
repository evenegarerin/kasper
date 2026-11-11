package de.progeek.kasper

import org.springframework.boot.fromApplication
import org.springframework.boot.with

fun main(args: Array<String>) {
    fromApplication<KasperApplication>()
        .with(TestcontainersConfiguration::class)
        .run("--spring.profiles.active=test", *args)
}
