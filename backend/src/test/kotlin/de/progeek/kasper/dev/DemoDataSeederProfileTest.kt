package de.progeek.kasper.dev

import de.progeek.kasper.IntegrationTest
import de.progeek.kasper.user.UserService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Uses the shared `test`-profile context: without the `dev` profile nothing is seeded. */
class DemoDataSeederProfileTest : IntegrationTest() {

    @Autowired lateinit var context: ApplicationContext

    @Autowired lateinit var userService: UserService

    @Test
    fun `no seeder and no demo user without the dev profile`() {
        assertTrue(context.getBeansOfType(DemoDataSeeder::class.java).isEmpty())
        assertNull(userService.findEmail("demo@kasper.dev"))
        assertNull(userService.findEmail("demo-seed@kasper.test"))
    }
}
