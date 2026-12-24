package com.recodex.studio.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ProjectsScreen(app: AppState) {
    var folder by remember { mutableStateOf(System.getProperty("user.home") ?: ".") }
    var found by remember { mutableStateOf<List<File>>(emptyList()) }
    var scanned by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun scan(path: String) {
        scanning = true
        scope.launch {
            val dir = File(path)
            val list = withContext(Dispatchers.IO) {
                if (!dir.isDirectory) emptyList()
                else dir.walkTopDown()
                    .maxDepth(3)
                    .filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }
                    .take(300)
                    .toList()
            }
            found = list
            scanned = true
            scanning = false
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Projects", style = MaterialTheme.typography.headlineSmall)

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Recent APKs")
            if (app.recent.isEmpty()) {
                Hint("No APKs analyzed yet. Open an APK from the Home or APK Analyzer screen.")
            } else {
                val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }
                app.recent.forEach { rec ->
                    Row(
                        Modifier.fillMaxWidth().clickable { app.openApk(rec.file) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(rec.file.name, fontFamily = Mono, style = MaterialTheme.typography.bodySmall)
                            Text(
                                "${rec.packageName.ifBlank { "unknown package" }} · ${rec.versionName ?: "?"} · ${rec.classCount} classes",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextDim,
                            )
                        }
                        Text(
                            "${humanBytes(rec.file.length())} · ${fmt.format(Date(rec.analyzedAt))}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextDim,
                        )
                        Pill("Open", Accent)
                    }
                }
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Find APK files in a folder")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = folder,
                    onValueChange = { folder = it },
                    label = { Text("Folder path") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = {
                    val f = chooseOpenFile("Pick any file inside the folder") ?: return@OutlinedButton
                    folder = f.parent ?: folder
                    scan(folder)
                }) { Text("Choose…") }
                Button(onClick = { scan(folder) }, enabled = !scanning) { Text(if (scanning) "Scanning…" else "Scan") }
            }
            if (scanned && found.isEmpty()) {
                Hint("No .apk files found in $folder (the scan checks up to 3 folder levels).")
            } else if (!scanned) {
                Hint("Pick a folder and press Scan. Subfolders up to 3 levels deep are searched.")
            }
            found.forEach { f ->
                Row(
                    Modifier.fillMaxWidth().clickable { app.openApk(f) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontFamily = Mono, style = MaterialTheme.typography.bodySmall)
                        Text(f.parent ?: "", style = MaterialTheme.typography.labelSmall, color = TextDim)
                    }
                    Text(humanBytes(f.length()), style = MaterialTheme.typography.labelSmall, color = TextDim)
                    Pill("Analyze", Accent)
                }
            }
            if (found.size >= 300) {
                Hint("Listing stopped at 300 APK files. Use a more specific folder.")
            }
        }
    }
}
