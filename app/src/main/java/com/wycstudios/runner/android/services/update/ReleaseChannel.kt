package com.wycstudios.runner.android.services.update

import java.util.Locale

enum class ReleaseChannel(
    val wireValue: String,
    val displayName: String,
    val releaseApiUrl: String,
    val releasePageUrl: String,
) {
    Production(
        wireValue = "production",
        displayName = "Stable",
        releaseApiUrl = UpdateHttpClient.LATEST_RELEASE_URL,
        releasePageUrl = "https://github.com/NewNoob2002/runner-android/releases/latest",
    ),
    Nightly(
        wireValue = "nightly",
        displayName = "Nightly",
        releaseApiUrl = UpdateHttpClient.NIGHTLY_RELEASE_URL,
        releasePageUrl = "https://github.com/NewNoob2002/runner-android/releases/tag/nightly",
    );

    val autoCheckIntervalMs: Long
        get() = when (this) {
            Production -> PRODUCTION_AUTO_CHECK_INTERVAL_MS
            Nightly -> NIGHTLY_AUTO_CHECK_INTERVAL_MS
        }

    companion object {
        const val PRODUCTION_AUTO_CHECK_INTERVAL_MS: Long = 24L * 60L * 60L * 1_000L
        const val NIGHTLY_AUTO_CHECK_INTERVAL_MS: Long = 6L * 60L * 60L * 1_000L

        fun fromRaw(raw: String?): ReleaseChannel = when (raw?.trim()?.lowercase(Locale.US)) {
            Nightly.wireValue -> Nightly
            else -> Production
        }

        fun parseStrict(raw: String?): ReleaseChannel? = when (raw?.trim()?.lowercase(Locale.US)) {
            Production.wireValue -> Production
            Nightly.wireValue -> Nightly
            else -> null
        }
    }
}
