package de.progeek.kasper.security

import java.io.Serializable

/** Principal stored in the session's SecurityContext after login. Holds only the user id. */
data class KasperPrincipal(val userId: Long) : Serializable {
    override fun toString(): String = "KasperPrincipal(userId=$userId)"

    companion object {
        private const val serialVersionUID = 1L
    }
}
