package com.wycstudios.runner.android.services.update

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
        private val SIGNED_APK_FILENAME = Regex("^runner-android-v((?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*))\\.apk$")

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
