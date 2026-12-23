package com.wycstudios.runner.android.services.update

import java.util.Locale

data class ReleaseVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
) : Comparable<ReleaseVersion> {
    val tagName: String
        get() = "v$major.$minor.$patch"

    override fun compareTo(other: ReleaseVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val STRICT_SEMVER = Regex("^v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$")
        private val SIGNED_APK_FILENAME = Regex("^runner-gt-android-v((?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*))\\.apk$")

        fun parse(raw: String?): ReleaseVersion? {
            val trimmed = raw?.trim() ?: return null
            val match = STRICT_SEMVER.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            return ReleaseVersion(major = major, minor = minor, patch = patch)
        }

        fun parseFromApkFilename(fileName: String?): ReleaseVersion? {
            val trimmed = fileName?.trim() ?: return null
            val match = SIGNED_APK_FILENAME.matchEntire(trimmed) ?: return null
            return parse(match.groupValues[1])
        }
    }
}

data class NightlyVersion(
    val shortSha: String,
    val stamp: String,
) : Comparable<NightlyVersion> {
    val key: String
        get() = "nightly.$shortSha.$stamp"

    val displayLabel: String
        get() = "Nightly ($shortSha)"

    override fun compareTo(other: NightlyVersion): Int = stamp.compareTo(other.stamp)

    override fun toString(): String = key

    companion object {
        private val SHORT_SHA_PATTERN = Regex("^[0-9a-fA-F]{7}$")
        private val LONG_OR_SHORT_SHA_PATTERN = Regex("^[0-9a-fA-F]{7,40}$")
        private val STAMP_PATTERN = Regex("^[0-9]{8}\\.[0-9]{4}$")
        private val NIGHTLY_KEY_PATTERN = Regex("^nightly\\.([0-9a-fA-F]{7})\\.([0-9]{8}\\.[0-9]{4})$")
        private val SIGNED_APK_FILENAME = Regex("^runner-gt-android-nightly\\.([0-9a-fA-F]{7})\\.([0-9]{8}\\.[0-9]{4})\\.apk$")

        fun isValidStamp(raw: String?): Boolean {
            val trimmed = raw?.trim() ?: return false
            return STAMP_PATTERN.matches(trimmed)
        }

        fun normalizeShortSha(raw: String?): String? {
            val trimmed = raw?.trim() ?: return null
            if (!LONG_OR_SHORT_SHA_PATTERN.matches(trimmed)) return null
            return trimmed.lowercase(Locale.US).take(7)
        }

        fun create(shortSha: String?, stamp: String?): NightlyVersion? {
            val trimmedSha = shortSha?.trim() ?: return null
            val trimmedStamp = stamp?.trim() ?: return null
            if (!SHORT_SHA_PATTERN.matches(trimmedSha)) return null
            if (!STAMP_PATTERN.matches(trimmedStamp)) return null
            return NightlyVersion(
                shortSha = trimmedSha.lowercase(Locale.US),
                stamp = trimmedStamp,
            )
        }

        fun parse(raw: String?): NightlyVersion? {
            val trimmed = raw?.trim() ?: return null
            val match = NIGHTLY_KEY_PATTERN.matchEntire(trimmed) ?: return null
            return NightlyVersion(
                shortSha = match.groupValues[1].lowercase(Locale.US),
                stamp = match.groupValues[2],
            )
        }

        fun parseFromApkFilename(fileName: String?): NightlyVersion? {
            val trimmed = fileName?.trim() ?: return null
            if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains("..")) return null
            val match = SIGNED_APK_FILENAME.matchEntire(trimmed) ?: return null
            return NightlyVersion(
                shortSha = match.groupValues[1].lowercase(Locale.US),
                stamp = match.groupValues[2],
            )
        }
    }
}
