package de.progeek.kasper.common

import jakarta.validation.Constraint
import jakarta.validation.ConstraintValidator
import jakarta.validation.ConstraintValidatorContext
import jakarta.validation.Payload
import kotlin.reflect.KClass

@Target(AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
@Constraint(validatedBy = [UploadableEmailValidator::class])
annotation class UploadableEmail(
    val message: String = "must be a well-formed email address",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = [],
)

class UploadableEmailValidator : ConstraintValidator<UploadableEmail, String> {
    override fun isValid(value: String?, context: ConstraintValidatorContext): Boolean =
        value.isNullOrEmpty() || ScanSchema.isValidAuthorEmail(value)
}
