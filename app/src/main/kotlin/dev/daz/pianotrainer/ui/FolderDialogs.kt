package dev.daz.pianotrainer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.daz.pianotrainer.score.FolderState
import dev.daz.pianotrainer.score.FolderTree

@Composable
fun CreateFolderDialog(
    parentName: String?,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    val trimmed = name.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1F28),
        titleContentColor = Color(0xFFF3F5F8),
        textContentColor = Color(0xFFD6DAE2),
        title = { Text("New Folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (parentName != null) {
                        "Creates a subfolder inside \"$parentName\"."
                    } else {
                        "Creates a folder in Library."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF9AA3B2),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(trimmed) },
                enabled = trimmed.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF5BA4FC),
                    contentColor = Color(0xFF07111C),
                ),
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun RenameFolderDialog(
    currentName: String,
    onRename: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(currentName) { mutableStateOf(currentName) }
    val trimmed = name.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1F28),
        titleContentColor = Color(0xFFF3F5F8),
        textContentColor = Color(0xFFD6DAE2),
        title = { Text("Rename Folder") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Folder name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onRename(trimmed) },
                enabled = trimmed.isNotEmpty() && trimmed != currentName,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF5BA4FC),
                    contentColor = Color(0xFF07111C),
                ),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun DeleteFolderDialog(
    folderName: String,
    hasChildren: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1F28),
        titleContentColor = Color(0xFFF3F5F8),
        textContentColor = Color(0xFFD6DAE2),
        title = { Text("Delete \"$folderName\"?") },
        text = {
            Text(
                text = if (hasChildren) {
                    "Any scores and subfolders inside will be moved up to the parent folder. Nothing will be deleted."
                } else {
                    "This empty folder will be removed."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFB4BDCB),
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFD45B5B),
                    contentColor = Color.White,
                ),
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

/**
 * Reusable destination picker for moving either a score or a folder.
 * Excludes the moved folder's own subtree so cycles cannot be created.
 */
@Composable
fun MoveToFolderDialog(
    itemLabel: String,
    folderState: FolderState,
    currentFolderId: String?,
    excludeSubtreeOf: String? = null,
    onSelectDestination: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val destinations = remember(folderState, excludeSubtreeOf) {
        FolderTree.flattenedTree(folderState, excludeSubtreeOf = excludeSubtreeOf)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1A1F28),
        titleContentColor = Color(0xFFF3F5F8),
        textContentColor = Color(0xFFD6DAE2),
        title = {
            Text(
                text = "Move \"$itemLabel\"",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item(key = "__root__") {
                    val isCurrent = currentFolderId == null
                    DestinationRow(
                        label = "Library (Root)",
                        depth = 0,
                        isCurrent = isCurrent,
                        onClick = { if (!isCurrent) onSelectDestination(null) },
                    )
                }
                items(destinations, key = { it.folder.id }) { item ->
                    val isCurrent = currentFolderId == item.folder.id
                    DestinationRow(
                        label = item.folder.name,
                        depth = item.depth + 1,
                        isCurrent = isCurrent,
                        onClick = { if (!isCurrent) onSelectDestination(item.folder.id) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun DestinationRow(
    label: String,
    depth: Int,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrent) Color(0xFF222A38) else Color(0xFF202530))
            .clickable(enabled = !isCurrent, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (depth > 0) {
                Spacer(modifier = Modifier.width((depth * 14).dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (depth == 0) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) Color(0xFF8E98A8) else Color(0xFFF0F2F5),
            )
        }
        if (isCurrent) {
            Text(
                text = "Current",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF7CB7FF),
            )
        }
    }
}
