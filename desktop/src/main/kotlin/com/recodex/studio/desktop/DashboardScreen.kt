package com.recodex.studio.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun DashboardScreen(app: AppState) {
    val s = app.session
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("RECODEX", style = MaterialTheme.typography.displaySmall, color = Accent, fontWeight = FontWeight.Bold)
        Text(
            "Linux desktop workbench to inspect and reverse engineer Android APK files. " +
                "Parsing and Java reconstruction run offline on your machine.",
            color = TextDim,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { chooseOpenFile("Select an APK", "apk")?.let { app.openApk(it) } }) {
                Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open APK")
            }
            OutlinedButton(onClick = { app.screen = Screen.Analyzer }) { Text("APK Analyzer") }
            OutlinedButton(onClick = { app.screen = Screen.Editor }) { Text("Code Editor") }
        }

        if (s.running) {
            Panel(Modifier.fillMaxWidth()) {
                Text("Analyzing ${s.file?.name ?: "APK"}…", style = MaterialTheme.typography.titleSmall)
                LinearProgressIndicator(
                    progress = { s.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = Accent,
                    trackColor = SurfaceB,
                )
                Text("${(s.progress * 100).toInt()}% · ${s.stage}", style = MaterialTheme.typography.labelMedium, color = TextDim)
            }
        }

        val report = s.report
        if (report != null) {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Current APK")
                KeyValue("File", s.file?.absolutePath ?: report.fileName)
                KeyValue("Package", report.manifest.packageName.ifBlank { "—" })
                KeyValue("Version", "${report.manifest.versionName ?: "—"} (code ${report.manifest.versionCode ?: "—"})")
                KeyValue("Size", humanBytes(report.sizeBytes))
                KeyValue("Contents", "${report.dexFiles.size} DEX · ${report.classes.size} classes · ${report.resources.size} resources · ${report.assets.size} assets")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { app.screen = Screen.Analyzer }) { Text("Open report") }
                    OutlinedButton(onClick = { app.session.tab = AnalyzerTab.RECONSTRUCT; app.screen = Screen.Analyzer }) { Text("Browse classes") }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FeatureCard(
                Modifier.weight(1f),
                "APK Analyzer",
                "Decodes AndroidManifest.xml, permissions, activities, services, receivers, providers, resources.arsc, assets, native libraries, signatures and DEX stats.",
            )
            FeatureCard(
                Modifier.weight(1f),
                "Java & Smali",
                "Reconstruct Java source per class with the embedded JADX engine, or read Smali disassembly from the built-in DEX engine. Copy or send code to the editor.",
            )
            FeatureCard(
                Modifier.weight(1f),
                "Tools",
                "Code translator, proto code generator, code editor with save, and an APK project finder with recent files.",
            )
        }

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("How to start")
            listOf(
                "Press Open APK and pick an .apk file. RECODEX reads it as data and never installs or runs it.",
                "In APK Analyzer, use the tabs to read the manifest, permissions, components, resources, assets, signatures and DEX files.",
                "In DEX & Classes or Reconstruct, search for a class and click it. Switch between Java, Smali and Signatures.",
                "Press Export JSON to save the full analysis report to disk.",
                "Use the pencil button in Reconstruct to send code to the Code Editor, then edit and save it.",
            ).forEach { line ->
                Text("• $line", color = TextDim, style = MaterialTheme.typography.bodySmall)
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            SectionTitle("Legal notice")
            Text(
                "RECODEX is a static inspection tool. Use it only for APKs you own or are allowed to inspect. " +
                    "Reconstructed Java is a best-effort view and is never the original source.",
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun FeatureCard(modifier: Modifier, title: String, body: String) {
    Panel(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimaryC, fontWeight = FontWeight.SemiBold)
        Text(body, style = MaterialTheme.typography.bodySmall, color = TextDim)
    }
}
