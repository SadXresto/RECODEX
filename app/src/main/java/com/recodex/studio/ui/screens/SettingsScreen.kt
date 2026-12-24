package com.recodex.studio.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import com.recodex.studio.data.SafeNames
import com.recodex.studio.ui.BulletList
import com.recodex.studio.ui.InfoRow
import com.recodex.studio.ui.NoticeBanner
import com.recodex.studio.ui.BannerTone
import com.recodex.studio.ui.Pill
import com.recodex.studio.ui.ScreenHeader
import com.recodex.studio.ui.SectionCard
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.theme.SuccessGreen
import com.recodex.studio.ui.theme.TextPrimary
import com.recodex.studio.ui.theme.TextSecondary
import com.recodex.studio.ui.theme.WarningAmber
import jadx.api.JadxDecompiler

@Composable
fun SettingsScreen(vm: WorkspaceViewModel) {
    val storage by vm.storage.collectAsStateWithLifecycle()
    val lowRam by vm.lowRam.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    var confirmTemp by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Settings", "Performance, storage, privacy and tool versions")

        SectionCard(title = "Performance") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Low-RAM mode", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        "On: APK import limit 160 MB instead of 512 MB, and analysis keeps fewer class references. Use it on small-memory devices. Saved now for the next import or analysis.",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = lowRam, onCheckedChange = { vm.setLowRam(it) })
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Analysis runs in a WorkManager background worker with progress, cancellation, low-RAM caps and out-of-memory recovery. If an APK runs out of memory, RECODEX marks it failed and asks you to enable Low-RAM mode and retry.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary,
            )
        }

        SectionCard(title = "Storage", trailing = { TextButton(onClick = { vm.refreshStorage() }) { Text("Refresh") } }) {
            InfoRow("Total used", SafeNames.humanBytes(storage.totalBytes))
            InfoRow("Imported originals", SafeNames.humanBytes(storage.importsBytes))
            InfoRow("Generated files", SafeNames.humanBytes(storage.generatedBytes))
            InfoRow("Reports", SafeNames.humanBytes(storage.reportsBytes))
            InfoRow("Database", SafeNames.humanBytes(storage.databaseBytes))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { confirmClear = true }, modifier = Modifier.weight(1f)) { Text("Clear generated", maxLines = 1) }
                OutlinedButton(onClick = { confirmTemp = true }, modifier = Modifier.weight(1f)) { Text("Clean temp files", maxLines = 1) }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Clearing generated files never deletes imported originals or reports. Cleaning temporary files removes only leftover .part and .tmp files.",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary,
            )
        }

        SectionCard(title = "Privacy and safety") {
            BulletList(
                listOf(
                    "RECODEX requests no INTERNET permission and performs no automatic uploads.",
                    "All parsing, reconstruction, translation, proto decoding and code generation run on this device.",
                    "Imported APKs are copied to app-private storage and are never executed or installed.",
                    "External services are not used. Any future feature that needs one must ask for explicit consent first.",
                    "Reconstructed Java/Smali is labelled as reconstructed, never as original source.",
                    "Translations are labelled unverified; RECODEX does not compile or run the generated code.",
                    "Original and generated files are kept in separate directories and editor documents are flagged.",
                ),
                color = TextSecondary,
            )
        }

        SectionCard(title = "Available engines") {
            InfoRow("RECODEX", "1.0.0 (versionCode 1)")
            InfoRow("Kotlin / Compose", "Kotlin 2.0.21 · Compose BOM 2024.10.01 · Material 3")
            InfoRow("JADX", runCatching { JadxDecompiler.getVersion() }.getOrDefault("1.4.7"))
            InfoRow("protobuf-java", "3.21.12 (dynamic binary decoding)")
            InfoRow("Room / WorkManager", "Room 2.6.1 · WorkManager 2.10.0")
            InfoRow("Device", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        }

        SectionCard(title = "Planned features", subtitle = "Not built in this release; no buttons pretend to work") {
            PlannedRow("Apktool resource decoding", "RECODEX decodes resources.arsc with its own Kotlin parser. Apktool is not bundled.")
            PlannedRow("Official protoc code generation", "RECODEX ships a custom DTO scaffold generator; the official protoc compiler is not bundled.")
            PlannedRow("Tree-sitter source parsing", "Translation uses the built-in subset parser and reports unsupported syntax.")
            PlannedRow("Desktop UI for Linux and Windows", "The project is structured for later Compose Multiplatform work, but no desktop target exists today.")
            PlannedRow("Automatic update checks", "When added: check, ask the user before downloading, verify the APK signature, never update silently.")
            PlannedRow("Optional AI assistance", "Would require clear consent and an explicit action before any data leaves the device. No such feature exists now.")
        }

        NoticeBanner(
            "No automatic update check is active in this build. Updates are installed manually from a trusted source.",
            BannerTone.INFO,
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear generated files?") },
            text = { Text("This deletes every file under app-private generated storage. Imported originals, reports and database entries remain. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearGeneratedFiles() }) { Text("Clear generated") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
    if (confirmTemp) {
        AlertDialog(
            onDismissRequest = { confirmTemp = false },
            title = { Text("Clean temporary files?") },
            text = { Text("This deletes only leftover .part and .tmp files in app-private storage.") },
            confirmButton = {
                TextButton(onClick = { confirmTemp = false; vm.cleanTemporaryFiles() }) { Text("Clean") }
            },
            dismissButton = { TextButton(onClick = { confirmTemp = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PlannedRow(name: String, detail: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Pill("Planned", WarningAmber, androidx.compose.ui.graphics.Color(0xFF3B2E0C))
    }
}
