package de.progeek.kasper

import org.springframework.boot.fromApplication
import org.springframework.boot.with

/** Runs the app locally against a throwaway Testcontainers PostgreSQL (profile `test`, mail captured in memory). */
fun main(args: Array<String>) {
    fromApplication<KasperApplication>()
        .with(TestcontainersConfiguration::class)
        .run("--spring.profiles.active=test", *args)
}
