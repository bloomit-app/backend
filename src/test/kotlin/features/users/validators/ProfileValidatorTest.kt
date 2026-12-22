package features.users.validators

import common.ValidationException
import database.tables.TreeDecor
import database.tables.TreeSpecies
import features.users.ProfileAnswers
import features.users.UpdateMeRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests for profile changes: answers, tree look, name and time zone */

class ProfileValidatorTest {
    @Test
    fun `empty request changes nothing`() {
        val change = ProfileValidator.validate(UpdateMeRequest())
        assertNull(change.displayName)
        assertNull(change.species)
        assertNull(change.answers)
    }

    @Test
    fun `known answers and tree look are accepted`() {
        val change = ProfileValidator.validate(
            UpdateMeRequest(
                profile = ProfileAnswers("hiker", "daily", "less_stress", "advanced"),
                species = "cherry",
                decor = "SEASIDE",
                onboardingDone = true,
            )
        )
        assertEquals(TreeSpecies.CHERRY, change.species)
        assertEquals(TreeDecor.SEASIDE, change.decor)
        assertEquals("hiker", change.answers?.walkerType)
        assertEquals(true, change.onboardingDone)
    }

    @Test
    fun `unknown answers are refused with the field path`() {
        val e = assertFailsWith<ValidationException> {
            ProfileValidator.validate(UpdateMeRequest(profile = ProfileAnswers(walkerType = "astronaut")))
        }
        assertEquals("profile.walkerType", e.errors?.single()?.field)
    }

    @Test
    fun `unknown species and decor are refused`() {
        val e = assertFailsWith<ValidationException> {
            ProfileValidator.validate(UpdateMeRequest(species = "palm", decor = "moon"))
        }
        assertEquals(setOf("species", "decor"), e.errors.orEmpty().map { it.field }.toSet())
    }

    @Test
    fun `display name is trimmed`() {
        assertEquals("Sam", ProfileValidator.validate(UpdateMeRequest(displayName = "  Sam ")).displayName)
    }

    @Test
    fun `bad time zone is refused`() {
        val e = assertFailsWith<ValidationException> { ProfileValidator.validate(UpdateMeRequest(timezone = "Nowhere")) }
        assertTrue(e.errors.orEmpty().any { it.field == "timezone" })
    }
}
