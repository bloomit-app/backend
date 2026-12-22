package database.tables

/** Enums stored as PostgreSQL enum types, with their database names */

enum class ProviderType(val db: String) {
    EMAIL("email"),
    GOOGLE("google");

    companion object {
        fun fromDb(value: String) = entries.first { it.db == value }
    }
}

enum class HabitType(val db: String, val premium: Boolean) {
    STEPS("steps", premium = false),
    WATER("water", premium = false),
    NUTRITION("nutrition", premium = true),
    SLEEP("sleep", premium = true),
    FASTING("fasting", premium = true),
    BREATHING("breathing", premium = true);

    companion object {
        fun fromDb(value: String) = entries.first { it.db == value }
        fun fromApi(value: String): HabitType? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

enum class TreeSpecies(val db: String) {
    OAK("oak"),
    CHERRY("cherry"),
    MAPLE("maple"),
    JACARANDA("jacaranda");

    companion object {
        val DEFAULT = OAK
        fun fromDb(value: String) = entries.first { it.db == value }
        fun fromApi(value: String): TreeSpecies? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

enum class TreeDecor(val db: String) {
    MEADOW("meadow"),
    MOUNTAIN("mountain"),
    SEASIDE("seaside"),
    FOREST("forest"),
    WINTER("winter");

    companion object {
        val DEFAULT = MEADOW
        fun fromDb(value: String) = entries.first { it.db == value }
        fun fromApi(value: String): TreeDecor? = entries.firstOrNull { it.name.equals(value, ignoreCase = true) }
    }
}

enum class SubscriptionState(val db: String) {
    PENDING("pending"),
    ACTIVE("active"),
    GRACE_PERIOD("grace_period"),
    ON_HOLD("on_hold"),
    PAUSED("paused"),
    CANCELED("canceled"),
    EXPIRED("expired");

    // A canceled subscription still gives access until its expiry date
    val givesAccess: Boolean get() = this == ACTIVE || this == GRACE_PERIOD || this == CANCELED

    companion object {
        fun fromDb(value: String) = entries.first { it.db == value }
    }
}
