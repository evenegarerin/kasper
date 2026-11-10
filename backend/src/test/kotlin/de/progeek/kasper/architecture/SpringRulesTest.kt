package de.progeek.kasper.architecture

import com.tngtech.archunit.base.DescribedPredicate.not
import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noMethods
import de.progeek.kasper.KasperApplication
import de.progeek.kasper.auth.LoginRateLimiter
import de.progeek.kasper.ingest.IngestRateLimiter
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.web.bind.annotation.RestController

@AnalyzeClasses(packagesOf = [KasperApplication::class], importOptions = [ImportOption.DoNotIncludeTests::class])
class SpringRulesTest {

    private val perInstanceInMemoryCleanups =
        methodNamed(LoginRateLimiter::class.java, "purgeExpired")
            .or(methodNamed(IngestRateLimiter::class.java, "purgeExpired"))

    @ArchTest
    val `scheduled jobs hold a ShedLock lock`: ArchRule =
        methods()
            .that().areAnnotatedWith(Scheduled::class.java)
            .and(not(perInstanceInMemoryCleanups))
            .should().beAnnotatedWith(SchedulerLock::class.java)
            .because("with several instances a job must run once per cluster; only cleanups of per-instance memory may run everywhere")

    @ArchTest
    val `transactional event listeners are application module listeners`: ArchRule =
        methods()
            .that().areMetaAnnotatedWith(TransactionalEventListener::class.java)
            .should().beAnnotatedWith(ApplicationModuleListener::class.java)
            .because("a listener runs asynchronously after commit, so a slow one must not hold up the request whose transaction published the event")

    @ArchTest
    val `transactional methods can be proxied`: ArchRule =
        methods()
            .that().areAnnotatedWith(Transactional::class.java)
            .should().notBePrivate()
            .andShould().notHaveModifier(JavaModifier.FINAL)
            .andShould().beDeclaredInClassesThat().doNotHaveModifier(JavaModifier.FINAL)
            .because("Spring silently ignores @Transactional where its proxy cannot override the method")

    @ArchTest
    val `transactional classes can be proxied`: ArchRule =
        classes()
            .that().areAnnotatedWith(Transactional::class.java)
            .should().notHaveModifier(JavaModifier.FINAL)
            .allowEmptyShould(true)
            .because("Spring silently ignores @Transactional where its proxy cannot subclass the class")

    @ArchTest
    val `controllers are not transactional`: ArchRule =
        noClasses()
            .that().areAnnotatedWith(RestController::class.java)
            .should().beAnnotatedWith(Transactional::class.java)
            .because("transactions are demarcated in services, not around HTTP handling")

    @ArchTest
    val `controller methods are not transactional`: ArchRule =
        noMethods()
            .that().areDeclaredInClassesThat().areAnnotatedWith(RestController::class.java)
            .should().beAnnotatedWith(Transactional::class.java)
            .because("transactions are demarcated in services, not around HTTP handling")

    @ArchTest
    val `rest controllers are named Controller`: ArchRule =
        classes()
            .that().areAnnotatedWith(RestController::class.java)
            .and(not(kotlinSynthetic))
            .should().haveSimpleNameEndingWith("Controller")

    @ArchTest
    val `repositories are named Repository`: ArchRule =
        classes()
            .that().areAnnotatedWith(Repository::class.java)
            .and(not(kotlinSynthetic))
            .should().haveSimpleNameEndingWith("Repository")
}
