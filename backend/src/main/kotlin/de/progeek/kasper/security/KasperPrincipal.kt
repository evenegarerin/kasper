package de.progeek.kasper.security

import java.io.Serializable

data class KasperPrincipal(val userId: Long) : Serializable {
    override fun toString(): String = "KasperPrincipal(userId=$userId)"

    companion object {
        private const val serialVersionUID = 1L
    }
}
