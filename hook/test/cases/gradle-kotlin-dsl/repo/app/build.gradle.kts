import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.springframework.boot")
    kotlin("plugin.spring") version "2.0.21"
}

val commonsVersion = "3.17.0"
val commonsLang = "org.apache.commons:commons-lang3:$commonsVersion"
val okhttpVersion: String = "4.12.0"
val description = "uses com.example:not-a-dependency:1.0 in a string"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

/*
dependencies {
    implementation("com.example:commented-block:1.0")
}
*/

dependencies {
    implementation(platform("org.springframework.boot:spring-boot-dependencies:3.3.4"))
    implementation(enforcedPlatform("com.fasterxml.jackson:jackson-bom:${property("jacksonVersion")}"))
    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation(commonsLang)
    implementation("com.squareup.okhttp3:okhttp:${okhttpVersion}")
    implementation("com.google.guava:guava:${project.property("guava.version")}")
    implementation(group = "io.micrometer", name = "micrometer-core", version = "1.13.5")
    implementation(kotlin("reflect"))
    implementation(kotlin("stdlib-jdk8", "2.0.21"))
    "kapt"("com.google.dagger:dagger-compiler:2.52")
    runtimeOnly("org.postgresql:postgresql:42.7.4") {
        because("the production database")
    }
    // implementation("com.example:commented-line:1.0")
    testImplementation("org.junit.jupiter:junit-jupiter:${rootProject.extra["junitVersion"]}")
    testImplementation("org.slf4j:slf4j-simple:${rootProject.extra["slf4jVersion"]}")
    testImplementation("io.mockk:mockk:1.+")
    testImplementation("org.assertj:assertj-core:[3.20, 4.0)")
    testImplementation("org.awaitility:awaitility:4.2.2!!")
    testImplementation("org.hamcrest:hamcrest:[2.0,3.0)!!2.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:latest.release")
    implementation("com.example:unresolved:$undefinedVersion")
    implementation(project(":lib"))
    implementation(files("libs/local.jar"))
    constraints {
        implementation("commons-io:commons-io:2.17.0")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}
