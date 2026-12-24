package com.recodex.studio.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import jadx.api.JadxDecompiler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(app: AppState) {
    val scope = rememberCoroutineScope()
    var cacheStatus by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Engine")
            KeyValue("JADX", runCatching { JadxDecompiler.getVersion() }.getOrDefault("unknown"))
            KeyValue("APK analyzer", "RECODEX static parser (manifest, resources, signatures, DEX)")
            KeyValue("DEX engine", "RECODEX built-in (DexParser + SmaliDisassembler)")
            KeyValue("Java runtime", "${System.getProperty("java.version")} · ${System.getProperty("java.vendor")}")
            KeyValue("Operating system", "${System.getProperty("os.name")} ${System.getProperty("os.version")} · ${System.getProperty("os.arch")}")
            KeyValue("Cache folder", app.cacheDir.absolutePath)
        }

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Cache")
            Text(
                "JADX working files live in the cache folder. Clear it if decompiling misbehaves.",
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = {
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        runCatching {
                            app.cacheDir.deleteRecursively()
                            app.cacheDir.mkdirs()
                        }
                    }
                    cacheStatus = res.fold({ "Cache cleared" }, { "Failed: ${it.message}" })
                }
            }) { Text("Clear cache") }
            if (cacheStatus.isNotEmpty()) Text(cacheStatus, style = MaterialTheme.typography.labelMedium, color = TextDim)
        }

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Workflow")
            listOf(
                "Open APK: choose any .apk file. RECODEX reads it as data and never runs or installs it.",
                "APK Analyzer tabs: Overview, Manifest, Permissions, Components, Resources, Assets, Signatures, DEX & Classes, Reconstruct.",
                "DEX & Classes or Reconstruct: search for a class and click it. Switch between Java (JADX), Smali and Signatures.",
                "Pencil button in Reconstruct: send code to the Code Editor. Save it from there.",
                "Export JSON: write the full analysis report to disk.",
                "Command line: ./run.sh path/to/app.apk starts the app with that APK open.",
            ).forEach { line ->
                Text("• $line", color = TextDim, style = MaterialTheme.typography.bodySmall)
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Legal notice")
            Text(
                "RECODEX is a static inspection tool. Use it only for APKs you own or are allowed to inspect. " +
                    "Reconstructed Java is best-effort and is never the original source. " +
                    "Removing protection from apps you do not own may be illegal in your country.",
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
