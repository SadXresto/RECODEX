package com.recodex.studio.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.recodex.studio.core.apk.ApkReport
import com.recodex.studio.core.apk.CertInfo
import com.recodex.studio.core.apk.ClassRef
import com.recodex.studio.core.apk.ComponentInfo
import com.recodex.studio.core.apk.ResourceEntry
import com.recodex.studio.core.decompile.ApkSourceService
import com.recodex.studio.data.CodeFileEntity
import com.recodex.studio.data.ProjectEntity
import com.recodex.studio.data.RecodexRepository
import com.recodex.studio.data.SafeNames
import com.recodex.studio.ui.BannerTone
import com.recodex.studio.ui.BulletList
import com.recodex.studio.ui.CodeBlock
import com.recodex.studio.ui.EmptyState
import com.recodex.studio.ui.InfoRow
import com.recodex.studio.ui.MetaChip
import com.recodex.studio.ui.NoticeBanner
import com.recodex.studio.ui.Picker
import com.recodex.studio.ui.Pill
import com.recodex.studio.ui.ScreenHeader
import com.recodex.studio.ui.SectionCard
import com.recodex.studio.ui.StatusPill
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.formatHexId
import com.recodex.studio.ui.rememberTextExporter
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.CyanSoft
import com.recodex.studio.ui.theme.ErrorRed
import com.recodex.studio.ui.theme.JetBrainsMono
import com.recodex.studio.ui.theme.OutlineNavy
import com.recodex.studio.ui.theme.SuccessGreen
import com.recodex.studio.ui.theme.TextMuted
import com.recodex.studio.ui.theme.TextPrimary
import com.recodex.studio.ui.theme.TextSecondary
import com.recodex.studio.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

private data class SourceView(
    val text: String,
    val meta: String,
    val methods: List<String>,
    val warning: String?,
)

private val analyzerTabs = listOf(
    "Overview", "Manifest", "Permissions", "Components", "Resources", "Assets", "Signatures", "DEX & Classes", "Reconstruct",
)

