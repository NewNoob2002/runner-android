package com.wycstudios.runner.android.services.telemetry

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HeartbeatPayload(
    @SerialName("install_id") val installId: String,
    val version: String,
    @SerialName("build_stamp") val buildStamp: String,
    val channel: String,
    val arch: String,
    @SerialName("remote_enabled") val remoteEnabled: Boolean,
    val meta: HeartbeatMeta,
) {
    val os: String = "android"
}

@Serializable
data class HeartbeatMeta(
    @SerialName("remote_routes_enabled") val remoteRoutesEnabled: List<String>,
    @SerialName("remote_routes_used_7d") val remoteRoutesUsed7d: List<String>,
)

object TelemetryArch {
    fun fromAbi(abi: String?): String? = when (abi) {
        "arm64-v8a", "aarch64" -> "aarch64"
        "x86_64" -> "x86_64"
        else -> null
    }
}

data class TelemetryBuild(
    val version: String,
    val stamp: String,
    val channel: String,
    val arch: String?,
    val debug: Boolean,
) {
    val isDevBuild = debug || !Regex("[0-9]{8}\\.[0-9]{4}").matches(stamp)
}
