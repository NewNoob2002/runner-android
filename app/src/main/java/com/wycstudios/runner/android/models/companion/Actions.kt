package com.wycstudios.runner.android.models.companion

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

@Serializable
enum class ActionKind {
    @SerialName("session")
    Session,

    @SerialName("tab")
    Tab,

    @SerialName("mission")
    Mission,

    @SerialName("project")
    Project,
}

@Serializable
data class ActionTarget(
    val kind: ActionKind,
    val id: String,
)

@Serializable(with = ActionPaneSerializer::class)
sealed class ActionPane {
    data class Split(
        val id: String,
        val split: SplitDirection,
        val sizes: List<Double>,
        val a: ActionPane,
        val b: ActionPane,
    ) : ActionPane() {
        init {
            require(sizes.size == 2) { "ActionPane.Split requires exactly two sizes." }
        }
    }

    data class Leaf(
        val id: String,
        val session: String? = null,
    ) : ActionPane()
}

internal object ActionPaneSerializer : KSerializer<ActionPane> {
    @Serializable
    private data class SplitWire(
        val id: String,
        val split: SplitDirection,
        val sizes: List<Double>,
        val a: ActionPane,
        val b: ActionPane,
    )

    @Serializable
    private data class LeafWire(
        val id: String,
        val session: String? = null,
    )

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("ActionPane")