@Composable
fun AnalyzerScreen(vm: WorkspaceViewModel, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = rememberTextExporter(vm)
    val json = remember { Json { prettyPrint = true; encodeDefaults = true } }

    val projects by vm.projects.collectAsStateWithLifecycle()
    val focused by vm.focusedProjectId.collectAsStateWithLifecycle()
    val busy by vm.busyLabel.collectAsStateWithLifecycle()
    val lowRam by vm.lowRam.collectAsStateWithLifecycle()
    val apkProjects = projects.filter { it.kind == ProjectEntity.KIND_APK }

    var selectedId by remember { mutableStateOf<Long?>(null) }
    var tab by remember { mutableStateOf(0) }
    var selectedClass by remember { mutableStateOf<ClassRef?>(null) }
    var classQuery by remember { mutableStateOf("") }
    var sourceMode by remember { mutableStateOf("Java") }
    var sourceText by remember { mutableStateOf<String?>(null) }
    var sourceMeta by remember { mutableStateOf<String?>(null) }
    var sourceWarning by remember { mutableStateOf<String?>(null) }
    var sourceError by remember { mutableStateOf<String?>(null) }
    var sourceMethods by remember { mutableStateOf<List<String>>(emptyList()) }
    var sourceLoading by remember { mutableStateOf(false) }
    var sourceReloadKey by remember { mutableStateOf(0) }
    var report by remember { mutableStateOf<ApkReport?>(null) }
    var reportError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(focused, projects) {
        if (focused != null && apkProjects.any { it.id == focused }) {
            selectedId = focused
        } else if (selectedId != null && apkProjects.none { it.id == selectedId }) {
            selectedId = null
        }
        if (selectedId == null && apkProjects.isNotEmpty()) selectedId = apkProjects.first().id
    }

    val project: ProjectEntity? = apkProjects.firstOrNull { it.id == selectedId }

    LaunchedEffect(project?.id) {
        tab = 0
        selectedClass = null
        classQuery = ""
        sourceMode = "Java"
        sourceText = null
        sourceMeta = null
        sourceWarning = null
        sourceError = null
        sourceMethods = emptyList()
        sourceLoading = false
        sourceReloadKey = 0
        report = null
        reportError = null
    }

    val workFlow = remember(project?.id) {
        project?.let { vm.repo.observeWork(it.id) } ?: flowOf(null)
    }
    val workInfo: WorkInfo? by workFlow.collectAsStateWithLifecycle(initialValue = null)

    LaunchedEffect(project?.id, project?.status) {
        val p = project
        if (p != null && p.status == ProjectEntity.STATUS_READY) {
            val loaded = withContext(Dispatchers.IO) { vm.repo.readReport(p.id) }
            report = loaded
            reportError = if (loaded == null) "The analysis report file is missing. Press Re-analyze to rebuild it." else null
        } else {
            report = null
            reportError = null
        }
    }

    val sourceService = remember(project?.id) {
        project?.let { ApkSourceService(File(it.originalPath), File(context.cacheDir, "source_cache")) }
    }
    DisposableEffect(sourceService) {
        onDispose { sourceService?.reset() }
    }

    LaunchedEffect(project?.id, selectedClass?.descriptor, sourceMode, project?.status, sourceReloadKey) {
        val svc = sourceService
        val cls = selectedClass
        if (svc == null || cls == null || project?.status != ProjectEntity.STATUS_READY) {
            sourceText = null
            sourceMeta = null
            sourceWarning = null
            sourceError = null
            sourceMethods = emptyList()
            sourceLoading = false
            return@LaunchedEffect
        }
        sourceLoading = true
        sourceError = null
        sourceWarning = null
        sourceText = null
        sourceMethods = emptyList()
        val mode = sourceMode
        val outcome = withContext(Dispatchers.IO) {
            runCatching {
                if (mode == "Java") {
                    val r = svc.java(cls.className)
                    SourceView(r.javaSource, "Reconstructed Java · ${r.engine} · NOT original source", r.methods, r.error)
                } else {
                    SourceView(svc.smali(cls.dexName, cls.descriptor), "Smali disassembly · RECODEX DEX engine", emptyList(), null)
                }
            }
        }
        outcome.fold(
            onSuccess = { view ->
                sourceText = view.text
                sourceMeta = view.meta
                sourceWarning = view.warning
                sourceMethods = view.methods
            },
            onFailure = { e ->
                sourceError = e.message ?: "Source generation failed."
            },
        )
        sourceLoading = false
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val id = vm.importApk(uri)
                if (id != null) {
                    vm.focusProject(id)
                    selectedId = id
                }
            }
        }
    }

    fun saveSourceToEditor() {
        val p = project ?: return
        val cls = selectedClass ?: return
        val text = sourceText ?: return
        val mode = sourceMode
        val ext = if (mode == "Java") "java" else "smali"
        val simple = cls.className.substringAfterLast('.').replace('$', '_')
        scope.launch {
            val entity = CodeFileEntity(
                projectId = p.id,
                name = "$simple.$ext",
                language = if (mode == "Java") "java" else "smali",
                content = text,
                isOriginal = true,
                origin = if (mode == "Java") "Reconstructed from ${p.originalName} with JADX · not original source" else "Smali disassembly from ${p.originalName} · RECODEX DEX engine",
            )
            val id = vm.repo.saveCodeFile(entity)
            vm.focusCodeFile(id)
            onNavigate("editor")
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("APK Analyzer", "Static inspection of APKs you own or are allowed to inspect")
        NoticeBanner(
            "APKs are parsed statically on this device: manifest, resources, assets, signatures and DEX. Imported APKs are never installed or executed. Only import apps you own or have permission to inspect.",
            BannerTone.INFO,
        )
        if (busy != null) NoticeBanner(busy!!, BannerTone.INFO)

        SectionCard(title = "APK project", subtitle = "Analysis runs in a WorkManager background worker with progress, cancellation and out-of-memory handling") {
            if (apkProjects.isEmpty()) {
                Text("No APK projects yet. Import an APK to start.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                val labels = apkProjects.map { p -> "${p.name} · ${p.packageName ?: p.originalName}" }
                val idx = apkProjects.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
                Picker("APK project", labels, idx, { i ->
                    val p = apkProjects[i]
                    selectedId = p.id
                    vm.focusProject(p.id)
                }, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { importer.launch(arrayOf("*/*")) }, enabled = busy == null) { Text(if (busy != null) "Importing…" else "Import APK") }
                OutlinedButton(onClick = { onNavigate("projects") }) { Text("All projects") }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Accepts .apk files up to ${if (lowRam) "160 MB (Low-RAM mode)" else "512 MB"}. RECODEX checks the extension, then verifies that AndroidManifest.xml exists inside the ZIP before importing. The original document is copied into app-private storage and is never modified.",
                style = MaterialTheme.typography.labelSmall, color = TextMuted,
            )
        }

        if (project == null) {
            EmptyState(
                "No APK project selected",
                "Import an APK or choose an existing APK project above. Analysis covers manifest, permissions, components, resources, assets, signatures, DEX files and classes.",
            )
        } else {
            SectionCard(title = project.name, trailing = { StatusPill(project.status) }) {
                InfoRow("Original file", project.originalName)
                InfoRow("Size", SafeNames.humanBytes(project.sizeBytes))
                if (!project.packageName.isNullOrBlank()) InfoRow("Package", project.packageName, mono = true)
                if (!project.summary.isNullOrBlank()) InfoRow("Summary", project.summary)

                if (project.status == ProjectEntity.STATUS_ANALYZING || project.status == ProjectEntity.STATUS_IMPORTING) {
                    Spacer(Modifier.height(10.dp))
                    val progress = workInfo?.progress?.getInt(RecodexRepository.KEY_PROGRESS, -1) ?: -1
                    val stage = workInfo?.progress?.getString(RecodexRepository.KEY_STAGE)
                    if (progress >= 0) {
                        LinearProgressIndicator(progress = { progress.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth(), color = Cyan, trackColor = OutlineNavy)
                        Spacer(Modifier.height(4.dp))
                        Text("$progress% · ${stage ?: "Working…"}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Cyan, trackColor = OutlineNavy)
                        Spacer(Modifier.height(4.dp))
                        Text(stage ?: "Waiting for the background worker…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.cancelAnalysis(project.id) }) { Text("Cancel analysis") }
                }

                if (project.status == ProjectEntity.STATUS_FAILED) {
                    Spacer(Modifier.height(8.dp))
                    NoticeBanner(project.error ?: "Analysis failed.", BannerTone.ERROR)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { vm.retryAnalysis(project) }) { Text("Retry analysis") }
                }

                if (project.status == ProjectEntity.STATUS_READY) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { vm.retryAnalysis(project) }, modifier = Modifier.weight(1f)) { Text("Re-analyze", maxLines = 1) }
                        OutlinedButton(onClick = {
                            val r = report
                            if (r != null) {
                                val content = json.encodeToString(ApkReport.serializer(), r)
                                exporter.export("${SafeNames.sanitizeFileName(project.name)}_report.json", content)
                            } else {
                                vm.postMessage("The report is not loaded yet. Wait for analysis to finish.")
                            }
                        }, modifier = Modifier.weight(1f), enabled = report != null) { Text("Export JSON", maxLines = 1) }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("The JSON report contains reconstructed metadata and is exported through the system file picker.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }

            if (project.status == ProjectEntity.STATUS_READY) {
                if (reportError != null) NoticeBanner(reportError!!, BannerTone.ERROR)
                val r = report
                if (r == null) {
                    SectionCard { Text("Loading report…", style = MaterialTheme.typography.bodySmall, color = TextSecondary) }
                } else {
                    ScrollableTabRow(
                        selectedTabIndex = tab,
                        edgePadding = 0.dp,
                        containerColor = Color.Transparent,
                        contentColor = Cyan,
                    ) {
                        analyzerTabs.forEachIndexed { index, title ->
                            Tab(
                                selected = tab == index,
                                onClick = { tab = index },
                                text = { Text(title, style = MaterialTheme.typography.labelLarge, fontSize = 12.sp, maxLines = 1) },
                                selectedContentColor = Cyan,
                                unselectedContentColor = TextSecondary,
                            )
                        }
                    }
                    when (tab) {
                        0 -> OverviewTab(r, project)
                        1 -> ManifestTab(r)
                        2 -> PermissionsTab(r)
                        3 -> ComponentsTab(r)
                        4 -> ResourcesTab(r)
                        5 -> AssetsTab(r)
                        6 -> SignaturesTab(r)
                        7 -> DexClassesTab(r, classQuery, { classQuery = it }) { cls ->
                            selectedClass = cls
                            tab = 8
                        }
                        8 -> ReconstructTab(
                            project = project,
                            report = r,
                            selectedClass = selectedClass,
                            classQuery = classQuery,
                            onQuery = { classQuery = it },
                            onSelectClass = { selectedClass = it },
                            onClearClass = { selectedClass = null },
                            sourceMode = sourceMode,
                            onModeChange = { sourceMode = it },
                            sourceText = sourceText,
                            sourceMeta = sourceMeta,
                            sourceWarning = sourceWarning,
                            sourceError = sourceError,
                            sourceLoading = sourceLoading,
                            sourceMethods = sourceMethods,
                            onSave = { saveSourceToEditor() },
                            onRetry = { sourceReloadKey += 1 },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ---------------------------------------------------------------------------- Overview
@Composable
private fun OverviewTab(r: ApkReport, project: ProjectEntity) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Identity") {
            InfoRow("File name", r.fileName)
            InfoRow("Size", "${SafeNames.humanBytes(r.sizeBytes)} (${r.sizeBytes} bytes)")
            InfoRow("SHA-256", r.sha256, mono = true)
            InfoRow("MD5", r.md5, mono = true)
            InfoRow("Package", r.manifest.packageName.ifBlank { "-" }, mono = true)
            InfoRow("Version", "${r.manifest.versionName ?: "-"} (code ${r.manifest.versionCode ?: "-"})")
            InfoRow("SDK", "min ${r.manifest.minSdk ?: "-"} · target ${r.manifest.targetSdk ?: "-"} · compile ${r.manifest.compileSdk ?: "-"}")
            InfoRow("App label", r.manifest.applicationLabel ?: "-")
            InfoRow("Main activity", r.manifest.mainActivity ?: "-", mono = true)
            InfoRow("Debuggable", if (r.manifest.debuggable) "Yes" else "No")
            InfoRow("Allow backup", r.manifest.allowBackup?.let { if (it) "Yes" else "No" } ?: "Not specified")
            InfoRow("Cleartext traffic", r.manifest.usesCleartextTraffic?.let { if (it) "Allowed" else "Blocked" } ?: "Not specified")
        }
        SectionCard(title = "Contents") {
            InfoRow("DEX files", r.dexFiles.size.toString())
            InfoRow("Classes listed", r.classes.size.toString())
            InfoRow("Permissions", r.permissions.size.toString())
            InfoRow("Resources", r.resources.size.toString())
            InfoRow("Assets", r.assets.size.toString())
            InfoRow("Native libraries", r.nativeLibraries.size.toString())
            InfoRow("Analyzed", com.recodex.studio.ui.formatTimestamp(r.analysedAt))
        }
        SectionCard(title = "Warnings") {
            if (r.warnings.isEmpty()) {
                Text("No warnings were reported by the parser.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                BulletList(r.warnings, color = WarningAmber)
            }
            if (r.lowRamTruncated) {
                Spacer(Modifier.height(8.dp))
                NoticeBanner("Low-RAM mode truncated some class listings. Counts for DEX tables are complete; the listed class array and report may be shorter.", BannerTone.WARN)
            }
        }
    }
}

// ---------------------------------------------------------------------------- Manifest
@Composable
private fun ManifestTab(r: ApkReport) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Manifest details") {
            InfoRow("Package", r.manifest.packageName.ifBlank { "-" }, mono = true)
            InfoRow("Version name", r.manifest.versionName ?: "-")
            InfoRow("Version code", r.manifest.versionCode?.toString() ?: "-")
            InfoRow("Min SDK", r.manifest.minSdk?.toString() ?: "-")
            InfoRow("Target SDK", r.manifest.targetSdk?.toString() ?: "-")
            InfoRow("Compile SDK", r.manifest.compileSdk?.toString() ?: "-")
            InfoRow("Application class", r.manifest.applicationClass ?: "-", mono = true)
            InfoRow("Main activity", r.manifest.mainActivity ?: "-", mono = true)
            InfoRow("Exported components", r.manifest.exportedComponents.size.toString())
            InfoRow("Permissions", r.manifest.permissionCount.toString())
        }
        if (r.manifest.usesFeatures.isNotEmpty() || r.manifest.usesLibraries.isNotEmpty() || r.manifest.nativeLibraries.isNotEmpty()) {
            SectionCard(title = "Declared features, libraries and native code") {
                if (r.manifest.usesFeatures.isNotEmpty()) {
                    Text("uses-feature", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    BulletList(r.manifest.usesFeatures, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                }
                if (r.manifest.usesLibraries.isNotEmpty()) {
                    Text("uses-library", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    BulletList(r.manifest.usesLibraries, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                }
                if (r.manifest.nativeLibraries.isNotEmpty()) {
                    Text("Native libraries", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    BulletList(r.manifest.nativeLibraries, color = TextSecondary)
                }
            }
        }
        SectionCard(title = "Decoded AndroidManifest.xml", subtitle = "Binary XML decoded by RECODEX · text form") {
            CodeBlock(r.manifestXml, maxHeight = 480.dp)
        }
    }
}

// ---------------------------------------------------------------------------- Permissions
@Composable
private fun PermissionsTab(r: ApkReport) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Requested permissions", subtitle = "${r.permissions.size} total · dangerous flags come from RECODEX's built-in Android permission table, not from the APK") {
            if (r.permissions.isEmpty()) {
                Text("This APK declares no uses-permission entries.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                r.permissions.forEachIndexed { index, perm ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 5.dp))
                    Column(Modifier.fillMaxWidth()) {
                        Text(perm.name, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontFamily = JetBrainsMono)
                        Spacer(Modifier.height(3.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (perm.dangerous) Pill("Dangerous", WarningAmber, Color(0xFF3B2E0C))
                            else Pill("Normal / signature", TextSecondary, NavyChip)
                            if (perm.group.isNotBlank()) Pill(perm.group, Cyan, CyanSoft)
                            if (perm.maxSdkVersion != null) Pill("maxSdk ${perm.maxSdkVersion}", TextSecondary, NavyChip)
                        }
                    }
                }
            }
        }
        NoticeBanner("Permission danger levels are shown for review only. RECODEX does not evaluate whether an APK is safe or malicious.", BannerTone.INFO)
    }
}

private val NavyChip = Color(0xFF1A2A42)

// ---------------------------------------------------------------------------- Components
@Composable
private fun ComponentsTab(r: ApkReport) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ComponentSection("Activities", r.manifest.activities)
        ComponentSection("Services", r.manifest.services)
        ComponentSection("Broadcast receivers", r.manifest.receivers)
        ComponentSection("Content providers", r.manifest.providers)
    }
}

@Composable
private fun ComponentSection(title: String, components: List<ComponentInfo>) {
    SectionCard(title = title, subtitle = "${components.size} declared") {
        if (components.isEmpty()) {
            Text("None declared in the manifest.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        } else {
            components.forEachIndexed { index, comp ->
                if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 5.dp))
                Column(Modifier.fillMaxWidth()) {
                    Text(comp.name, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontFamily = JetBrainsMono)
                    Spacer(Modifier.height(3.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        when (comp.exported) {
                            true -> Pill("exported", WarningAmber, Color(0xFF3B2E0C))
                            false -> Pill("not exported", TextSecondary, NavyChip)
                            null -> Pill("exported: default", TextSecondary, NavyChip)
                        }
                        if (comp.mainLauncher) Pill("MAIN / LAUNCHER", SuccessGreen, Color(0xFF0E3B2E))
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- Resources
@Composable
private fun ResourcesTab(r: ApkReport) {
    var query by remember { mutableStateOf("") }
    val filtered = if (query.isBlank()) r.resources else r.resources.filter {
        it.name.contains(query, ignoreCase = true) || it.type.contains(query, ignoreCase = true) || it.value.contains(query, ignoreCase = true)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Resources", subtitle = "${r.resources.size} entries parsed from resources.arsc") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Filter by type, name or value") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                Text(if (r.resources.isEmpty()) "No resources were decoded (the APK may use a compact or protected resource table)." else "No resources match '$query'.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                filtered.take(150).forEachIndexed { index, res ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 4.dp))
                    ResourceRow(res)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (filtered.size > 150) "Showing the first 150 of ${filtered.size} matching entries (${r.resources.size} total). Export the JSON report for the complete list."
                    else "Showing ${filtered.size} of ${r.resources.size} entries.",
                    style = MaterialTheme.typography.labelSmall, color = TextMuted,
                )
            }
        }
    }
}

@Composable
private fun ResourceRow(res: ResourceEntry) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text("${formatHexId(res.id)}  ${res.type}/${res.name}", style = MaterialTheme.typography.bodySmall, color = Cyan, fontFamily = JetBrainsMono)
        Text(res.value, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontFamily = JetBrainsMono)
    }
}

// ---------------------------------------------------------------------------- Assets
@Composable
private fun AssetsTab(r: ApkReport) {
    SectionCard(title = "Assets", subtitle = "${r.assets.size} files") {
        if (r.assets.isEmpty()) {
            Text("No assets/ entries in this APK.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        } else {
            r.assets.take(300).forEachIndexed { index, asset ->
                if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 4.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(asset.path, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontFamily = JetBrainsMono, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(SafeNames.humanBytes(asset.sizeBytes), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            if (r.assets.size > 300) {
                Spacer(Modifier.height(6.dp))
                Text("Showing the first 300 of ${r.assets.size} assets. Export the JSON report for the full list.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
    }
}

// ---------------------------------------------------------------------------- Signatures
@Composable
private fun SignaturesTab(r: ApkReport) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "Signature verification") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.signatures.verified) Pill("Verified", SuccessGreen, Color(0xFF0E3B2E)) else Pill("Not verified", WarningAmber, Color(0xFF3B2E0C))
                if (r.signatures.schemes.isEmpty()) Pill("No schemes found", TextSecondary, NavyChip)
                else r.signatures.schemes.forEach { Pill(it, Cyan, CyanSoft) }
            }
            if (r.signatures.notes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                BulletList(r.signatures.notes, color = WarningAmber)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Verification checks signature blocks, digests and certificate chains locally. It does not prove the app is trustworthy; compare the certificate SHA-256 with the publisher's published fingerprint.",
                style = MaterialTheme.typography.labelSmall, color = TextMuted,
            )
        }
        CertSection("v1 (JAR) certificates", r.signatures.v1Certificates)
        CertSection("v2 (APK Signature Scheme v2) certificates", r.signatures.v2Certificates)
        CertSection("v3 (APK Signature Scheme v3) certificates", r.signatures.v3Certificates)
    }
}

@Composable
private fun CertSection(title: String, certs: List<CertInfo>) {
    SectionCard(title = title, subtitle = "${certs.size} certificate(s)") {
        if (certs.isEmpty()) {
            Text("No certificates in this scheme.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        } else {
            certs.forEachIndexed { index, cert ->
                if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 6.dp))
                InfoRow("Subject", cert.subject)
                InfoRow("Issuer", cert.issuer)
                InfoRow("SHA-256", cert.sha256, mono = true)
                InfoRow("Serial", cert.serial, mono = true)
                InfoRow("Valid from", cert.notBefore)
                InfoRow("Valid until", cert.notAfter)
            }
        }
    }
}

// ---------------------------------------------------------------------------- DEX and classes
@Composable
private fun DexClassesTab(r: ApkReport, query: String, onQuery: (String) -> Unit, onClassClick: (ClassRef) -> Unit) {
    val filtered = if (query.isBlank()) r.classes else r.classes.filter {
        it.className.contains(query, ignoreCase = true) || it.descriptor.contains(query, ignoreCase = true) || it.dexName.contains(query, ignoreCase = true)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionCard(title = "DEX files", subtitle = "${r.dexFiles.size} DEX file(s)") {
            if (r.dexFiles.isEmpty()) {
                Text("No classes.dex or other DEX files were found in this APK.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                r.dexFiles.forEachIndexed { index, dex ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 6.dp))
                    Column {
                        Text(dex.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, fontFamily = JetBrainsMono)
                        Text("DEX version ${dex.version} · ${SafeNames.humanBytes(dex.sizeBytes)}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Spacer(Modifier.height(3.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill("${dex.classCount} classes", Cyan, CyanSoft)
                            Pill("${dex.methodCount} methods", Cyan, CyanSoft)
                            Pill("${dex.fieldCount} fields", Cyan, CyanSoft)
                            Pill("${dex.stringCount} strings", Cyan, CyanSoft)
                        }
                    }
                }
            }
        }
        SectionCard(title = "Classes", subtitle = "${r.classes.size} listed · tap a class to reconstruct it") {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                label = { Text("Search class name, descriptor or DEX file") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            if (filtered.isEmpty()) {
                Text(if (r.classes.isEmpty()) "No classes were listed." else "No classes match '$query'.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                filtered.take(150).forEachIndexed { index, cls ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 3.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { onClassClick(cls) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(cls.className, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontFamily = JetBrainsMono)
                            Text("${cls.descriptor} · ${cls.dexName}", style = MaterialTheme.typography.labelSmall, color = TextMuted, fontFamily = JetBrainsMono)
                        }
                        Spacer(Modifier.width(8.dp))
                        Pill("Reconstruct", Cyan, CyanSoft)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (filtered.size > 150) "Showing the first 150 of ${filtered.size} matching classes (${r.classes.size} listed). Narrow the search or export the JSON report to see more."
                    else "Showing ${filtered.size} of ${r.classes.size} listed classes.",
                    style = MaterialTheme.typography.labelSmall, color = TextMuted,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- Reconstruct
@Composable
private fun ReconstructTab(
    project: ProjectEntity,
    report: ApkReport,
    selectedClass: ClassRef?,
    classQuery: String,
    onQuery: (String) -> Unit,
    onSelectClass: (ClassRef) -> Unit,
    onClearClass: () -> Unit,
    sourceMode: String,
    onModeChange: (String) -> Unit,
    sourceText: String?,
    sourceMeta: String?,
    sourceWarning: String?,
    sourceError: String?,
    sourceLoading: Boolean,
    sourceMethods: List<String>,
    onSave: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (selectedClass == null) {
            SectionCard(title = "Choose a class", subtitle = "Java is reconstructed on device with JADX · Smali uses RECODEX's own disassembler") {
                val filtered = if (classQuery.isBlank()) report.classes else report.classes.filter {
                    it.className.contains(classQuery, ignoreCase = true) || it.descriptor.contains(classQuery, ignoreCase = true)
                }
                OutlinedTextField(
                    value = classQuery,
                    onValueChange = onQuery,
                    label = { Text("Search classes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(if (report.classes.isEmpty()) "This APK has no listed classes to reconstruct." else "No classes match '$classQuery'.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                } else {
                    filtered.take(100).forEachIndexed { index, cls ->
                        if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 3.dp))
                        Column(Modifier.fillMaxWidth().clickable { onSelectClass(cls) }.padding(vertical = 6.dp)) {
                            Text(cls.className, style = MaterialTheme.typography.bodySmall, color = TextPrimary, fontFamily = JetBrainsMono)
                            Text("${cls.descriptor} · ${cls.dexName}", style = MaterialTheme.typography.labelSmall, color = TextMuted, fontFamily = JetBrainsMono)
                        }
                    }
                    if (filtered.size > 100) {
                        Spacer(Modifier.height(6.dp))
                        Text("Showing the first 100 of ${filtered.size} matching classes. Narrow the search to find others.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }
        }
        SectionCard(title = selectedClass?.className ?: "Reconstructed source", subtitle = selectedClass?.let { "${it.dexName} · ${it.descriptor}" }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selectedClass != null) {
                    if (sourceMode == "Java") Button(onClick = { onModeChange("Java") }, modifier = Modifier.weight(1f)) { Text("Java · JADX", maxLines = 1) }
                    else OutlinedButton(onClick = { onModeChange("Java") }, modifier = Modifier.weight(1f)) { Text("Java · JADX", maxLines = 1) }
                    if (sourceMode == "Smali") Button(onClick = { onModeChange("Smali") }, modifier = Modifier.weight(1f)) { Text("Smali", maxLines = 1) }
                    else OutlinedButton(onClick = { onModeChange("Smali") }, modifier = Modifier.weight(1f)) { Text("Smali", maxLines = 1) }
                }
            }
            if (selectedClass == null) {
                Spacer(Modifier.height(8.dp))
                Text("Pick a class above to view its reconstructed Java source or Smali disassembly. Reconstruction runs locally and may take a few seconds for large classes.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetaChip(if (sourceMode == "Java") "RECONSTRUCTED · NOT ORIGINAL SOURCE" else "DISASSEMBLY · RECODEX DEX ENGINE", Cyan)
                    TextButton(onClick = onClearClass) { Text("Change class") }
                }
                if (sourceMeta != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(sourceMeta!!, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                if (sourceWarning != null) {
                    Spacer(Modifier.height(8.dp))
                    NoticeBanner("Reconstruction warning: ${sourceWarning!!}", BannerTone.WARN)
                }
                Spacer(Modifier.height(10.dp))
                if (sourceLoading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Cyan)
                        Text(if (sourceMode == "Java") "Reconstructing with JADX on this device… large classes can take a few seconds." else "Disassembling DEX with the RECODEX engine…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                } else if (sourceError != null) {
                    NoticeBanner("Could not generate source: ${sourceError!!}", BannerTone.ERROR)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onRetry) { Text("Try again") }
                } else if (sourceText != null) {
                    OutlinedButton(onClick = onSave) { Text("Save to Code Editor (reconstructed original)") }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Saved documents are flagged as original/reconstructed and open read-only in the Code Editor. Use Duplicate there for an editable copy. Results are best-effort reconstruction, never the original source.",
                        style = MaterialTheme.typography.labelSmall, color = TextMuted,
                    )
                    Spacer(Modifier.height(8.dp))
                    CodeBlock(sourceText, maxHeight = 520.dp)
                    if (sourceMode == "Java" && sourceMethods.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Methods reported by JADX (${sourceMethods.size})", style = MaterialTheme.typography.titleSmall, color = Cyan)
                        Spacer(Modifier.height(4.dp))
                        sourceMethods.take(60).forEach { method ->
                            Text(method, style = MaterialTheme.typography.bodySmall, color = TextSecondary, fontFamily = JetBrainsMono, modifier = Modifier.padding(vertical = 1.dp))
                        }
                        if (sourceMethods.size > 60) {
                            Text("…and ${sourceMethods.size - 60} more methods.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                } else {
                    Text("No source loaded for this class yet.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
        NoticeBanner(
            "Imported APKs are never executed. Reconstruction is a static, best-effort view for apps you own or are allowed to inspect.",
            BannerTone.INFO,
        )
    }
}
