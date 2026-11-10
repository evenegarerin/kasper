package de.progeek.kasper.architecture

import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.GeneralCodingRules
import de.progeek.kasper.KasperApplication
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime

@AnalyzeClasses(packagesOf = [KasperApplication::class], importOptions = [ImportOption.DoNotIncludeTests::class])
class CodingRulesTest {

    @ArchTest
    val `no field injection`: ArchRule = GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION

    @ArchTest
    val `no generic exceptions`: ArchRule = GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS

    @ArchTest
    val `no standard streams`: ArchRule = GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS

    @ArchTest
    val `no java util logging`: ArchRule = GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING

    @ArchTest
    val `no Joda time`: ArchRule = GeneralCodingRules.NO_CLASSES_SHOULD_USE_JODATIME

    @ArchTest
    val `current time comes from the Clock bean`: ArchRule =
        noClasses()
            .should().callMethod(Instant::class.java, "now")
            .orShould().callMethod(LocalDate::class.java, "now")
            .orShould().callMethod(LocalDateTime::class.java, "now")
            .orShould().callMethod(LocalTime::class.java, "now")
            .orShould().callMethod(OffsetDateTime::class.java, "now")
            .orShould().callMethod(ZonedDateTime::class.java, "now")
            .orShould().callMethod(System::class.java, "currentTimeMillis")
            .because("tests control time through the Clock bean from ClockConfig; use now(clock) or clock.instant()")

    @ArchTest
    val `only config creates system clocks`: ArchRule =
        noClasses()
            .that().resideOutsideOfPackage("$KASPER_PACKAGE.config..")
            .should().callMethod(Clock::class.java, "systemUTC")
            .orShould().callMethod(Clock::class.java, "systemDefaultZone")
            .because("every component shares the Clock bean from ClockConfig so tests can replace it")
}