    override fun serialize(encoder: Encoder, value: ActionPane) {
        val jsonEncoder = encoder as JsonEncoder
        val element = when (value) {
            is ActionPane.Split -> jsonEncoder.json.encodeToJsonElement(
                SplitWire(value.id, value.split, value.sizes, value.a, value.b),
            )
            is ActionPane.Leaf -> jsonEncoder.json.encodeToJsonElement(LeafWire(value.id, value.session))
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): ActionPane {
        val jsonDecoder = decoder as JsonDecoder
        val obj = jsonDecoder.decodeJsonElement() as? JsonObject
            ?: throw SerializationException("ActionPane must be a JSON object.")
        return if ("split" in obj) {
            val wire = jsonDecoder.json.decodeFromJsonElement<SplitWire>(obj)
            if (wire.sizes.size != 2) {
                throw SerializationException("ActionPane.Split sizes must have length 2.")
            }
            ActionPane.Split(wire.id, wire.split, wire.sizes, wire.a, wire.b)
        } else {
            val wire = jsonDecoder.json.decodeFromJsonElement<LeafWire>(obj)
            ActionPane.Leaf(wire.id, wire.session)
        }
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class WorktreeSpec(
    val branch: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val base: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class WorktreeArchiveSessionTarget(
    val id: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val withMissions: Boolean = false,
)

sealed class FieldPatch<out T> {
    data object Unchanged : FieldPatch<Nothing>()
    data class Set<T>(val value: T) : FieldPatch<T>()
}

@Serializable(with = RolePermissionModeSerializer::class)
sealed interface RolePermissionMode {
    val wireValue: String
    fun effective(): RolePermissionMode = if (this is Unrecognized) Default else this

    data object Default : RolePermissionMode { override val wireValue = "default" }
    data object AcceptEdits : RolePermissionMode { override val wireValue = "acceptEdits" }
    data object Auto : RolePermissionMode { override val wireValue = "auto" }
    data object Bypass : RolePermissionMode { override val wireValue = "bypass" }
    data class Unrecognized(override val wireValue: String) : RolePermissionMode
}

internal object RolePermissionModeSerializer : WireEnumSerializer<RolePermissionMode>(
    serialName = "RolePermissionMode",
    known = listOf(
        RolePermissionMode.Default,
        RolePermissionMode.AcceptEdits,
        RolePermissionMode.Auto,
        RolePermissionMode.Bypass,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { RolePermissionMode.Unrecognized(it) },
)

@OptIn(ExperimentalSerializationApi::class)
sealed class ActionRequest {
    abstract val id: Long
    abstract fun withId(newId: Long): ActionRequest

    val wireType: String
        get() = when (this) {
            is Role -> "role"
            is Crew -> "crew"
            is CreateRole -> "createRole"
            is UpdateRole -> "updateRole"
            is DeleteRole -> "deleteRole"
            is CreateCrew -> "createCrew"
            is UpdateCrew -> "updateCrew"
            is DeleteCrew -> "deleteCrew"
            is AddSlot -> "addSlot"
            is UpdateSlot -> "updateSlot"
            is RemoveSlot -> "removeSlot"
            is ReorderSlots -> "reorderSlots"
            is RuntimeTaskStart -> "runtimeTaskStart"
            is RuntimeTask -> "runtimeTask"
            is Catalog -> "catalog"
            is Usage -> "usage"
            is Folders -> "folders"
            is StartChat -> "startChat"
            is StartShell -> "startShell"
            is Stop -> "stop"
            is MarkViewed -> "markViewed"
            is Resume -> "resume"
            is Restart -> "restart"
            is Fork -> "fork"
            is Close -> "close"
            is Rename -> "rename"
            is Archive -> "archive"
            is Layout -> "layout"
            is Pin -> "pin"
            is Move -> "move"
            is ReorderPinned -> "reorderPinned"
            is CreateProject -> "createProject"
            is UpdateProject -> "updateProject"
            is DeleteProject -> "deleteProject"
            is StartMission -> "startMission"
            is StopMission -> "stopMission"
            is ResumeMission -> "resumeMission"
            is LinkMission -> "linkMission"
            is UnlinkMission -> "unlinkMission"
            is AddMissionRole -> "addMissionRole"
            is RemoveMissionRole -> "removeMissionRole"
            is WorktreeCheckout -> "worktreeCheckout"
            is WorktreeList -> "worktreeList"
            is WorktreeBranches -> "worktreeBranches"
            is WorktreeCheck -> "worktreeCheck"
            is WorktreeArchivePreview -> "worktreeArchivePreview"
            is WorktreeRemove -> "worktreeRemove"
        }

    override fun toString(): String = "ActionRequest(type=$wireType, id=$id, [redacted])"

    @Serializable
    data class Role(override val id: Long, val role: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Crew(override val id: Long, val crew: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class CreateRole(
        override val id: Long,
        val handle: String,
        val name: String,
        val runtime: String,
        val command: String? = null,
        val args: List<String>,
        val workingDir: String? = null,
        val systemPrompt: String? = null,
        val model: String? = null,
        val effort: String? = null,
        val speed: String? = null,
        val permissionMode: RolePermissionMode? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class UpdateRole(
        override val id: Long,
        val role: String,
        val name: String,
        val runtime: String,
        val command: String? = null,
        val args: List<String>,
        val workingDir: String? = null,
        val systemPrompt: String? = null,
        val model: String? = null,
        val effort: String? = null,
        val speed: String? = null,
        val permissionMode: RolePermissionMode? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class DeleteRole(override val id: Long, val role: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class CreateCrew(
        override val id: Long,
        val name: String,
        val conventions: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class UpdateCrew(
        override val id: Long,
        val crew: String,
        val name: String,
        val conventions: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class DeleteCrew(override val id: Long, val crew: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class AddSlot(
        override val id: Long,
        val crew: String,
        val role: String,
        val handle: String,
        val runtime: String? = null,
        val model: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class UpdateSlot(
        override val id: Long,
        val slot: String,
        val handle: String,
        val runtime: String? = null,
        val model: String? = null,
        val effort: String? = null,
        val speed: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class RemoveSlot(override val id: Long, val slot: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class ReorderSlots(override val id: Long, val crew: String, val order: List<String>) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class RuntimeTaskStart(override val id: Long, val runtime: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class RuntimeTask(override val id: Long, val runtime: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Catalog(override val id: Long) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Usage(override val id: Long, val popover: Boolean) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Folders(override val id: Long, val path: String? = null) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class StartChat(
        override val id: Long,
        val role: String? = null,
        val runtime: String? = null,
        val model: String? = null,
        val effort: String? = null,
        val speed: String? = null,
        val project: String? = null,
        val cwd: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val worktree: WorktreeSpec? = null,
        val cols: Int,
        val rows: Int,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class StartShell(
        override val id: Long,
        val project: String? = null,
        val cwd: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val worktree: WorktreeSpec? = null,
        val cols: Int,
        val rows: Int,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Stop(override val id: Long, val session: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class MarkViewed(override val id: Long, val session: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Resume(
        override val id: Long,
        val session: String,
        val cols: Int,
        val rows: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val restoreInMain: Boolean = false,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Restart(
        override val id: Long,
        val session: String,
        val cols: Int,
        val rows: Int,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Fork(
        override val id: Long,
        val session: String,
        val title: String? = null,
        val cols: Int,
        val rows: Int,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Close(override val id: Long, val session: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Rename(
        override val id: Long,
        val target: ActionTarget,
        val name: String,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Archive(
        override val id: Long,
        val target: ActionTarget,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val withMissions: Boolean = false,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Layout(
        override val id: Long,
        val target: ActionTarget,
        val project: String? = null,
        val name: String,
        val panes: ActionPane,
        val shells: List<String>,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Pin(
        override val id: Long,
        val target: ActionTarget,
        val pinned: Boolean,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class Move(
        override val id: Long,
        val target: ActionTarget,
        val project: String? = null,
        val order: List<ActionTarget>,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class ReorderPinned(
        override val id: Long,
        val order: List<ActionTarget>,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class CreateProject(
        override val id: Long,
        val name: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val path: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    data class UpdateProject(
        override val id: Long,
        val project: String,
        val name: String? = null,
        val path: FieldPatch<String?> = FieldPatch.Unchanged,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class DeleteProject(
        override val id: Long,
        val project: String,
        val force: Boolean,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val keepMembers: Boolean = false,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class StartMission(
        override val id: Long,
        val crew: String,
        val project: String? = null,
        val title: String,
        val goal: String? = null,
        val cwd: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val worktree: WorktreeSpec? = null,
        val cols: Int,
        val rows: Int,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class StopMission(override val id: Long, val mission: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class ResumeMission(
        override val id: Long,
        val mission: String,
        val cols: Int,
        val rows: Int,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val restoreInMain: Boolean = false,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class LinkMission(
        override val id: Long,
        val mission: String,
        val session: String,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class UnlinkMission(override val id: Long, val mission: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class AddMissionRole(
        override val id: Long,
        val mission: String,
        val role: String,
        val handle: String? = null,
        val runtime: String? = null,
        val model: String? = null,
        val effort: String? = null,
        val speed: String? = null,
        val task: String? = null,
        val cols: Int,
        val rows: Int,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class RemoveMissionRole(
        override val id: Long,
        val mission: String,
        val handle: String,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class WorktreeCheckout(
        override val id: Long,
        val cwd: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val project: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class WorktreeList(override val id: Long, val cwd: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class WorktreeBranches(override val id: Long, val cwd: String) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class WorktreeCheck(
        override val id: Long,
        val cwd: String,
        val branch: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val base: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class WorktreeArchivePreview(
        override val id: Long,
        val sessions: List<WorktreeArchiveSessionTarget> = emptyList(),
        val missions: List<String> = emptyList(),
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    @Serializable
    data class WorktreeRemove(
        override val id: Long,
        val mainCheckout: String,
        val path: String,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val branch: String? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val commit: String? = null,
    ) : ActionRequest() {
        override fun withId(newId: Long) = copy(id = newId)
        override fun toString(): String = super.toString()
    }

    companion object {
        val NAMES: Set<String> = setOf(
            "role",
            "crew",
            "createRole",
            "updateRole",
            "deleteRole",
            "createCrew",
            "updateCrew",
            "deleteCrew",
            "addSlot",
            "updateSlot",
            "removeSlot",
            "reorderSlots",
            "runtimeTaskStart",
            "runtimeTask",
            "catalog",
            "usage",
            "folders",
            "startChat",
            "startShell",
            "stop",
            "markViewed",
            "resume",
            "restart",
            "fork",
            "close",
            "rename",
            "archive",
            "layout",
            "pin",
            "move",
            "reorderPinned",
            "createProject",
            "updateProject",
            "deleteProject",
            "startMission",
            "stopMission",
            "resumeMission",
            "linkMission",
            "unlinkMission",
            "addMissionRole",
            "removeMissionRole",
            "worktreeCheckout",
            "worktreeList",
            "worktreeBranches",
            "worktreeCheck",
            "worktreeArchivePreview",
            "worktreeRemove",
        )
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class FolderPage(
    val path: String,
    val parent: String? = null,
    val folders: List<String>,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val drives: List<String> = emptyList(),
)

@Serializable
data class Catalog(
    val roles: List<CatalogRole>,
    val runtimes: List<CatalogRuntime>,
    val accounts: List<CatalogName>,
    val activeAccount: String,
    val crews: List<CatalogCrew>,
    val projects: List<CatalogProject>,
    val recentFolders: List<String>,
)

@Serializable
data class CatalogName(
    val id: String,
    val name: String,
)

@Serializable
data class CatalogRole(
    val id: String,
    val name: String,
    val handle: String,
    val runtime: String,
    val model: String? = null,
    val effort: String? = null,
    val speed: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CatalogRuntime(
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val installedVersion: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val availableVersion: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val minVersion: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val belowMinimum: Boolean = false,
    val name: String,
    val label: String,
    val available: Boolean,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val enabled: Boolean = true,
    val nativeFork: Boolean,
    val defaultModel: String? = null,
    val defaultEffort: String? = null,
    val models: List<CatalogOption>,
    val efforts: List<CatalogOption>,
    val speeds: List<String>,
)

@Serializable
data class CatalogOption(
    val value: String,
    val label: String,
    val supportedEfforts: List<String>? = null,
)

@Serializable
data class CatalogCrew(
    val id: String,
    val name: String,
    val slots: List<CatalogSlot>,
)

@Serializable
data class CatalogSlot(
    val handle: String,
    val role: String,
    val lead: Boolean,
)

@Serializable
data class CatalogProject(
    val id: String,
    val name: String,
    val path: String? = null,
)

@Serializable
data class RoleRecord(
    val id: String,
    val handle: String,
    val name: String,
    val runtime: String,
    val command: String,
    val args: List<String>,
    val workingDir: String? = null,
    val systemPrompt: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val speed: String? = null,
    val permissionMode: RolePermissionMode? = null,
)

@Serializable
data class CrewRecord(
    val id: String,
    val name: String,
    val conventions: String? = null,
    val slots: List<SlotRecord>,
)

@Serializable
data class SlotRecord(
    val id: String,
    val handle: String,
    val role: String,
    val lead: Boolean,
    val runtime: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val speed: String? = null,
)

@Serializable
data class Usage(
    val agents: List<UsageAgent>,
    val refreshing: Boolean,
    val activeClaudeAccount: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class UsageAgent(
    val name: String,
    val value: UsageValue? = null,
    val error: UsageUnavailableReason? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val sidebar: Boolean = true,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class UsageValue(
    val windows: List<UsageWindow>,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val credits: UsageCredits? = null,
    val updatedAt: String,
)

@Serializable
data class UsageWindow(
    val name: String,
    val usedPercent: Double,
    val resetsAt: String? = null,
)

@Serializable
data class UsageCredits(
    val balance: String? = null,
    val hasCredits: Boolean,
    val unlimited: Boolean,
)

@Serializable(with = UsageUnavailableReasonSerializer::class)
sealed interface UsageUnavailableReason {
    val wireValue: String
    fun effective(): UsageUnavailableReason = if (this is Unrecognized) InvalidResponse else this

    data object SignIn : UsageUnavailableReason { override val wireValue = "signIn" }
    data object KeychainDenied : UsageUnavailableReason { override val wireValue = "keychainDenied" }
    data object KeychainUnavailable : UsageUnavailableReason { override val wireValue = "keychainUnavailable" }
    data object ClaudeUnreachable : UsageUnavailableReason { override val wireValue = "claudeUnreachable" }
    data object CodexNoAnswer : UsageUnavailableReason { override val wireValue = "codexNoAnswer" }
    data object AntigravityNoAnswer : UsageUnavailableReason { override val wireValue = "antigravityNoAnswer" }
    data object InvalidResponse : UsageUnavailableReason { override val wireValue = "invalidResponse" }
    data class Unrecognized(override val wireValue: String) : UsageUnavailableReason
}

internal object UsageUnavailableReasonSerializer : WireEnumSerializer<UsageUnavailableReason>(
    serialName = "UsageUnavailableReason",
    known = listOf(
        UsageUnavailableReason.SignIn,
        UsageUnavailableReason.KeychainDenied,
        UsageUnavailableReason.KeychainUnavailable,
        UsageUnavailableReason.ClaudeUnreachable,
        UsageUnavailableReason.CodexNoAnswer,
        UsageUnavailableReason.AntigravityNoAnswer,
        UsageUnavailableReason.InvalidResponse,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { UsageUnavailableReason.Unrecognized(it) },
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class WorktreeCheckoutResult(
    val checkout: Checkout,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val defaultBase: String? = null,
)

@Serializable(with = WorktreeOccupantKindSerializer::class)
sealed interface WorktreeOccupantKind {
    val wireValue: String
    fun effective(): WorktreeOccupantKind = if (this is Unrecognized) Chat else this

    data object Chat : WorktreeOccupantKind { override val wireValue = "chat" }
    data object Terminal : WorktreeOccupantKind { override val wireValue = "terminal" }
    data object MissionSlot : WorktreeOccupantKind { override val wireValue = "missionSlot" }
    data class Unrecognized(override val wireValue: String) : WorktreeOccupantKind
}

internal object WorktreeOccupantKindSerializer : WireEnumSerializer<WorktreeOccupantKind>(
    serialName = "WorktreeOccupantKind",
    known = listOf(
        WorktreeOccupantKind.Chat,
        WorktreeOccupantKind.Terminal,
        WorktreeOccupantKind.MissionSlot,
    ).associateBy { it.wireValue },
    toWire = { it.wireValue },
    unrecognized = { WorktreeOccupantKind.Unrecognized(it) },
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class WorktreeOccupant(
    val kind: WorktreeOccupantKind,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val handle: String? = null,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class WorktreeListEntry(
    val path: String,
    val kind: CheckoutKind,
    val managed: Boolean,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val branch: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val commit: String? = null,
    val locked: Boolean = false,
    val prunable: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val uncommitted: Int? = null,
    val occupants: List<WorktreeOccupant> = emptyList(),
    val launchCwd: String,
)

@Serializable
data class WorktreeListResult(
    val mainCheckout: String,
    val entries: List<WorktreeListEntry> = emptyList(),
)

@Serializable
data class WorktreeRemoteBranches(
    val remote: String,
    val branches: List<String> = emptyList(),
)

@Serializable
data class WorktreeBranchesResult(
    val local: List<String> = emptyList(),
    val remotes: List<WorktreeRemoteBranches> = emptyList(),
)

@Serializable(with = WorktreeCheckResultSerializer::class)
sealed class WorktreeCheckResult {
    data class NewBranch(val base: String, val path: String) : WorktreeCheckResult()
    data class ExistingBranch(val commit: String, val path: String) : WorktreeCheckResult()
    data class AlreadyCheckedOut(val path: String) : WorktreeCheckResult()
    data class Invalid(val reason: String) : WorktreeCheckResult()
    data class Unknown(val raw: JsonElement) : WorktreeCheckResult()
}

internal object WorktreeCheckResultSerializer : KSerializer<WorktreeCheckResult> {
    @Serializable
    private data class NewBranchWire(val status: String = "newBranch", val base: String, val path: String)

    @Serializable
    private data class ExistingBranchWire(val status: String = "existingBranch", val commit: String, val path: String)

    @Serializable
    private data class AlreadyCheckedOutWire(val status: String = "alreadyCheckedOut", val path: String)

    @Serializable
    private data class InvalidWire(val status: String = "invalid", val reason: String)

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("WorktreeCheckResult")

    override fun serialize(encoder: Encoder, value: WorktreeCheckResult) {
        val jsonEncoder = encoder as JsonEncoder
        val element = when (value) {
            is WorktreeCheckResult.NewBranch -> jsonEncoder.json.encodeToJsonElement(NewBranchWire(base = value.base, path = value.path))
            is WorktreeCheckResult.ExistingBranch -> jsonEncoder.json.encodeToJsonElement(ExistingBranchWire(commit = value.commit, path = value.path))
            is WorktreeCheckResult.AlreadyCheckedOut -> jsonEncoder.json.encodeToJsonElement(AlreadyCheckedOutWire(path = value.path))
            is WorktreeCheckResult.Invalid -> jsonEncoder.json.encodeToJsonElement(InvalidWire(reason = value.reason))
            is WorktreeCheckResult.Unknown -> value.raw
        }
        jsonEncoder.encodeJsonElement(element)
    }

    override fun deserialize(decoder: Decoder): WorktreeCheckResult {
        val jsonDecoder = decoder as JsonDecoder
        val element = jsonDecoder.decodeJsonElement()
        val obj = element as? JsonObject
            ?: throw SerializationException("WorktreeCheckResult must be a JSON object.")
        val status = (obj["status"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw SerializationException("WorktreeCheckResult requires status.")
        return when (status) {
            "newBranch" -> {
                val wire = jsonDecoder.json.decodeFromJsonElement<NewBranchWire>(obj)
                WorktreeCheckResult.NewBranch(wire.base, wire.path)
            }
            "existingBranch" -> {
                val wire = jsonDecoder.json.decodeFromJsonElement<ExistingBranchWire>(obj)
                WorktreeCheckResult.ExistingBranch(wire.commit, wire.path)
            }
            "alreadyCheckedOut" -> {
                val wire = jsonDecoder.json.decodeFromJsonElement<AlreadyCheckedOutWire>(obj)
                WorktreeCheckResult.AlreadyCheckedOut(wire.path)
            }
            "invalid" -> {
                val wire = jsonDecoder.json.decodeFromJsonElement<InvalidWire>(obj)
                WorktreeCheckResult.Invalid(wire.reason)
            }
            else -> WorktreeCheckResult.Unknown(element)
        }
    }
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class WorktreeArchiveCandidate(
    val mainCheckout: String,
    val path: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val branch: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val commit: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val uncommitted: Int? = null,
)

@Serializable
data class WorktreeArchivePreviewResult(
    val linkedMissions: List<String> = emptyList(),
    val candidates: List<WorktreeArchiveCandidate> = emptyList(),
)

@Serializable
data class WorktreeRemoveResult(
    val path: String,
)

@Serializable
data class AttachResult(
    val resumed: Boolean = false,
)

@Serializable
data class SessionCreatedResult(
    val session: String,
)

@Serializable
data class MissionCreatedResult(
    val mission: String,
)

@Serializable
data class MissionRoleAddedResult(
    val mission: String,
    val handle: String,
    val session: String,
)

@Serializable
data class MissionResumedResult(
    val mission: String,
    val sessions: List<String>,
)

@Serializable
data class LayoutResult(
    val target: ActionTarget,
)

@Serializable
data class ProjectCreatedResult(
    val project: String,
)

@Serializable
data class DeleteProjectResult(
    val archivedMissions: List<String> = emptyList(),
    val archivedSessions: List<String> = emptyList(),
)
