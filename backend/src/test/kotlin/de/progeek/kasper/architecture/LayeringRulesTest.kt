package de.progeek.kasper.architecture

import com.tngtech.archunit.base.DescribedPredicate.not
import com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import de.progeek.kasper.KasperApplication
import org.springframework.jdbc.core.JdbcOperations
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.RestController

@AnalyzeClasses(packagesOf = [KasperApplication::class], importOptions = [ImportOption.DoNotIncludeTests::class])
class LayeringRulesTest {

    @ArchTest
    val `SQL access goes through repositories`: ArchRule =
        noClasses()
            .that(not(partOfRepository))
            .and().resideOutsideOfPackage("$KASPER_PACKAGE.config..")
            .should().dependOnClassesThat(
                assignableTo(JdbcOperations::class.java)
                    .or(assignableTo(NamedParameterJdbcOperations::class.java))
                    .or(assignableTo(JdbcClient::class.java)),
            )
            .because("SQL belongs in *Repository classes; config may only wire infrastructure such as the ShedLock provider")

    @ArchTest
    val `repositories are only used inside their own feature package`: ArchRule =
        classes()
            .that(repositoryClasses)
            .should(onlyBeAccessedFromTheirOwnPackage)
            .because("other features go through the owning feature's services, so each feature owns its tables")

    @ArchTest
    val `controllers do not use repositories directly`: ArchRule =
        noClasses()
            .that().areAnnotatedWith(RestController::class.java)
            .should().dependOnClassesThat(partOfRepository)
            .because("controllers delegate to services, which own transactions and business rules")

    @ArchTest
    val `base modules do not depend on feature modules`: ArchRule =
        noClasses()
            .that().resideInAnyPackage(*BASE_MODULE_PACKAGES)
            .should().dependOnClassesThat(
                resideInAPackage("$KASPER_PACKAGE..").and(not(resideInAnyPackage(*BASE_MODULE_PACKAGES))),
            )
            .because("common, config and web are shared by every feature and must stay at the bottom of the dependency graph")

    @ArchTest
    val `production code does not depend on the dev module`: ArchRule =
        noClasses()
            .that().resideOutsideOfPackage("$KASPER_PACKAGE.dev..")
            .should().dependOnClassesThat().resideInAPackage("$KASPER_PACKAGE.dev..")
            .because("dev only seeds demo data and must be removable without touching the rest of the application")
}
