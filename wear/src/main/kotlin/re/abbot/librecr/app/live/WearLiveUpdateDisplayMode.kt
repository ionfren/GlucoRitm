package re.abbot.librecr.app.live

/** Saved independently from opt-in, so hiding Live Updates preserves the chosen presentation. */
enum class WearLiveUpdateDisplayMode(val preferenceValue: String) {
    FULL("full"),
    CUSTOM("custom"),
    APP_ICON("app_icon");

    fun fields(customFields: Set<WearLiveUpdateField>): Set<WearLiveUpdateField> = when (this) {
        FULL -> WearLiveUpdateField.ALL
        CUSTOM -> customFields.ifEmpty { WearLiveUpdateField.ALL }
        APP_ICON -> emptySet()
    }

    companion object {
        fun fromPreference(value: String?): WearLiveUpdateDisplayMode =
            entries.firstOrNull { it.preferenceValue == value } ?: FULL
    }
}

enum class WearLiveUpdateField(val preferenceValue: String) {
    TREND("trend"), GLUCOSE("glucose"), DELTA("delta"), AGE("age");

    companion object {
        val ALL = entries.toSet()

        fun fromPreference(values: Set<String>?): Set<WearLiveUpdateField> =
            entries.filterTo(mutableSetOf()) { it.preferenceValue in values.orEmpty() }.ifEmpty { ALL }
    }
}
