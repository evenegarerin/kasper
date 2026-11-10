import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.2.21"
    kotlin("plugin.spring") version "2.2.21"
    id("org.springframework.boot") version "4.1.2"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "de.progeek"
version = "0.0.1-SNAPSHOT"

// Compile for Java 21 bytecode; any JDK 21+ can run the build.
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

repositories {
    mavenCentral()
}

val shedlockVersion = "7.10.1"
val jsonSchemaValidatorVersion = "3.0.9"
val bouncyCastleVersion = "1.86"
val springModulithVersion = "2.1.2"
val archunitVersion = "1.5.1"

dependencyManagement {
    imports {
        mavenBom("org.springframework.modulith:spring-modulith-bom:$springModulithVersion")
    }
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-data-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Auto-configured RestClient.Builder for outbound calls (OSV.dev, endoflife.date).
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("org.springframework.modulith:spring-modulith-events-api")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    implementation("tools.jackson.module:jackson-module-kotlin")

    // Distributed locks for scheduled jobs (table `shedlock`).
    implementation("net.javacrumbs.shedlock:shedlock-spring:$shedlockVersion")
    implementation("net.javacrumbs.shedlock:shedlock-provider-jdbc-template:$shedlockVersion")
    // JSON Schema (2020-12) validation of scanner payloads (Jackson 3 based).
    implementation("com.networknt:json-schema-validator:$jsonSchemaValidatorVersion")
    // Required by Argon2PasswordEncoder.
    implementation("org.bouncycastle:bcprov-jdk18on:$bouncyCastleVersion")

    runtimeOnly("org.postgresql:postgresql")
    annotationProcessor("org.springframework.boot:spring-boot-configuration-processor")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jdbc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
    testImplementation("org.springframework.boot:spring-boot-starter-mail-test")
    testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.springframework.modulith:spring-modulith-starter-test")
    testImplementation("com.tngtech.archunit:archunit-junit5:$archunitVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
    }
}

// Ship the scanner payload schema on the classpath as `schema/scan-v1.json`.
// The source lives at the repo root (../schema); a missing file is silently skipped.
tasks.processResources {
    from(layout.projectDirectory.dir("../schema")) {
        include("scan-v1.json")
        into("schema")
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.test {
    // HookGoldenPayloadsTest validates these against the scan schema; re-run when goldens change.
    inputs.dir("../hook/test/cases")
        .withPropertyName("hookGoldens")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}
