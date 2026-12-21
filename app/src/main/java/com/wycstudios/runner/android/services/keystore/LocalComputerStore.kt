package com.wycstudios.runner.android.services.keystore

import com.wycstudios.runner.android.models.Computer
import com.wycstudios.runner.android.models.ComputerRoutePolicy
import com.wycstudios.runner.android.models.DirectEndpoint
import com.wycstudios.runner.android.models.Fingerprint
import com.wycstudios.runner.android.models.HostInfo
import com.wycstudios.runner.android.models.OriginValidator
import com.wycstudios.runner.android.models.RouteKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
data class RelayRef(
    val hostId: String,
    val origin: String,
)

@Serializable
data class LearnedEndpoint(
    val endpoint: DirectEndpoint,
    val autoLearned: Boolean = false,
)

@Serializable
data class LocalComputer(
    val name: String,
    val info: HostInfo = HostInfo(),
    val pairedAt: String,
    val lastSeenAt: String? = null,
    val relay: RelayRef? = null,
    val lan: LearnedEndpoint? = null,
    val tailscale: LearnedEndpoint? = null,
    val routeOverride: ComputerRoutePolicy? = null,
) {
    val isTurnedOff: Boolean
        get() = routeOverride?.turnedOff == true

    fun availableRoutes(
        relayHostIdOverride: String? = null,
        accountOrigin: String? = null,
    ): List<RouteKind> = buildList {
        if (lan != null) add(RouteKind.Lan)
        if (tailscale != null) add(RouteKind.Tailscale)
        val matchingRelay = relay?.takeIf { accountOrigin == null || it.origin == accountOrigin }
        if (relayHostIdOverride != null || matchingRelay != null) add(RouteKind.Relay)
    }

    fun effectiveRoutes(
        globalPriority: List<RouteKind>,
        signedIn: Boolean,
        relayHostIdOverride: String? = null,
        accountOrigin: String? = null,
    ): List<RouteKind> {
        val policy = routeOverride
        if (policy?.turnedOff == true) return emptyList()
        val baseOrder = if (policy != null && !policy.useDefault && policy.order.isNotEmpty()) {
            RouteKind.normalizePriority(policy.order)
        } else {
            RouteKind.normalizePriority(globalPriority)
        }
        val disabled = policy?.disabled.orEmpty()
        val matchingLocalRelayId = relay?.takeIf { accountOrigin == null || it.origin == accountOrigin }?.hostId
        val relayId = relayHostIdOverride ?: matchingLocalRelayId
        return baseOrder
            .filter { it !in disabled }
            .filter { route ->
                when (route) {
                    RouteKind.Lan -> lan != null
                    RouteKind.Tailscale -> tailscale != null
                    RouteKind.Relay -> signedIn && relayId != null
                }
            }
    }
}

@Serializable
data class LocalDirectory(
    val version: Int = CURRENT_VERSION,
    val computers: Map<String, LocalComputer> = emptyMap(),
    val selectedFingerprint: String? = null,
) {
    val sessionsHost: String?
        get() = selectedFingerprint?.takeIf { it in computers }
            ?: computers.entries.firstOrNull { !it.value.isTurnedOff }?.key
            ?: computers.keys.firstOrNull()

    companion object {
        const val CURRENT_VERSION: Int = 1
    }
}

data class ImportEndpointsOutcome(
    val lanChanged: Boolean = false,
    val tailscaleChanged: Boolean = false,
) {
    val anyChanged: Boolean get() = lanChanged || tailscaleChanged
}

/**
 * Atomic JSON directory for paired computers (`paired-computers.json`) keyed by 20-hex fingerprint.
 * Corrupt or schema-invalid files are preserved as `paired-computers.json.bad`.
 */
