package de.progeek.kasper.security

import java.io.Serializable

data class KasperPrincipal(val userId: Long, val credentialVersion: Int) : Serializable {
    override fun toString(): String = "KasperPrincipal(userId=$userId)"

    companion object {
        private const val serialVersionUID = 2L
    }
}
