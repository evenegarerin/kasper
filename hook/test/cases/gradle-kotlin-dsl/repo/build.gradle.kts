plugins {
    kotlin("jvm")
    id("org.springframework.boot") apply false
}

val junitVersion by extra("5.11.2")
extra["slf4jVersion"] = "2.0.16"

allprojects {
    repositories {
        mavenCentral()
        maven { url = uri("https://repo.example.com/releases//snapshots") }
    }
}