class LocalComputerStore(
    private val rootDir: File,
) {
    private val lock = Any()
    private val file = File(rootDir, FILE_NAME)
    private val badFile = File(rootDir, BAD_FILE_NAME)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val _directory = MutableStateFlow(loadInternal())
    val directory: StateFlow<LocalDirectory> = _directory.asStateFlow()

    val current: LocalDirectory
        get() = _directory.value

    fun reload(): LocalDirectory = synchronized(lock) {
        val loaded = loadInternal()
        _directory.value = loaded
        loaded
    }

    fun get(fingerprint: String): LocalComputer? = _directory.value.computers[fingerprint]

    fun isTurnedOff(fingerprint: String): Boolean = get(fingerprint)?.isTurnedOff == true

    fun upsertPaired(
        fingerprint: String,
        name: String,
        pairedAt: String,
        info: HostInfo = HostInfo(),
        relay: RelayRef? = null,
        lan: DirectEndpoint? = null,
        tailscale: DirectEndpoint? = null,
        lastSeenAt: String? = null,
    ): LocalComputer = synchronized(lock) {
        require(Fingerprint.isValid(fingerprint)) { "Invalid fingerprint: $fingerprint" }
        val normalizedRelay = relay?.let {
            val canonical = OriginValidator.canonicalOrigin(it.origin).getOrElse { err ->
                throw IllegalArgumentException(err.message ?: "Invalid relay origin.")
            }
            require(it.hostId.toULongOrNull() != null) { "Invalid relay host id." }
            RelayRef(hostId = it.hostId, origin = canonical)
        }
        val existing = _directory.value.computers[fingerprint]
        var routeOverride = existing?.routeOverride
        val nextLan = lan?.let { LearnedEndpoint(it, autoLearned = false) } ?: existing?.lan
        val nextTs = tailscale?.let { LearnedEndpoint(it, autoLearned = false) } ?: existing?.tailscale
        val nextRelay = normalizedRelay ?: existing?.relay

        if (existing?.lan == null && nextLan != null) {
            routeOverride = disableIfTurnedOff(routeOverride, RouteKind.Lan)
        }
        if (existing?.tailscale == null && nextTs != null) {
            routeOverride = disableIfTurnedOff(routeOverride, RouteKind.Tailscale)
        }
        if (existing?.relay == null && nextRelay != null) {
            routeOverride = disableIfTurnedOff(routeOverride, RouteKind.Relay)
        }

        val entry = LocalComputer(
            name = name.trim().ifEmpty { existing?.name ?: fingerprint },
            info = if (info == HostInfo() && existing != null) existing.info else info,
            pairedAt = existing?.pairedAt ?: pairedAt,
            lastSeenAt = lastSeenAt ?: existing?.lastSeenAt,
            relay = nextRelay,
            lan = nextLan,
            tailscale = nextTs,
            routeOverride = routeOverride,
        )
        mutateAndSave { it.copy(computers = it.computers + (fingerprint to entry), selectedFingerprint = fingerprint) }
        entry
    }

    fun selectComputer(fingerprint: String) = synchronized(lock) {
        if (current.selectedFingerprint == fingerprint || fingerprint !in current.computers) return
        mutateAndSave { it.copy(selectedFingerprint = fingerprint) }
    }

    fun remove(fingerprint: String): Boolean = synchronized(lock) {
        if (fingerprint !in _directory.value.computers) return false
        mutateAndSave {
            it.copy(
                computers = it.computers - fingerprint,
                selectedFingerprint = it.selectedFingerprint?.takeUnless { fp -> fp == fingerprint },
            )
        }
        true
    }

    fun recordWelcomeMetadata(
        fingerprint: String,
        name: String,
        platform: String,
        runnerVersion: String,
        lan: DirectEndpoint? = null,
        tailscale: DirectEndpoint? = null,
        lastSeenAt: String? = null,
    ): Boolean = synchronized(lock) {
        val current = _directory.value.computers[fingerprint] ?: return false
        var updated = current
        val trimmedName = name.trim()
        if (trimmedName.isNotEmpty() && updated.name != trimmedName) {
            updated = updated.copy(name = trimmedName)
        }
        val trimmedPlatform = platform.trim()
        val trimmedVersion = runnerVersion.trim()
        val nextInfo = updated.info.copy(
            platform = trimmedPlatform.ifEmpty { updated.info.platform },
            runnerVersion = trimmedVersion.ifEmpty { updated.info.runnerVersion },
        )
        if (nextInfo != updated.info) {
            updated = updated.copy(info = nextInfo)
        }
        if (lastSeenAt != null && updated.lastSeenAt != lastSeenAt) {
            updated = updated.copy(lastSeenAt = lastSeenAt)
        }
        // Only auto-learn direct endpoints when no explicit manual endpoint overrides them.
        if (lan != null && (updated.lan == null || updated.lan.autoLearned)) {
            if (updated.lan?.endpoint != lan) {
                updated = updated.copy(lan = LearnedEndpoint(lan, autoLearned = true))
            }
        }
        if (tailscale != null && (updated.tailscale == null || updated.tailscale.autoLearned)) {
            if (updated.tailscale?.endpoint != tailscale) {
                updated = updated.copy(tailscale = LearnedEndpoint(tailscale, autoLearned = true))
            }
        }
        if (updated == current) return false
        mutateAndSave { it.copy(computers = it.computers + (fingerprint to updated)) }
        true
    }

    fun setSavedEndpoint(
        fingerprint: String,
        route: RouteKind,
        endpoint: DirectEndpoint,
    ): Result<LocalComputer> = synchronized(lock) {
        if (route == RouteKind.Relay) {
            return Result.failure(IllegalArgumentException("Only direct routes can have a manual address."))
        }
        val current = _directory.value.computers[fingerprint]
            ?: return Result.failure(IllegalStateException("Computer is not paired."))
        val nextEndpoint = LearnedEndpoint(endpoint, autoLearned = false)
        val policy = disableIfTurnedOff(current.routeOverride, route)
        val updated = when (route) {
            RouteKind.Lan -> current.copy(lan = nextEndpoint, routeOverride = policy)
            RouteKind.Tailscale -> current.copy(tailscale = nextEndpoint, routeOverride = policy)
            RouteKind.Relay -> current
        }
        mutateAndSave { it.copy(computers = it.computers + (fingerprint to updated)) }
        Result.success(updated)
    }

    fun importEndpoints(
        fingerprint: String,
        lan: DirectEndpoint?,
        tailscale: DirectEndpoint?,
    ): Result<ImportEndpointsOutcome> = synchronized(lock) {
        val current = _directory.value.computers[fingerprint]
            ?: return Result.failure(IllegalStateException("Computer is not paired."))
        var updated = current
        var lanChanged = false
        var tsChanged = false
        if (lan != null && current.lan?.endpoint != lan) {
            updated = updated.copy(
                lan = LearnedEndpoint(lan, autoLearned = false),
                routeOverride = disableIfTurnedOff(updated.routeOverride, RouteKind.Lan),
            )
            lanChanged = true
        }
        if (tailscale != null && current.tailscale?.endpoint != tailscale) {
            updated = updated.copy(
                tailscale = LearnedEndpoint(tailscale, autoLearned = false),
                routeOverride = disableIfTurnedOff(updated.routeOverride, RouteKind.Tailscale),
            )
            tsChanged = true
        }
        if (lanChanged || tsChanged) {
            mutateAndSave { it.copy(computers = it.computers + (fingerprint to updated)) }
        }
        Result.success(ImportEndpointsOutcome(lanChanged = lanChanged, tailscaleChanged = tsChanged))
    }

    fun setRoutePolicy(fingerprint: String, policy: ComputerRoutePolicy?): Boolean = synchronized(lock) {
        val current = _directory.value.computers[fingerprint] ?: return false
        val normalized = policy?.takeUnless { it.isDefault }
        if (current.routeOverride == normalized) return false
        val updated = current.copy(routeOverride = normalized)
        mutateAndSave { it.copy(computers = it.computers + (fingerprint to updated)) }
        true
    }

    fun setRouteEnabled(fingerprint: String, route: RouteKind, enabled: Boolean): Boolean = synchronized(lock) {
        val current = _directory.value.computers[fingerprint] ?: return false
        val policy = current.routeOverride ?: ComputerRoutePolicy()
        val nextDisabled = if (enabled) {
            policy.disabled.filterNot { it == route }
        } else {
            if (route in policy.disabled) policy.disabled else policy.disabled + route
        }
        val nextTurnedOff = if (enabled) false else policy.turnedOff
        val next = policy.copy(disabled = nextDisabled, turnedOff = nextTurnedOff)
        setRoutePolicy(fingerprint, next)
    }

    fun setTurnedOff(fingerprint: String, turnedOff: Boolean): Boolean = synchronized(lock) {
        val current = _directory.value.computers[fingerprint] ?: return false
        val policy = current.routeOverride ?: ComputerRoutePolicy()
        setRoutePolicy(fingerprint, policy.copy(turnedOff = turnedOff))
    }

    fun setRouteOrder(fingerprint: String, order: List<RouteKind>): Boolean = synchronized(lock) {
        val current = _directory.value.computers[fingerprint] ?: return false
        val normalizedOrder = RouteKind.normalizePriority(order)
        val policy = current.routeOverride ?: ComputerRoutePolicy()
        val useDefault = normalizedOrder == RouteKind.defaultPriority()
        val next = policy.copy(
            useDefault = useDefault,
            order = if (useDefault) emptyList() else normalizedOrder,
        )
        setRoutePolicy(fingerprint, next)
    }

    /**
     * Merges account Relay hosts into paired computers without overwriting direct endpoints.
     */
    fun mergeRelayHosts(
        origin: String,
        relayHosts: List<Computer>,
        pairedKeyFingerprints: Set<String>,
        pairedAtLookup: (String) -> String,
    ): Boolean = synchronized(lock) {
        val canonicalOrigin = OriginValidator.canonicalOrigin(origin).getOrNull() ?: return false
        val next = _directory.value.computers.toMutableMap()
        var changed = false
        for (host in relayHosts) {
            if (host.isSelf) continue
            if (host.fingerprint !in pairedKeyFingerprints) continue
            val relayId = host.relayHostId ?: continue
            val saved = next[host.fingerprint]
            val relayRef = RelayRef(hostId = relayId, origin = canonicalOrigin)
            val routeOverride = if (saved?.relay == null) {
                disableIfTurnedOff(saved?.routeOverride, RouteKind.Relay)
            } else {
                saved.routeOverride
            }
            val entry = LocalComputer(
                name = host.name.ifBlank { saved?.name ?: host.fingerprint },
                info = if (host.info == HostInfo() && saved != null) saved.info else host.info,
                pairedAt = saved?.pairedAt ?: pairedAtLookup(host.fingerprint),
                lastSeenAt = host.lastSeenAt ?: saved?.lastSeenAt,
                relay = relayRef,
                lan = saved?.lan,
                tailscale = saved?.tailscale,
                routeOverride = routeOverride,
            )
            if (entry != saved) {
                next[host.fingerprint] = entry
                changed = true
            }
        }
        if (changed) {
            mutateAndSave { it.copy(computers = next.toSortedMap()) }
        }
        changed
    }

    private fun disableIfTurnedOff(policy: ComputerRoutePolicy?, route: RouteKind): ComputerRoutePolicy? {
        if (policy == null || !policy.turnedOff) return policy
        return if (route in policy.disabled) policy else policy.copy(disabled = policy.disabled + route)
    }

    private fun loadInternal(): LocalDirectory {
        if (!file.exists()) return LocalDirectory()
        val raw = try {
            file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return LocalDirectory()
        }
        val parsed = try {
            json.decodeFromString(LocalDirectory.serializer(), raw)
        } catch (_: Exception) {
            null
        }
        if (parsed != null && isValidDirectory(parsed)) {
            return parsed
        }
        quarantineCorruptFile()
        return LocalDirectory()
    }

    private fun isValidDirectory(dir: LocalDirectory): Boolean {
        if (dir.version != LocalDirectory.CURRENT_VERSION) return false
        return dir.computers.all { (fp, computer) ->
            Fingerprint.isValid(fp) &&
                (computer.relay == null || (
                    computer.relay.hostId.toULongOrNull() != null &&
                        OriginValidator.canonicalOrigin(computer.relay.origin).getOrNull() == computer.relay.origin
                    ))
        }
    }

    private fun quarantineCorruptFile() {
        try {
            moveAtomically(file, badFile)
        } catch (_: Exception) {
            file.delete()
        }
    }

    private fun mutateAndSave(transform: (LocalDirectory) -> LocalDirectory) {
        val next = transform(_directory.value)
        saveAtomic(next)
        _directory.value = next
    }

    private fun saveAtomic(directory: LocalDirectory) {
        if (!rootDir.exists()) {
            rootDir.mkdirs()
        }
        val bytes = json.encodeToString(LocalDirectory.serializer(), directory).toByteArray(Charsets.UTF_8)
        val tmp = File.createTempFile("paired-computers-", ".tmp", rootDir)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            moveAtomically(tmp, file)
        } catch (err: Throwable) {
            tmp.delete()
            throw err
        }
    }

    companion object {
        const val FILE_NAME: String = "paired-computers.json"
        const val BAD_FILE_NAME: String = "paired-computers.json.bad"

        private fun moveAtomically(src: File, dst: File) {
            try {
                Files.move(
                    src.toPath(),
                    dst.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
