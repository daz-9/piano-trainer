package dev.daz.pianotrainer.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import kotlin.math.roundToInt
import dev.daz.pianotrainer.score.Score
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.midi.MidiConnectionManager
import dev.daz.pianotrainer.score.FolderState
import dev.daz.pianotrainer.score.FolderTree
import dev.daz.pianotrainer.score.ScoreFolder
import androidx.compose.ui.platform.LocalContext
import dev.daz.pianotrainer.score.ScorePrefsRepository
import dev.daz.pianotrainer.score.StoredScoreEntry

private sealed interface MoveTarget {
    data class ScoreItem(val entry: StoredScoreEntry) : MoveTarget
    data class FolderItem(val folder: ScoreFolder) : MoveTarget
}

/**
 * Material 3 Expressive (M3E) landscape score library menu with nested folders.
 * Supports creating folders, nesting folders inside folders, and moving scores into/out of folders.
 */
private enum class ScoreSortOption(val shortLabel: String, val menuLabel: String) {
    RECENT("Recent", "Recently Practiced"),
    TITLE("Title", "Title (A–Z)"),
    BPM("BPM", "BPM (Slow → Fast)"),
    KEY("Key", "Key Signature"),
}

@Composable
fun ScoreLibraryScreen(
    midiManager: MidiConnectionManager,
    scores: List<StoredScoreEntry>,
    folderState: FolderState,
    currentFolderId: String?,
    importStatus: String?,
    onNavigateFolder: (String?) -> Unit,
    onCreateFolder: (name: String, parentId: String?) -> Unit,
    onRenameFolder: (folderId: String, newName: String) -> Unit,
    onDeleteFolder: (folderId: String) -> Unit,
    onMoveScore: (scoreId: String, targetFolderId: String?) -> Unit,
    onMoveFolder: (folderId: String, targetParentId: String?) -> Unit,
    onImportUri: (android.net.Uri) -> Unit,
    onOpenScore: (StoredScoreEntry) -> Unit,
    onDeleteScore: (StoredScoreEntry) -> Unit,
    onOpenMidiSheet: () -> Unit,
    onOpenThemeSheet: () -> Unit = {},
    onStartDrill: (Score) -> Unit = {},
) {
    val connectedDevice by midiManager.connectedDevice.collectAsState()
    val context = LocalContext.current
    val libraryPrefs = remember(context) { ScorePrefsRepository(context) }
    var filterImportedOnly by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOption by remember {
        mutableStateOf(
            runCatching { ScoreSortOption.valueOf(libraryPrefs.loadLibrarySort()) }
                .getOrDefault(ScoreSortOption.RECENT),
        )
    }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    var showCreateFolder by remember { mutableStateOf(false) }
    var showDrillsDialog by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<ScoreFolder?>(null) }
    var deletingFolder by remember { mutableStateOf<ScoreFolder?>(null) }
    var movingTarget by remember { mutableStateOf<MoveTarget?>(null) }
    val folderBounds = remember { mutableMapOf<String, Rect>() }
    var draggingScore by remember { mutableStateOf<StoredScoreEntry?>(null) }
    var dragPointerRoot by remember { mutableStateOf(Offset.Zero) }
    var hoveredFolderId by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportUri(uri)
    }

    val existingScoreIds = remember(scores) { scores.map { it.id }.toSet() }
    val breadcrumbs = remember(folderState, currentFolderId) {
        FolderTree.breadcrumbs(folderState, currentFolderId)
    }
    val currentFolder = breadcrumbs.lastOrNull()
    val normalizedQuery = searchQuery.trim().lowercase()
    val childFolders = remember(folderState, currentFolderId, normalizedQuery) {
        val base = FolderTree.childFolders(folderState, currentFolderId)
        if (normalizedQuery.isEmpty()) base else base.filter { normalizedQuery in it.name.lowercase() }
    }

    val scoresHere = remember(scores, folderState, currentFolderId, filterImportedOnly, normalizedQuery, sortOption) {
        val filtered = scores.filter { entry ->
            val inCurrentFolder = normalizedQuery.isNotEmpty() || FolderTree.folderOfScore(folderState, entry.id) == currentFolderId
            val passesFilter = !filterImportedOnly || !entry.isSample
            val passesQuery = normalizedQuery.isEmpty() || normalizedQuery in entry.title.lowercase()
            inCurrentFolder && passesFilter && passesQuery
        }
        when (sortOption) {
            ScoreSortOption.RECENT -> filtered.sortedWith(
                compareByDescending<StoredScoreEntry> { it.lastPracticedMs }
                    .thenBy { it.isSample }
                    .thenBy { it.title.lowercase() },
            )
            ScoreSortOption.TITLE -> filtered.sortedBy { it.title.lowercase() }
            ScoreSortOption.BPM -> filtered.sortedWith(compareBy<StoredScoreEntry> { it.bpm }.thenBy { it.title.lowercase() })
            ScoreSortOption.KEY -> filtered.sortedWith(compareBy<StoredScoreEntry> { it.keySig }.thenBy { it.title.lowercase() })
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Expressive header bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentFolder?.name ?: "Score Library",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Import .mid, MusicXML (.musicxml / .mxl), or MuseScore (.mscz / .mscx) into ${currentFolder?.name ?: "Library"}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MidiStatusPill(
                        connectedName = connectedDevice?.let { "${it.name} · ${it.transport.name}" },
                        onClick = onOpenMidiSheet,
                    )

                    SettingsGearButton(onClick = onOpenThemeSheet)

                    OutlinedButton(
                        onClick = { showDrillsDialog = true },
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text("Drills")
                    }

                    OutlinedButton(
                        onClick = { showCreateFolder = true },
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Text("New Folder")
                    }

                    Button(
                        onClick = {
                            importLauncher.launch(
                                arrayOf(
                                    "audio/midi",
                                    "audio/x-midi",
                                    "application/vnd.recordare.musicxml+xml",
                                    "application/vnd.recordare.musicxml",
                                    "text/xml",
                                    "*/*",
                                ),
                            )
                        },
                        shape = RoundedCornerShape(22.dp),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Text(
                            text = "Import Score",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            // Breadcrumbs + filter chips + import status
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (breadcrumbs.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { onNavigateFolder(currentFolder?.parentId) },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text("↑ Up")
                    }
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f, fill = false),
                    ) {
                        item(key = "__crumb_root__") {
                            BreadcrumbChip(
                                label = "Library",
                                isCurrent = false,
                                onClick = { onNavigateFolder(null) },
                            )
                        }
                        itemsIndexed(breadcrumbs, key = { _, f -> f.id }) { idx, folder ->
                            Text("›", color = Color(0xFF6B7484))
                            BreadcrumbChip(
                                label = folder.name,
                                isCurrent = idx == breadcrumbs.lastIndex,
                                onClick = { onNavigateFolder(folder.id) },
                            )
                        }
                    }
                } else {
                    FilterChip(
                        selected = !filterImportedOnly,
                        onClick = { filterImportedOnly = false },
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("All (${scoresHere.size})") },
                    )
                    FilterChip(
                        selected = filterImportedOnly,
                        onClick = { filterImportedOnly = true },
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("Imported (${scoresHere.count { !it.isSample }})") },
                    )
                }

                if (importStatus != null) {
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = importStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9BE7B7),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }

                Box {
                    FilterChip(
                        selected = sortOption != ScoreSortOption.RECENT,
                        onClick = { sortMenuExpanded = true },
                        shape = RoundedCornerShape(16.dp),
                        label = { Text("Sort: ${sortOption.shortLabel} ▾") },
                    )
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false },
                    ) {
                        ScoreSortOption.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = if (option == sortOption) "✓ ${option.menuLabel}" else option.menuLabel,
                                        fontWeight = if (option == sortOption) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    sortOption = option
                                    libraryPrefs.saveLibrarySort(option.name)
                                    sortMenuExpanded = false
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search scores…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.size(width = 240.dp, height = 52.dp),
                )
            }

            // Responsive landscape grid of folders + scores
            if (childFolders.isEmpty() && scoresHere.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (currentFolder != null) {
                            "This folder is empty — import a score, create a subfolder, or move items here."
                        } else {
                            "No scores here yet — tap \"Import Score\" or \"New Folder\"."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 310.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(childFolders, key = { "folder:${it.id}" }) { folder ->
                        FolderCard(
                            folder = folder,
                            subfolderCount = FolderTree.directSubfolderCount(folderState, folder.id),
                            scoreCount = FolderTree.directScoreCount(folderState, folder.id, existingScoreIds),
                            isDropTarget = hoveredFolderId == folder.id,
                            onBoundsChanged = { rect -> folderBounds[folder.id] = rect },
                            onOpen = { onNavigateFolder(folder.id) },
                            onRename = { renamingFolder = folder },
                            onMove = { movingTarget = MoveTarget.FolderItem(folder) },
                            onDelete = { deletingFolder = folder },
                        )
                    }
                    items(scoresHere, key = { "score:${it.id}" }) { entry ->
                        var cardRootOrigin by remember { mutableStateOf(Offset.Zero) }
                        ScoreCard(
                            entry = entry,
                            canMoveToParent = currentFolderId != null,
                            isDragging = draggingScore?.id == entry.id,
                            onOpen = { onOpenScore(entry) },
                            onMoveToFolder = { movingTarget = MoveTarget.ScoreItem(entry) },
                            onMoveToParent = { onMoveScore(entry.id, currentFolder?.parentId) },
                            onDelete = { onDeleteScore(entry) },
                            dragModifier = Modifier
                                .onGloballyPositioned { coords -> cardRootOrigin = coords.positionInRoot() }
                                .pointerInput(entry.id, childFolders) {
                                    if (childFolders.isEmpty()) return@pointerInput
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { startOffset ->
                                            draggingScore = entry
                                            dragPointerRoot = cardRootOrigin + startOffset
                                            hoveredFolderId = folderBounds.entries.firstOrNull { (_, r) -> r.contains(dragPointerRoot) }?.key
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            dragPointerRoot = cardRootOrigin + change.position
                                            hoveredFolderId = folderBounds.entries.firstOrNull { (_, r) -> r.contains(dragPointerRoot) }?.key
                                        },
                                        onDragEnd = {
                                            val target = hoveredFolderId
                                            if (target != null) {
                                                onMoveScore(entry.id, target)
                                            }
                                            draggingScore = null
                                            hoveredFolderId = null
                                        },
                                        onDragCancel = {
                                            draggingScore = null
                                            hoveredFolderId = null
                                        },
                                    )
                                },
                        )
                    }
                }
            }
        }
    }

    if (showDrillsDialog) {
        DrillsDialog(
            onStartDrill = { drillScore ->
                showDrillsDialog = false
                onStartDrill(drillScore)
            },
            onDismiss = { showDrillsDialog = false },
        )
    }

    draggingScore?.let { dragged ->
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (dragPointerRoot.x - 110f).roundToInt(),
                        (dragPointerRoot.y - 34f).roundToInt(),
                    )
                }
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = dragged.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (showCreateFolder) {
        CreateFolderDialog(
            parentName = currentFolder?.name,
            onCreate = { name ->
                onCreateFolder(name, currentFolderId)
                showCreateFolder = false
            },
            onDismiss = { showCreateFolder = false },
        )
    }

    renamingFolder?.let { folder ->
        RenameFolderDialog(
            currentName = folder.name,
            onRename = { newName ->
                onRenameFolder(folder.id, newName)
                renamingFolder = null
            },
            onDismiss = { renamingFolder = null },
        )
    }

    deletingFolder?.let { folder ->
        val hasChildren = FolderTree.directSubfolderCount(folderState, folder.id) > 0 ||
            FolderTree.directScoreCount(folderState, folder.id, existingScoreIds) > 0
        DeleteFolderDialog(
            folderName = folder.name,
            hasChildren = hasChildren,
            onConfirm = {
                onDeleteFolder(folder.id)
                deletingFolder = null
            },
            onDismiss = { deletingFolder = null },
        )
    }

    movingTarget?.let { target ->
        when (target) {
            is MoveTarget.ScoreItem -> MoveToFolderDialog(
                itemLabel = target.entry.title,
                folderState = folderState,
                currentFolderId = FolderTree.folderOfScore(folderState, target.entry.id),
                onSelectDestination = { destId ->
                    onMoveScore(target.entry.id, destId)
                    movingTarget = null
                },
                onDismiss = { movingTarget = null },
            )
            is MoveTarget.FolderItem -> MoveToFolderDialog(
                itemLabel = target.folder.name,
                folderState = folderState,
                currentFolderId = target.folder.parentId,
                excludeSubtreeOf = target.folder.id,
                onSelectDestination = { destId ->
                    onMoveFolder(target.folder.id, destId)
                    movingTarget = null
                },
                onDismiss = { movingTarget = null },
            )
        }
    }
}

