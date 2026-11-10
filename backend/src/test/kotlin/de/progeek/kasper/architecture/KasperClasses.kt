package de.progeek.kasper.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaMethod
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent

const val KASPER_PACKAGE = "de.progeek.kasper"

val BASE_MODULE_PACKAGES = arrayOf("$KASPER_PACKAGE.common..", "$KASPER_PACKAGE.config..", "$KASPER_PACKAGE.web..")

fun JavaClass.topLevelSimpleName(): String = name.substringAfterLast('.').substringBefore('$')

val kotlinSynthetic: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("are Kotlin synthetic classes") { javaClass ->
        javaClass.name.contains('$') || javaClass.simpleName.endsWith("Kt")
    }

val partOfRepository: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("are part of a Kasper *Repository class") { javaClass ->
        javaClass.packageName.startsWith(KASPER_PACKAGE) && javaClass.topLevelSimpleName().endsWith("Repository")
    }

val repositoryClasses: DescribedPredicate<JavaClass> =
    DescribedPredicate.describe("are Kasper *Repository classes") { javaClass ->
        javaClass.packageName.startsWith(KASPER_PACKAGE) && !javaClass.name.contains('$') && javaClass.simpleName.endsWith("Repository")
    }

fun methodNamed(declaringClass: Class<*>, methodName: String): DescribedPredicate<JavaMethod> =
    DescribedPredicate.describe("${declaringClass.simpleName}.$methodName") { method ->
        method.owner.isEquivalentTo(declaringClass) && method.name == methodName
    }

val onlyBeAccessedFromTheirOwnPackage: ArchCondition<JavaClass> =
    object : ArchCondition<JavaClass>("only be accessed from their own package") {
        override fun check(item: JavaClass, events: ConditionEvents) {
            item.directDependenciesToSelf
                .filter { it.originClass.packageName != item.packageName }
                .forEach { events.add(SimpleConditionEvent.violated(it, it.description)) }
        }
    }
