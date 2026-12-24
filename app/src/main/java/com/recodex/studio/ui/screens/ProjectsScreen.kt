package com.recodex.studio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recodex.studio.data.ProjectEntity
import com.recodex.studio.data.SafeNames
import com.recodex.studio.ui.EmptyState
import com.recodex.studio.ui.InfoRow
import com.recodex.studio.ui.Pill
import com.recodex.studio.ui.ScreenHeader
import com.recodex.studio.ui.SectionCard
import com.recodex.studio.ui.StatusPill
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.formatTimestamp
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.CyanSoft
import com.recodex.studio.ui.theme.TextPrimary
import com.recodex.studio.ui.theme.TextSecondary

@Composable
fun ProjectsScreen(vm: WorkspaceViewModel, onOpenProject: (ProjectEntity) -> Unit) {
    val projects by vm.projects.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    var renameTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ProjectEntity?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Projects", "${projects.size} saved · ${SafeNames.humanBytes(storage.totalBytes)} used on device")

        if (projects.isEmpty()) {
            EmptyState(
                "No projects yet",
                "Import an APK in APK Analyzer or a .proto file in Proto Studio. Projects, analysis reports and generated files are stored only on this device.",
            )
        }

        projects.forEach { project ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary, modifier = Modifier.weight(1f))
                    Pill(project.kind, Cyan, CyanSoft)
                    Spacer(Modifier.height(0.dp))
                    Text("  ")
                    StatusPill(project.status)
                }
                Spacer(Modifier.height(6.dp))
                InfoRow("Original file", project.originalName, mono = false)
                if (!project.packageName.isNullOrBlank()) InfoRow("Package", project.packageName, mono = true)
                if (!project.versionName.isNullOrBlank()) {
                    InfoRow("Version", "${project.versionName} (code ${project.versionCode ?: "-"})")
                }
                InfoRow("Size", SafeNames.humanBytes(project.sizeBytes))
                InfoRow("Created", formatTimestamp(project.createdAt))
                InfoRow("Last opened", formatTimestamp(project.lastOpenedAt))
                if (!project.summary.isNullOrBlank()) InfoRow("Summary", project.summary)
                if (!project.error.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Error: ${project.error}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { onOpenProject(project) }) { Text("Open") }
                    if (project.kind == ProjectEntity.KIND_APK && project.status == ProjectEntity.STATUS_FAILED) {
                        TextButton(onClick = { vm.retryAnalysis(project) }) { Text("Retry") }
                    }
                    if (project.kind == ProjectEntity.KIND_APK && (project.status == ProjectEntity.STATUS_ANALYZING || project.status == ProjectEntity.STATUS_IMPORTING)) {
                        TextButton(onClick = { vm.cancelAnalysis(project.id) }) { Text("Cancel") }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { renameTarget = project; renameText = project.name }) { Text("Rename") }
                    TextButton(onClick = { deleteTarget = project }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }

        Text(
            "Deleting a project removes its database rows, its app-private copy and its generated files and report. Your original document is never touched.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename project") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(80) },
                    label = { Text("Project name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameText.isNotBlank()) vm.renameProject(target, renameText)
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete '${target.name}'?") },
            text = { Text("This deletes the project record, its app-private copy, its generated files and its report. The original file you imported from your own storage is not touched. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteProject(target); deleteTarget = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}
