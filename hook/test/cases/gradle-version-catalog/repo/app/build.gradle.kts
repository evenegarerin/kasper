plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.spring.boot)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.bundles.networking)
    implementation(platform(libs.compose.bom))
    implementation("io.ktor:ktor-server-core:${libs.versions.ktor.get()}")
    implementation("androidx.room:room-ktx:${libs.versions.room.get()}")
    testImplementation(libs.junit)
    lintChecks(tools.ktlint)
}
