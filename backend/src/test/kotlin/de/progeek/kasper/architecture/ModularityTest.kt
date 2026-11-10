package de.progeek.kasper.architecture

import de.progeek.kasper.KasperApplication
import org.junit.jupiter.api.Test
import org.springframework.modulith.core.ApplicationModules
import org.springframework.modulith.docs.Documenter

class ModularityTest {

    private val modules = ApplicationModules.of(KasperApplication::class.java)

    @Test
    fun `feature packages form application modules without cycles or illegal dependencies`() {
        modules.verify()
    }

    @Test
    fun `module documentation can be generated into the build directory`() {
        Documenter(modules).writeDocumentation()
    }
}
