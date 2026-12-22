package features.subscription

import database.tables.SubscriptionState
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tests for reading Google Play subscription answers */

class PlayParsingTest {
    private fun body(
        state: String = "SUBSCRIPTION_STATE_ACTIVE",
        acknowledgement: String = "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED",
        lineItems: String = """[{"productId":"bloomit_premium","expiryTime":"2027-01-22T10:00:00.000Z",
            "autoRenewingPlan":{"autoRenewEnabled":true},"offerDetails":{"basePlanId":"monthly"}}]""",
    ) = """
        {
          "kind": "androidpublisher#subscriptionPurchaseV2",
          "subscriptionState": "$state",
          "acknowledgementState": "$acknowledgement",
          "externalAccountIdentifiers": {"obfuscatedExternalAccountId": "bloomit-42"},
          "lineItems": $lineItems
        }
    """.trimIndent()

    @Test
    fun `active subscription is read`() {
        val purchase = PlayParsing.parse(body())!!
        assertEquals(SubscriptionState.ACTIVE, purchase.state)
        assertEquals("bloomit_premium", purchase.productId)
        assertEquals("monthly", purchase.basePlanId)
        assertEquals(OffsetDateTime.parse("2027-01-22T10:00:00Z").toInstant(), purchase.expiresAt.toInstant())
        assertTrue(purchase.autoRenewing)
        assertTrue(purchase.acknowledged)
        assertEquals("bloomit-42", purchase.obfuscatedAccountId)
    }

    @Test
    fun `the line item that ends last is used`() {
        val lines = """[
            {"productId":"bloomit_premium","expiryTime":"2027-01-22T10:00:00Z","offerDetails":{"basePlanId":"monthly"}},
            {"productId":"bloomit_premium","expiryTime":"2027-12-22T10:00:00Z","offerDetails":{"basePlanId":"yearly"}}
        ]"""
        assertEquals("yearly", PlayParsing.parse(body(lineItems = lines))?.basePlanId)
    }

    @Test
    fun `pending acknowledgement is reported`() {
        assertFalse(PlayParsing.parse(body(acknowledgement = "ACKNOWLEDGEMENT_STATE_PENDING"))!!.acknowledged)
    }

    @Test
    fun `every Google state is mapped`() {
        assertEquals(SubscriptionState.GRACE_PERIOD, PlayParsing.stateOf("SUBSCRIPTION_STATE_IN_GRACE_PERIOD"))
        assertEquals(SubscriptionState.ON_HOLD, PlayParsing.stateOf("SUBSCRIPTION_STATE_ON_HOLD"))
        assertEquals(SubscriptionState.CANCELED, PlayParsing.stateOf("SUBSCRIPTION_STATE_CANCELED"))
        assertEquals(SubscriptionState.EXPIRED, PlayParsing.stateOf("SUBSCRIPTION_STATE_EXPIRED"))
        assertEquals(SubscriptionState.EXPIRED, PlayParsing.stateOf(null))
    }

    @Test
    fun `only access giving states open Premium`() {
        assertTrue(SubscriptionState.CANCELED.givesAccess)
        assertFalse(SubscriptionState.ON_HOLD.givesAccess)
        assertFalse(SubscriptionState.PENDING.givesAccess)
    }

    @Test
    fun `broken answers give null`() {
        assertNull(PlayParsing.parse("not json"))
        assertNull(PlayParsing.parse(body(lineItems = "[]")))
        assertNull(PlayParsing.parse(body(lineItems = """[{"productId":"x","expiryTime":"tomorrow"}]""")))
    }

    @Test
    fun `plan names come from the base plan id`() {
        assertEquals("MONTHLY", PlayParsing.planOf("monthly"))
        assertEquals("YEARLY", PlayParsing.planOf("premium-yearly"))
        assertNull(PlayParsing.planOf(null))
    }
}
