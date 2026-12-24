package com.recodex.studio.ui.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recodex.studio.data.AnalysisEntity
import com.recodex.studio.data.ProjectEntity
import com.recodex.studio.data.SafeNames
import com.recodex.studio.data.TranslationEntity
import com.recodex.studio.ui.InfoRow
import com.recodex.studio.ui.NoticeBanner
import com.recodex.studio.ui.BannerTone
import com.recodex.studio.ui.Pill
import com.recodex.studio.ui.ScreenHeader
import com.recodex.studio.ui.SectionCard
import com.recodex.studio.ui.StatusPill
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.formatTimestamp
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.CyanSoft
import com.recodex.studio.ui.theme.OutlineNavy
import com.recodex.studio.ui.theme.SuccessGreen
import com.recodex.studio.ui.theme.TextMuted
import com.recodex.studio.ui.theme.TextPrimary
import com.recodex.studio.ui.theme.TextSecondary
import com.recodex.studio.ui.theme.WarningAmber
import com.recodex.studio.core.translate.TranslationEngine

@Composable
fun DashboardScreen(
    vm: WorkspaceViewModel,
    onNavigate: (String) -> Unit,
    onOpenProject: (ProjectEntity) -> Unit,
) {
    val projects by vm.projects.collectAsStateWithLifecycle()
    val analyses by vm.recentAnalyses.collectAsStateWithLifecycle()
    val translations by vm.recentTranslations.collectAsStateWithLifecycle()
    val storage by vm.storage.collectAsStateWithLifecycle()
    val lowRam by vm.lowRam.collectAsStateWithLifecycle()
    val busy by vm.busyLabel.collectAsStateWithLifecycle()

    LaunchedEffect(projects.size, translations.size) { vm.refreshStorage() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Text("RECODEX", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text("Understand. Decompile. Translate. Rebuild.", style = MaterialTheme.typography.bodyMedium, color = Cyan)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("ON-DEVICE ONLY", Cyan, CyanSoft)
                Pill("NO INTERNET PERMISSION", SuccessGreen, androidx.compose.ui.graphics.Color(0xFF0E3B2E))
                if (lowRam) Pill("LOW-RAM MODE", WarningAmber, androidx.compose.ui.graphics.Color(0xFF3B2E0C))
            }
        }

        if (busy != null) NoticeBanner(busy!!, BannerTone.INFO)

        SectionCard(title = "Quick actions", subtitle = "All work stays in app-private storage") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { onNavigate("analyzer") }, modifier = Modifier.weight(1f)) { Text("APK Analyzer", maxLines = 1) }
                OutlinedButton(onClick = { onNavigate("translator") }, modifier = Modifier.weight(1f)) { Text("Translate", maxLines = 1) }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { onNavigate("proto") }, modifier = Modifier.weight(1f)) { Text("Proto Studio", maxLines = 1) }
                OutlinedButton(onClick = { onNavigate("editor") }, modifier = Modifier.weight(1f)) { Text("Code Editor", maxLines = 1) }
            }
        }

        SectionCard(
            title = "Storage use",
            subtitle = "Originals are kept separate from generated files",
            trailing = { TextButton(onClick = { vm.refreshStorage() }) { Text("Refresh") } },
        ) {
            InfoRow("Total used", SafeNames.humanBytes(storage.totalBytes))
            InfoRow("Imported originals", SafeNames.humanBytes(storage.importsBytes))
            InfoRow("Generated files", SafeNames.humanBytes(storage.generatedBytes))
            InfoRow("Reports", SafeNames.humanBytes(storage.reportsBytes))
            InfoRow("Database", SafeNames.humanBytes(storage.databaseBytes))
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { onNavigate("settings") }) { Text("Manage storage in Settings") }
        }

        SectionCard(title = "Available tools", subtitle = "No fake features: items marked Planned are not built yet") {
            ToolRow("APK manifest & resource parser", "Pure Kotlin: binary XML, resources.arsc, signatures, assets", true)
            ToolRow("DEX analysis & Smali disassembler", "Own DEX parser + Smali disassembler", true)
            ToolRow("Java reconstruction", "JADX 1.4.7, fully on device · results are reconstructed", true)
            ToolRow("Proto parser + binary decoding", "Hand-written parser · protobuf-java DynamicMessage decoding", true)
            ToolRow("Proto code generator (custom)", "Built-in DTO scaffold generator · 8 languages · not official protoc", true)
            ToolRow("Code translator", "Subset translator: Kotlin, Java, C++, Python, JavaScript", true)
            ToolRow("Code editor", "Tabs, folding, line numbers, find & replace, read-only originals", true)
            ToolRow("Apktool resource decoding", "Planned · custom resources.arsc parser ships instead", false)
            ToolRow("Official protoc code generation", "Planned · custom DTO scaffold generator ships instead", false)
            ToolRow("Tree-sitter source parsing", "Planned · built-in subset parsers ship instead", false)
            ToolRow("Automatic update checks", "Planned · consent + signature verification required", false)
            ToolRow("Desktop UI (Linux / Windows)", "Planned · not part of this release", false)
        }

        SectionCard(
            title = "Recent projects",
            trailing = { if (projects.isNotEmpty()) TextButton(onClick = { onNavigate("projects") }) { Text("All (${projects.size})") } },
        ) {
            if (projects.isEmpty()) {
                Text("No projects yet. Import an APK in the APK Analyzer or a .proto in Proto Studio.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                projects.take(4).forEachIndexed { index, project ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 4.dp))
                    Column(Modifier.fillMaxWidth().clickable { onOpenProject(project) }.padding(vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(project.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                            Spacer(Modifier.width(8.dp))
                            Pill(project.kind, Cyan, CyanSoft)
                            Spacer(Modifier.width(6.dp))
                            StatusPill(project.status)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            project.summary ?: project.originalName,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                        )
                        Text(
                            "${SafeNames.humanBytes(project.sizeBytes)} · opened ${formatTimestamp(project.lastOpenedAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                }
            }
        }

        SectionCard(title = "Recent analyses") {
            if (analyses.isEmpty()) {
                Text("No analyses yet. Imported APKs are analyzed in the background with WorkManager.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                analyses.take(5).forEachIndexed { index, analysis ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 4.dp))
                    AnalysisRow(analysis)
                }
            }
        }

        SectionCard(title = "Recent translations") {
            if (translations.isEmpty()) {
                Text("No translations yet. Supported subset: ${TranslationEngine.SUPPORTED_FEATURES.size} feature groups across 5 languages. Unsupported features are listed, never guessed.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                translations.take(5).forEachIndexed { index, translation ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 4.dp))
                    TranslationRow(translation)
                }
            }
        }

        Text(
            "RECODEX never uploads files, never runs imported APKs, and never claims reconstructed code is the original source or that unverified translations are correct.",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}

@Composable
private fun ToolRow(name: String, detail: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Spacer(Modifier.width(8.dp))
        if (ready) Pill("Ready", SuccessGreen, androidx.compose.ui.graphics.Color(0xFF0E3B2E))
        else Pill("Planned", WarningAmber, androidx.compose.ui.graphics.Color(0xFF3B2E0C))
    }
}

@Composable
private fun AnalysisRow(analysis: AnalysisEntity) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(analysis.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
            Pill(analysis.kind, Cyan, CyanSoft)
        }
        Text(analysis.summary, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2)
        Text(formatTimestamp(analysis.createdAt), style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
}

@Composable
private fun TranslationRow(translation: TranslationEntity) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(translation.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        Text("${translation.sourceLang} → ${translation.targetLang}", style = MaterialTheme.typography.bodySmall, color = Cyan)
        Text(formatTimestamp(translation.createdAt), style = MaterialTheme.typography.labelSmall, color = TextMuted)
    }
}
