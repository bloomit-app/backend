package features.users.validators

import common.FieldError
import common.ValidationException
import common.toZoneIdOrNull
import features.users.NewUser
import features.users.RegisterRequest

/** Validates registration data */

object RegisterValidator {
    const val PASSWORD_MIN_LENGTH = 8
    const val PASSWORD_MAX_LENGTH = 128

    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private const val EMAIL_MAX_LENGTH = 254

    fun validate(request: RegisterRequest): NewUser {
        val errors = mutableListOf<FieldError>()

        val email = request.email.trim().lowercase()
        if (email.length > EMAIL_MAX_LENGTH || !EMAIL_REGEX.matches(email)) {
            errors += FieldError("email", "invalid_format", "Email address is not valid.")
        }

        val passwordLength = request.password.codePointCount(0, request.password.length)
        if (request.password.isBlank()) {
            errors += FieldError("password", "required", "Password is required.")
        }
        if (passwordLength < PASSWORD_MIN_LENGTH) {
            errors += FieldError("password", "too_short", "Password must be at least $PASSWORD_MIN_LENGTH characters. A passphrase works well.")
        }
        if (passwordLength > PASSWORD_MAX_LENGTH) {
            errors += FieldError("password", "too_long", "Password must be at most $PASSWORD_MAX_LENGTH characters.")
        }

        val displayName = ProfileValidator.cleanDisplayName(request.displayName, errors)

        if (!request.termsAccepted) {
            errors += FieldError("termsAccepted", "must_be_accepted", "You must accept the terms of use.")
        }

        val timezone = request.timezone?.let { raw ->
            raw.toZoneIdOrNull()?.id ?: run {
                errors += FieldError("timezone", "invalid_timezone", "Use a time zone name like Europe/Brussels.")
                null
            }
        } ?: "UTC"

        if (errors.isNotEmpty()) throw ValidationException(errors)
        return NewUser(email, request.password, displayName!!, timezone)
    }
}
