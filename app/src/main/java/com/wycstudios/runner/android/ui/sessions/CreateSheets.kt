package com.wycstudios.runner.android.ui.sessions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wycstudios.runner.android.models.companion.Catalog
import com.wycstudios.runner.android.models.companion.CatalogProject
import com.wycstudios.runner.android.models.companion.FolderPage
import com.wycstudios.runner.android.models.companion.Overview
import com.wycstudios.runner.android.stores.HostStore
import com.wycstudios.runner.android.ui.components.CrewAvatarGrid
import com.wycstudios.runner.android.ui.components.RoleAvatar
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerDivider
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RuntimeMark
import com.wycstudios.runner.android.ui.navigation.CreateSheetDraft
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatSheet(
    hostName: String,
    hostStore: HostStore,
    catalog: Catalog?,
    overview: Overview?,
    draft: CreateSheetDraft.NewChat,
    onUpdateDraft: (CreateSheetDraft.NewChat) -> Unit,
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val availableRuntimes = remember(catalog) {
        catalog?.runtimes?.filter { it.available && it.enabled }.orEmpty()
    }
    val projectOptions = remember(catalog, overview) {
        val fromCat = catalog?.projects.orEmpty()
        if (fromCat.isNotEmpty()) fromCat else overview?.projects?.map {
            CatalogProject(it.id, it.name, null)
        }.orEmpty()
    }

    LaunchedEffect(catalog == null) {
        if (catalog == null) hostStore.refreshCatalog()
    }

    LaunchedEffect(availableRuntimes, projectOptions, draft.initializedFromCatalog) {
        if (!draft.initializedFromCatalog && (availableRuntimes.isNotEmpty() || projectOptions.isNotEmpty())) {
            val initialRole = draft.roleId?.let { id -> catalog?.roles?.firstOrNull { it.id == id } }
            val resolved = if (initialRole != null) {
                CreateChatSelectionResolver.applyRole(
                    runtimes = availableRuntimes,
                    role = initialRole,
                    current = ChatSelectionState(draft.runtime, draft.roleId, draft.model, draft.effort),
                )
            } else {
                val rtName = draft.runtime ?: availableRuntimes.firstOrNull()?.name
                if (rtName != null) {
                    CreateChatSelectionResolver.applyRuntime(availableRuntimes, rtName, draft.roleId)
                } else {
                    ChatSelectionState(draft.runtime, draft.roleId, draft.model, draft.effort)
                }
            }
            val proj = draft.projectId?.let { id -> projectOptions.firstOrNull { it.id == id } }
                ?: projectOptions.firstOrNull()
            val folder = draft.folder.ifBlank {
                proj?.path ?: catalog?.recentFolders?.firstOrNull().orEmpty()
            }
            onUpdateDraft(
                draft.copy(
                    runtime = resolved.runtime,
                    roleId = resolved.roleId,
                    model = resolved.model,
                    effort = resolved.effort,
                    projectId = proj?.id,
                    folder = folder,
                    initializedFromCatalog = true,
                ),
            )
        }
    }

    val runtimeObj = availableRuntimes.firstOrNull { it.name == draft.runtime }
    val supportedEfforts = remember(runtimeObj, draft.model) {
        val modelSupported = runtimeObj?.models?.firstOrNull { it.value == draft.model }?.supportedEfforts
        if (!modelSupported.isNullOrEmpty()) {
            runtimeObj.efforts.filter { it.value in modelSupported }
        } else {
            runtimeObj?.efforts.orEmpty()
        }
    }

    var runtimeMenu by remember { mutableStateOf(false) }
    var roleMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var effortMenu by remember { mutableStateOf(false) }
    var projectMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.panel,
        contentColor = colors.fg,
    ) {
        if (draft.browsingFolders) {
            HostFolderPickerPanel(
                hostStore = hostStore,
                initialPath = draft.folder.takeIf { it.isNotBlank() },
                recentFolders = catalog?.recentFolders.orEmpty(),
                onBack = { onUpdateDraft(draft.copy(browsingFolders = false)) },
                onSelect = { path ->
                    onUpdateDraft(draft.copy(folder = path, browsingFolders = false))
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetHeaderBar(
                    title = "New chat",
                    subtitle = "on $hostName",
                    actionLabel = if (busy) "Starting…" else "Start",
                    actionEnabled = !busy && (draft.runtime != null || draft.roleId != null),
                    onCancel = onDismiss,
                    onAction = {
                        busy = true
                        error = null
                        scope.launch {
                            val res = hostStore.startChat(
                                role = draft.roleId,
                                runtime = draft.runtime,
                                model = draft.model,
                                effort = draft.effort,
                                project = draft.projectId,
                                cwd = draft.folder.trim().takeIf { it.isNotEmpty() },
                            )
                            busy = false
                            res.fold(
                                onSuccess = { onCreated(it.session) },
                                onFailure = { error = it.message ?: "Failed to start chat." },
                            )
                        }
                    },
                )

                RunnerCard(backgroundColor = colors.bg) {
                    Box {
                        SheetFormRow(
                            label = "Agent",
                            value = runtimeObj?.label ?: draft.runtime ?: "Default",
                            leading = { RuntimeMark(runtime = draft.runtime, size = 18.dp) },
                            onClick = { if (availableRuntimes.isNotEmpty()) runtimeMenu = true },
                        )
                        DropdownMenu(
                            expanded = runtimeMenu,
                            onDismissRequest = { runtimeMenu = false },
                            containerColor = colors.panel,
                        ) {
                            for (rt in availableRuntimes) {
                                DropdownMenuItem(
                                    leadingIcon = { RuntimeMark(runtime = rt.name, size = 18.dp) },
                                    text = { Text(rt.label, color = colors.fg) },
                                    trailingIcon = {
                                        if (rt.name == draft.runtime) {
                                            Icon(RunnerIcons.Check, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                        }
                                    },
                                    onClick = {
                                        val next = CreateChatSelectionResolver.applyRuntime(
                                            runtimes = availableRuntimes,
                                            runtimeName = rt.name,
                                            roleId = draft.roleId,
                                        )
                                        onUpdateDraft(
                                            draft.copy(
                                                runtime = next.runtime,
                                                model = next.model,
                                                effort = next.effort,
                                            ),
                                        )
                                        runtimeMenu = false
                                    },
                                )
                            }
                        }
                    }

                    RunnerDivider()

                    val roles = catalog?.roles.orEmpty()
                    val roleObj = roles.firstOrNull { it.id == draft.roleId }
                    Box {
                        SheetFormRow(
                            label = "Role",
                            value = roleObj?.name ?: "None",
                            leading = roleObj?.let { r -> { RoleAvatar(seed = r.handle.ifBlank { r.name }, size = 18.dp) } },
                            onClick = { roleMenu = true },
                        )
                        DropdownMenu(
                            expanded = roleMenu,
                            onDismissRequest = { roleMenu = false },
                            containerColor = colors.panel,
                        ) {
                            DropdownMenuItem(
                                text = { Text("None", color = colors.fg2) },
                                onClick = {
                                    onUpdateDraft(draft.copy(roleId = null))
                                    roleMenu = false
                                },
                            )
                            for (r in roles) {
                                DropdownMenuItem(
                                    leadingIcon = { RoleAvatar(seed = r.handle.ifBlank { r.name }, size = 18.dp) },
                                    text = { Text(r.name, color = colors.fg) },
                                    onClick = {
                                        val next = CreateChatSelectionResolver.applyRole(
                                            runtimes = availableRuntimes,
                                            role = r,
                                            current = ChatSelectionState(
                                                runtime = draft.runtime,
                                                roleId = draft.roleId,
                                                model = draft.model,
                                                effort = draft.effort,
                                            ),
                                        )
                                        onUpdateDraft(
                                            draft.copy(
                                                roleId = next.roleId,
                                                runtime = next.runtime,
                                                model = next.model,
                                                effort = next.effort,
                                            ),
                                        )
                                        roleMenu = false
                                    },
                                )
                            }
                        }
                    }

                    if (!runtimeObj?.models.isNullOrEmpty()) {
                        RunnerDivider()
                        val modelLabel = runtimeObj!!.models.firstOrNull { it.value == draft.model }?.label
                            ?: draft.model
                            ?: "Default"
                        Box {
                            SheetFormRow(
                                label = "Model",
                                value = modelLabel,
                                onClick = { modelMenu = true },
                            )
                            DropdownMenu(
                                expanded = modelMenu,
                                onDismissRequest = { modelMenu = false },
                                containerColor = colors.panel,
                            ) {
                                for (opt in runtimeObj.models) {
                                    DropdownMenuItem(
                                        text = { Text(opt.label, color = colors.fg) },
                                        onClick = {
                                            val nextEffort = CreateChatSelectionResolver.applyModel(
                                                runtime = runtimeObj,
                                                modelValue = opt.value,
                                                currentEffort = draft.effort,
                                            )
                                            onUpdateDraft(draft.copy(model = opt.value, effort = nextEffort))
                                            modelMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (supportedEfforts.isNotEmpty()) {
                        RunnerDivider()
                        val effortLabel = supportedEfforts.firstOrNull { it.value == draft.effort }?.label
                            ?: draft.effort
                            ?: "Default"
                        Box {
                            SheetFormRow(
                                label = "Effort",
                                value = effortLabel,
                                onClick = { effortMenu = true },
                            )
                            DropdownMenu(
                                expanded = effortMenu,
                                onDismissRequest = { effortMenu = false },
                                containerColor = colors.panel,
                            ) {
                                for (opt in supportedEfforts) {
                                    DropdownMenuItem(
                                        text = { Text(opt.label, color = colors.fg) },
                                        onClick = {
                                            onUpdateDraft(draft.copy(effort = opt.value))
                                            effortMenu = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                RunnerCard(backgroundColor = colors.bg) {
                    val projectObj = projectOptions.firstOrNull { it.id == draft.projectId }
                    Box {
                        SheetFormRow(
                            label = "Project",
                            value = projectObj?.name ?: "None",
                            onClick = { projectMenu = true },
                        )
                        DropdownMenu(
                            expanded = projectMenu,
                            onDismissRequest = { projectMenu = false },
                            containerColor = colors.panel,
                        ) {
                            DropdownMenuItem(
                                text = { Text("None", color = colors.fg2) },
                                onClick = {
                                    onUpdateDraft(draft.copy(projectId = null))
                                    projectMenu = false
                                },
                            )
                            for (p in projectOptions) {
                                DropdownMenuItem(
                                    text = { Text(p.name, color = colors.fg) },
                                    onClick = {
                                        onUpdateDraft(
                                            draft.copy(
                                                projectId = p.id,
                                                folder = if (!p.path.isNullOrBlank()) p.path else draft.folder,
                                            ),
                                        )
                                        projectMenu = false
                                    },
                                )
                            }
                        }
                    }
                    RunnerDivider()
                    SheetFormRow(
                        label = "Folder",
                        value = draft.folder.ifBlank { "Choose folder…" },
                        onClick = { onUpdateDraft(draft.copy(browsingFolders = true)) },
                    )
                }

                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = colors.danger)
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMissionSheet(
    hostName: String,
    hostStore: HostStore,
    catalog: Catalog?,
    overview: Overview?,
    draft: CreateSheetDraft.NewMission,
    onUpdateDraft: (CreateSheetDraft.NewMission) -> Unit,
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val crews = catalog?.crews.orEmpty()
    val projectOptions = remember(catalog, overview) {
        val fromCat = catalog?.projects.orEmpty()
        if (fromCat.isNotEmpty()) fromCat else overview?.projects?.map {
            CatalogProject(it.id, it.name, null)
        }.orEmpty()
    }

    LaunchedEffect(catalog == null) {
        if (catalog == null) hostStore.refreshCatalog()
    }

    LaunchedEffect(crews, projectOptions, draft.initializedFromCatalog) {
        if (!draft.initializedFromCatalog && (crews.isNotEmpty() || projectOptions.isNotEmpty())) {
            val crewId = draft.crewId ?: crews.firstOrNull()?.id
            val proj = draft.projectId?.let { id -> projectOptions.firstOrNull { it.id == id } }
                ?: projectOptions.firstOrNull()
            val folder = draft.folder.ifBlank {
                proj?.path ?: catalog?.recentFolders?.firstOrNull().orEmpty()
            }
            onUpdateDraft(
                draft.copy(
                    crewId = crewId,
                    projectId = proj?.id,
                    folder = folder,
                    initializedFromCatalog = true,
                ),
            )
        }
    }

    var crewMenu by remember { mutableStateOf(false) }
    var projectMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.panel,
        contentColor = colors.fg,
    ) {
        if (draft.browsingFolders) {
            HostFolderPickerPanel(
                hostStore = hostStore,
                initialPath = draft.folder.takeIf { it.isNotBlank() },
                recentFolders = catalog?.recentFolders.orEmpty(),
                onBack = { onUpdateDraft(draft.copy(browsingFolders = false)) },
                onSelect = { path ->
                    onUpdateDraft(draft.copy(folder = path, browsingFolders = false))
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetHeaderBar(
                    title = "New mission",
                    subtitle = "on $hostName",
                    actionLabel = if (busy) "Starting…" else "Start",
                    actionEnabled = !busy && draft.crewId != null && draft.title.isNotBlank(),
                    onCancel = onDismiss,
                    onAction = {
                        val crew = draft.crewId ?: return@SheetHeaderBar
                        busy = true
                        error = null
                        scope.launch {
                            val res = hostStore.startMission(
                                crew = crew,
                                title = draft.title.trim(),
                                goal = draft.goal.trim().takeIf { it.isNotEmpty() },
                                project = draft.projectId,
                                cwd = draft.folder.trim().takeIf { it.isNotEmpty() },
                            )
                            busy = false
                            res.fold(
                                onSuccess = { onCreated(it.mission) },
                                onFailure = { error = it.message ?: "Failed to start mission." },
                            )
                        }
                    },
                )

                val crewObj = crews.firstOrNull { it.id == draft.crewId }
                RunnerCard(backgroundColor = colors.bg) {
                    Box {
                        SheetFormRow(
                            label = "Crew",
                            value = crewObj?.name ?: "Select crew",
                            leading = crewObj?.let { c ->
                                { CrewAvatarGrid(seeds = c.slots.map { it.handle.ifBlank { it.role } }, size = 22.dp) }
                            },
                            onClick = { if (crews.isNotEmpty()) crewMenu = true },
                        )
                        DropdownMenu(
                            expanded = crewMenu,
                            onDismissRequest = { crewMenu = false },
                            containerColor = colors.panel,
                        ) {
                            for (c in crews) {
                                DropdownMenuItem(
                                    leadingIcon = {
                                        CrewAvatarGrid(seeds = c.slots.map { it.handle.ifBlank { it.role } }, size = 22.dp)
                                    },
                                    text = { Text(c.name, color = colors.fg) },
                                    onClick = {
                                        onUpdateDraft(draft.copy(crewId = c.id))
                                        crewMenu = false
                                    },
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { onUpdateDraft(draft.copy(title = it)) },
                    label = { Text("Mission title") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.lineStrong,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = draft.goal,
                    onValueChange = { onUpdateDraft(draft.copy(goal = it)) },
                    label = { Text("Goal (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.lineStrong,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                RunnerCard(backgroundColor = colors.bg) {
                    val projectObj = projectOptions.firstOrNull { it.id == draft.projectId }
                    Box {
                        SheetFormRow(
                            label = "Project",
                            value = projectObj?.name ?: "None",
                            onClick = { projectMenu = true },
                        )
                        DropdownMenu(
                            expanded = projectMenu,
                            onDismissRequest = { projectMenu = false },
                            containerColor = colors.panel,
                        ) {
                            DropdownMenuItem(
                                text = { Text("None", color = colors.fg2) },
                                onClick = {
                                    onUpdateDraft(draft.copy(projectId = null))
                                    projectMenu = false
                                },
                            )
                            for (p in projectOptions) {
                                DropdownMenuItem(
                                    text = { Text(p.name, color = colors.fg) },
                                    onClick = {
                                        onUpdateDraft(
                                            draft.copy(
                                                projectId = p.id,
                                                folder = if (!p.path.isNullOrBlank()) p.path else draft.folder,
                                            ),
                                        )
                                        projectMenu = false
                                    },
                                )
                            }
                        }
                    }
                    RunnerDivider()
                    SheetFormRow(
                        label = "Folder",
                        value = draft.folder.ifBlank { "Choose folder…" },
                        onClick = { onUpdateDraft(draft.copy(browsingFolders = true)) },
                    )
                }

                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = colors.danger)
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewTerminalSheet(
    hostName: String,
    hostStore: HostStore,
    catalog: Catalog?,
    overview: Overview?,
    draft: CreateSheetDraft.NewTerminal,
    onUpdateDraft: (CreateSheetDraft.NewTerminal) -> Unit,
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    val projectOptions = remember(catalog, overview) {
        val fromCat = catalog?.projects.orEmpty()
        if (fromCat.isNotEmpty()) fromCat else overview?.projects?.map {
            CatalogProject(it.id, it.name, null)
        }.orEmpty()
    }

    LaunchedEffect(projectOptions, draft.initializedFromCatalog) {
        if (!draft.initializedFromCatalog && projectOptions.isNotEmpty()) {
            val proj = draft.projectId?.let { id -> projectOptions.firstOrNull { it.id == id } }
                ?: projectOptions.firstOrNull()
            val folder = draft.folder.ifBlank {
                proj?.path ?: catalog?.recentFolders?.firstOrNull().orEmpty()
            }
            onUpdateDraft(
                draft.copy(
                    projectId = proj?.id,
                    folder = folder,
                    initializedFromCatalog = true,
                ),
            )
        }
    }

    var projectMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.panel,
        contentColor = colors.fg,
    ) {
        if (draft.browsingFolders) {
            HostFolderPickerPanel(
                hostStore = hostStore,
                initialPath = draft.folder.takeIf { it.isNotBlank() },
                recentFolders = catalog?.recentFolders.orEmpty(),
                onBack = { onUpdateDraft(draft.copy(browsingFolders = false)) },
                onSelect = { path ->
                    onUpdateDraft(draft.copy(folder = path, browsingFolders = false))
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetHeaderBar(
                    title = "New terminal",
                    subtitle = "on $hostName",
                    actionLabel = if (busy) "Starting…" else "Start",
                    actionEnabled = !busy,
                    onCancel = onDismiss,
                    onAction = {
                        busy = true
                        error = null
                        scope.launch {
                            val res = hostStore.startShell(
                                project = draft.projectId,
                                cwd = draft.folder.trim().takeIf { it.isNotEmpty() },
                            )
                            busy = false
                            res.fold(
                                onSuccess = { onCreated(it.session) },
                                onFailure = { error = it.message ?: "Failed to start terminal." },
                            )
                        }
                    },
                )

                RunnerCard(backgroundColor = colors.bg) {
                    val projectObj = projectOptions.firstOrNull { it.id == draft.projectId }
                    Box {
                        SheetFormRow(
                            label = "Project",
                            value = projectObj?.name ?: "None",
                            onClick = { projectMenu = true },
                        )
                        DropdownMenu(
                            expanded = projectMenu,
                            onDismissRequest = { projectMenu = false },
                            containerColor = colors.panel,
                        ) {
                            DropdownMenuItem(
                                text = { Text("None", color = colors.fg2) },
                                onClick = {
                                    onUpdateDraft(draft.copy(projectId = null))
                                    projectMenu = false
                                },
                            )
                            for (p in projectOptions) {
                                DropdownMenuItem(
                                    text = { Text(p.name, color = colors.fg) },
                                    onClick = {
                                        onUpdateDraft(
                                            draft.copy(
                                                projectId = p.id,
                                                folder = if (!p.path.isNullOrBlank()) p.path else draft.folder,
                                            ),
                                        )
                                        projectMenu = false
                                    },
                                )
                            }
                        }
                    }
                    RunnerDivider()
                    SheetFormRow(
                        label = "Folder",
                        value = draft.folder.ifBlank { "Host default" },
                        onClick = { onUpdateDraft(draft.copy(browsingFolders = true)) },
                    )
                }

                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = colors.danger)
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewProjectSheet(
    hostName: String,
    hostStore: HostStore,
    catalog: Catalog?,
    draft: CreateSheetDraft.NewProject,
    onUpdateDraft: (CreateSheetDraft.NewProject) -> Unit,
    onDismiss: () -> Unit,
    onCreated: (String) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.panel,
        contentColor = colors.fg,
    ) {
        if (draft.browsingFolders) {
            HostFolderPickerPanel(
                hostStore = hostStore,
                initialPath = draft.folder.takeIf { it.isNotBlank() },
                recentFolders = catalog?.recentFolders.orEmpty(),
                onBack = { onUpdateDraft(draft.copy(browsingFolders = false)) },
                onSelect = { path ->
                    val inferredName = if (draft.name.isBlank()) {
                        path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                    } else {
                        draft.name
                    }
                    onUpdateDraft(draft.copy(name = inferredName, folder = path, browsingFolders = false))
                },
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetHeaderBar(
                    title = "New project",
                    subtitle = "on $hostName",
                    actionLabel = if (busy) "Creating…" else "Create",
                    actionEnabled = !busy && draft.name.trim().isNotEmpty(),
                    onCancel = onDismiss,
                    onAction = {
                        busy = true
                        error = null
                        scope.launch {
                            val res = hostStore.createProject(
                                name = draft.name.trim(),
                                path = draft.folder.trim().takeIf { it.isNotEmpty() },
                            )
                            busy = false
                            res.fold(
                                onSuccess = { onCreated(it.project) },
                                onFailure = { error = it.message ?: "Failed to create project." },
                            )
                        }
                    },
                )

                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { onUpdateDraft(draft.copy(name = it)) },
                    label = { Text("Project name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.lineStrong,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                RunnerCard(backgroundColor = colors.bg) {
                    SheetFormRow(
                        label = "Folder",
                        value = draft.folder.ifBlank { "Choose host folder…" },
                        onClick = { onUpdateDraft(draft.copy(browsingFolders = true)) },
                    )
                }

                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = colors.danger)
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun HostFolderPickerPanel(
    hostStore: HostStore,
    initialPath: String?,
    recentFolders: List<String>,
    onBack: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf<FolderPage?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    fun load(path: String?) {
        loading = true
        error = null
        scope.launch {
            val res = hostStore.listFolders(path)
            loading = false
            res.fold(
                onSuccess = { page = it },
                onFailure = { error = it.message ?: "Unable to list host folders." },
            )
        }
    }

    LaunchedEffect(initialPath) {
        load(initialPath)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SheetHeaderBar(
            title = "Choose folder",
            subtitle = page?.path ?: "Loading…",
            actionLabel = "Use",
            actionEnabled = page != null,
            onCancel = onBack,
            onAction = { page?.path?.let(onSelect) },
        )

        if (error != null) {
            Text(error!!, style = MaterialTheme.typography.bodySmall, color = colors.danger)
        }

        if (recentFolders.isNotEmpty()) {
            Text("RECENT", style = MaterialTheme.typography.labelSmall, color = colors.fg3)
            for (recent in recentFolders.take(3)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.bg)
                        .border(1.dp, colors.line, RoundedCornerShape(10.dp))
                        .clickable { onSelect(recent) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(RunnerIcons.Folder, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                    Text(
                        text = recent,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        val curPage = page
        if (curPage != null) {
            val uniqueFolders = remember(curPage.folders) { curPage.folders.distinct() }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.bg)
                    .border(1.dp, colors.line, RoundedCornerShape(14.dp)),
            ) {
                val parentPath = curPage.parent
                if (parentPath != null) {
                    item(key = "nav:parent") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { load(parentPath) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(RunnerIcons.ArrowLeft, null, tint = colors.fg2, modifier = Modifier.size(16.dp))
                            Text("..", style = MaterialTheme.typography.bodyMedium, color = colors.fg2)
                        }
                    }
                }
                items(uniqueFolders, key = { folder -> "folder:$folder" }) { folder ->
                    val childPath = if (curPage.path.endsWith('/') || curPage.path.endsWith('\\')) {
                        curPage.path + folder
                    } else {
                        "${curPage.path}/$folder"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { load(childPath) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(RunnerIcons.Folder, null, tint = colors.fg2, modifier = Modifier.size(16.dp))
                        Text(
                            text = folder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(RunnerIcons.ChevronRight, null, tint = colors.fg3, modifier = Modifier.size(15.dp))
                    }
                }
            }
        } else if (loading) {
            Text("Listing folders…", style = MaterialTheme.typography.bodySmall, color = colors.fg2)
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SheetHeaderBar(
    title: String,
    subtitle: String,
    actionLabel: String,
    actionEnabled: Boolean,
    onCancel: () -> Unit,
    onAction: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Cancel",
            style = MaterialTheme.typography.titleSmall,
            color = colors.fg2,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clickable(onClick = onCancel)
                .padding(vertical = 6.dp, horizontal = 4.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.fg3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = actionLabel,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (actionEnabled) colors.accent else colors.fg3,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clickable(enabled = actionEnabled, onClick = onAction)
                .padding(vertical = 6.dp, horizontal = 4.dp),
        )
    }
}

@Composable
private fun SheetFormRow(
    label: String,
    value: String,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.fg2,
        )
        Row(
            modifier = Modifier.weight(1f, fill = false),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (leading != null) leading()
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = RunnerIcons.ChevronRight,
                contentDescription = null,
                tint = colors.fg3,
                modifier = Modifier.size(15.dp),
            )
        }
    }
}
