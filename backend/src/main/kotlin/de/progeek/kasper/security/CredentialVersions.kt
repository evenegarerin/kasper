package de.progeek.kasper.security

fun interface CredentialVersions {
    fun currentVersion(userId: Long): Int?
}
