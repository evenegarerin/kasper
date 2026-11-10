pluginManagement {
    val kotlinVersion: String by settings
    plugins {
        kotlin("jvm") version kotlinVersion
        id("org.springframework.boot") version "3.3.4" apply false
        id("io.spring.dependency-management") version "1.1.6"
    }
}

rootProject.name = "shop"
include("app", "lib")