@Composable
private fun BreadcrumbChip(
    label: String,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .clickable(enabled = !isCurrent, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (isCurrent) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FolderCard(
    folder: ScoreFolder,
    subfolderCount: Int,
    scoreCount: Int,
    isDropTarget: Boolean = false,
    onBoundsChanged: (Rect) -> Unit = {},
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val countParts = buildList {
        if (scoreCount > 0) add(if (scoreCount == 1) "1 score" else "$scoreCount scores")
        if (subfolderCount > 0) add(if (subfolderCount == 1) "1 folder" else "$subfolderCount folders")
    }
    val subtitle = if (countParts.isEmpty()) "Empty" else countParts.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords -> onBoundsChanged(coords.boundsInRoot()) }
            .clip(RoundedCornerShape(28.dp))
            .background(
                if (isDropTarget) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .border(
                width = if (isDropTarget) 2.5.dp else 1.dp,
                color = if (isDropTarget) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(28.dp),
            )
            .clickable(onClick = onOpen)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                FolderGlyph(modifier = Modifier.size(30.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = folder.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Box {
                OverflowButton(onClick = { menuExpanded = true })
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            menuExpanded = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Move to folder…") },
                        onClick = {
                            menuExpanded = false
                            onMove()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete folder", color = Color(0xFFE08C8C)) },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Open folder →",
            style = MaterialTheme.typography.labelLarge,
            color = Color(0xFFE3BA68),
        )
    }
}

@Composable
private fun ScoreCard(
    entry: StoredScoreEntry,
    canMoveToParent: Boolean,
    isDragging: Boolean = false,
    onOpen: () -> Unit,
    onMoveToFolder: () -> Unit,
    onMoveToParent: () -> Unit,
    onDelete: () -> Unit,
    dragModifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = dragModifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (isDragging) 0.45f else 1f }
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(28.dp))
            .clickable(onClick = onOpen)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            Box {
                OverflowButton(onClick = { menuExpanded = true })
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Move to folder…") },
                        onClick = {
                            menuExpanded = false
                            onMoveToFolder()
                        },
                    )
                    if (canMoveToParent) {
                        DropdownMenuItem(
                            text = { Text("Move out to parent") },
                            onClick = {
                                menuExpanded = false
                                onMoveToParent()
                            },
                        )
                    }
                    if (!entry.isSample) {
                        DropdownMenuItem(
                            text = { Text("Remove", color = Color(0xFFE08C8C)) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }

        // Compact metadata badges
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MetaChip(entry.timeSig)
            MetaChip(entry.keySig)
            MetaChip("${entry.bpm} BPM")
            MetaChip("${entry.noteCount} notes")
        }

        Spacer(modifier = Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onOpen,
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            ) {
                Text("Practice")
            }

            if (entry.isSample) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "Sample",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverflowButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "⋮",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun FolderGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Top tab
        drawRoundRect(
            color = Color(0xFFD9AE55),
            topLeft = Offset(0f, h * 0.16f),
            size = Size(w * 0.44f, h * 0.28f),
            cornerRadius = CornerRadius(w * 0.08f, w * 0.08f),
        )
        // Folder body
        drawRoundRect(
            color = Color(0xFFE8C06A),
            topLeft = Offset(0f, h * 0.28f),
            size = Size(w, h * 0.58f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
        )
    }
}

@Composable
private fun MetaChip(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun MidiStatusPill(
    connectedName: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (connectedName != null) Color(0xFF1B2E25)
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .border(
                width = 1.dp,
                color = if (connectedName != null) Color(0xFF3E7A58)
                else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(50),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (connectedName != null) Color(0xFF5BD187) else MaterialTheme.colorScheme.onSurfaceVariant),
        )
        Text(
            text = connectedName ?: "Connect MIDI",
            style = MaterialTheme.typography.labelLarge,
            color = if (connectedName != null) Color(0xFF9BE7B7) else MaterialTheme.colorScheme.onSurface,
        )
    }
}
