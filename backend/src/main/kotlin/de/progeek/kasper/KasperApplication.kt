package de.progeek.kasper

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class KasperApplication

fun main(args: Array<String>) {
    runApplication<KasperApplication>(*args)
}
