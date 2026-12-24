package com.recodex.studio.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recodex.studio.core.apk.ApkReport
import com.recodex.studio.core.apk.CertInfo
import com.recodex.studio.core.apk.ClassRef
import com.recodex.studio.core.apk.ComponentInfo
import com.recodex.studio.core.apk.ResourceEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Composable
fun AnalyzerScreen(app: AppState) {
    val s = app.session
    val scope = rememberCoroutineScope()
    val json = remember { Json { prettyPrint = true; encodeDefaults = true } }
    var exportStatus by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { chooseOpenFile("Select an APK", "apk")?.let { app.openApk(it) } },
                enabled = !s.running,
            ) {
                Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open APK")
            }
            OutlinedButton(onClick = { s.analyze() }, enabled = s.file != null && !s.running) {
                Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Analyze")
            }
            OutlinedButton(
                onClick = {
                    val r = s.report ?: return@OutlinedButton
                    val name = (s.file?.nameWithoutExtension ?: "apk") + "_report.json"
                    val target = chooseSaveFile("Export report as JSON", name) ?: return@OutlinedButton
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            runCatching { target.writeText(json.encodeToString(ApkReport.serializer(), r)) }
                        }
                        exportStatus = res.fold(
                            { "Report saved: ${target.absolutePath}" },
                            { "Export failed: ${it.message}" },
                        )
                    }
                },
                enabled = s.report != null && !s.running,
            ) {
                Icon(Icons.Default.Save, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export JSON")
            }
            Spacer(Modifier.weight(1f))
            s.file?.let { f ->
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        f.name,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        f.parent ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (s.running) {
            LinearProgressIndicator(
                progress = { s.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = Accent,
                trackColor = SurfaceB,
            )
            Text(
                "${(s.progress * 100).toInt()}% · ${s.stage}",
                style = MaterialTheme.typography.labelMedium,
                color = TextDim,
            )
        }
        s.error?.let { ErrorBanner("Analysis failed: $it") }
        if (exportStatus.isNotEmpty()) {
            Text(exportStatus, style = MaterialTheme.typography.labelMedium, color = TextDim)
        }

        val r = s.report
        if (r == null) {
            EmptyAnalyzerState(running = s.running, hasFile = s.file != null) {
                chooseOpenFile("Select an APK", "apk")?.let { app.openApk(it) }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    r.manifest.applicationLabel ?: r.fileName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Pill(r.manifest.packageName.ifBlank { "no package" }, Accent)
                r.manifest.versionName?.let { Pill("v$it", Violet) }
                Pill(humanBytes(r.sizeBytes), Good)
            }
            ScrollableTabRow(
                selectedTabIndex = s.tab,
                containerColor = Color.Transparent,
                contentColor = TextDim,
                edgePadding = 0.dp,
                divider = {},
            ) {
                AnalyzerTab.titles.forEachIndexed { index, title ->
                    Tab(
                        selected = s.tab == index,
                        onClick = { s.tab = index },
                        text = {
                            Text(
                                title,
                                color = if (s.tab == index) Accent else TextDim,
                                fontWeight = if (s.tab == index) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 13.sp,
                            )
                        },
                    )
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                when (s.tab) {
                    AnalyzerTab.OVERVIEW -> OverviewTab(r)
                    AnalyzerTab.MANIFEST -> ManifestTab(r)
                    AnalyzerTab.PERMISSIONS -> PermissionsTab(r, s.permissionQuery) { s.permissionQuery = it }
                    AnalyzerTab.COMPONENTS -> ComponentsTab(r)
                    AnalyzerTab.RESOURCES -> ResourcesTab(r, s.resourceQuery) { s.resourceQuery = it }
                    AnalyzerTab.ASSETS -> AssetsTab(r)
                    AnalyzerTab.SIGNATURES -> SignaturesTab(r)
                    AnalyzerTab.DEX_CLASSES -> DexClassesTab(r, s)
                    AnalyzerTab.RECONSTRUCT -> ReconstructTab(r, s, app)
                }
            }
        }
    }
}

@Composable
private fun EmptyAnalyzerState(running: Boolean, hasFile: Boolean, onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Panel(Modifier.width(600.dp), padding = 28.dp) {
            Text(
                when {
                    running -> "Analyzing APK…"
                    hasFile -> "Ready to analyze"
                    else -> "Open an Android APK"
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            Hint(
                "RECODEX reads the APK statically as data. It never installs or runs the app. " +
                    "It decodes AndroidManifest.xml, resources.arsc, signatures, assets and DEX files."
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onOpen, enabled = !running) {
                Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Choose APK file")
            }
        }
    }
}

// --------------------------------------------------------------------------- Overview
@Composable
private fun OverviewTab(r: ApkReport) {
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Identity")
                KeyValue("File name", r.fileName)
                KeyValue("File size", "${humanBytes(r.sizeBytes)} (${r.sizeBytes} bytes)")
                KeyValue("SHA-256", r.sha256)
                KeyValue("MD5", r.md5)
                KeyValue("Package", r.manifest.packageName.ifBlank { "—" })
                KeyValue("Version name", r.manifest.versionName ?: "—")
                KeyValue("Version code", r.manifest.versionCode?.toString() ?: "—")
                KeyValue(
                    "SDK",
                    "min ${r.manifest.minSdk ?: "?"} · target ${r.manifest.targetSdk ?: "?"} · compile ${r.manifest.compileSdk ?: "?"}",
                )
                KeyValue("App label", r.manifest.applicationLabel ?: "—")
                KeyValue("Main activity", r.manifest.mainActivity ?: "—")
                KeyValue("Debuggable", if (r.manifest.debuggable) "yes" else "no")
            }
        }
        item {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Contents")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("${r.dexFiles.size} DEX files", Accent)
                    Pill("${r.classes.size} classes", Accent)
                    Pill("${r.resources.size} resources", Violet)
                    Pill("${r.assets.size} assets", Violet)
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("${r.permissions.size} permissions", Warn)
                    Pill("${r.nativeLibraries.size} native libs", TextDim)
                    Pill(
                        if (r.signatures.verified) "signature verified" else "signature not verified",
                        if (r.signatures.verified) Good else Warn,
                    )
                    if (r.manifest.exportedComponents.isNotEmpty()) {
                        Pill("${r.manifest.exportedComponents.size} exported components", Warn)
                    }
                }
            }
        }
        item {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Warnings")
                if (r.warnings.isEmpty()) {
                    Hint("No warnings. The parser read every section.")
                } else {
                    r.warnings.forEach { w -> Text("• $w", color = Warn, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

// --------------------------------------------------------------------------- Manifest
@Composable
private fun ManifestTab(r: ApkReport) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 250.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SectionTitle("Manifest details")
            KeyValue("Package", r.manifest.packageName.ifBlank { "—" })
            KeyValue("Application class", r.manifest.applicationClass ?: "—")
            KeyValue("Main activity", r.manifest.mainActivity ?: "—")
            KeyValue("Min SDK", r.manifest.minSdk?.toString() ?: "—")
            KeyValue("Target SDK", r.manifest.targetSdk?.toString() ?: "—")
            KeyValue("Compile SDK", r.manifest.compileSdk?.toString() ?: "—")
            KeyValue("Debuggable", if (r.manifest.debuggable) "yes" else "no")
            KeyValue("Allow backup", r.manifest.allowBackup?.let { if (it) "yes" else "no" } ?: "—")
            KeyValue(
                "Cleartext traffic",
                r.manifest.usesCleartextTraffic?.let { if (it) "allowed" else "blocked" } ?: "—",
            )
            KeyValue(
                "Exported components",
                if (r.manifest.exportedComponents.isEmpty()) "none" else r.manifest.exportedComponents.joinToString("\n"),
            )
            if (r.manifest.usesFeatures.isNotEmpty()) {
                KeyValue("Uses features", r.manifest.usesFeatures.joinToString("\n"))
            }
            if (r.manifest.usesLibraries.isNotEmpty()) {
                KeyValue("Uses libraries", r.manifest.usesLibraries.joinToString("\n"))
            }
            if (r.manifest.nativeLibraries.isNotEmpty()) {
                KeyValue("Native libraries", r.manifest.nativeLibraries.joinToString("\n"))
            }
        }
        SectionTitle("Decoded AndroidManifest.xml")
        MonoCode(r.manifestXml, Modifier.fillMaxWidth().weight(1f))
    }
}

// --------------------------------------------------------------------------- Permissions
@Composable
private fun PermissionsTab(r: ApkReport, query: String, onQuery: (String) -> Unit) {
    val filtered = remember(r.permissions, query) {
        if (query.isBlank()) r.permissions
        else r.permissions.filter {
            it.name.contains(query, ignoreCase = true) || it.group.contains(query, ignoreCase = true)
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            label = { Text("Filter permissions") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "${filtered.size} of ${r.permissions.size} permissions",
            style = MaterialTheme.typography.labelMedium,
            color = TextDim,
        )
        if (filtered.isEmpty()) {
            Hint(if (r.permissions.isEmpty()) "This APK declares no uses-permission entries." else "No permissions match the filter.")
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered) { p ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceA,
                        border = BorderStroke(1.dp, BorderColor),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontFamily = Mono, style = MaterialTheme.typography.bodySmall)
                                if (p.group.isNotEmpty()) {
                                    Text("group: ${p.group}", style = MaterialTheme.typography.labelSmall, color = TextDim)
                                }
                            }
                            p.maxSdkVersion?.let { Pill("maxSdk $it", TextDim) }
                            if (p.dangerous) Pill("dangerous", Bad) else Pill("normal", Good)
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}

// --------------------------------------------------------------------------- Components
@Composable
private fun ComponentsTab(r: ApkReport) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { ComponentGroup("Activities", r.manifest.activities) }
        item { ComponentGroup("Services", r.manifest.services) }
        item { ComponentGroup("Broadcast receivers", r.manifest.receivers) }
        item { ComponentGroup("Content providers", r.manifest.providers) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ComponentGroup(title: String, list: List<ComponentInfo>) {
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(title)
            Pill("${list.size}", Accent)
        }
        if (list.isEmpty()) {
            Hint("None declared in the manifest.")
        } else {
            list.take(200).forEach { c ->
                Row(
                    Modifier.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        c.name,
                        fontFamily = Mono,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (c.mainLauncher) Pill("MAIN / LAUNCHER", Good)
                    if (c.exported == true) Pill("exported", Warn)
                }
            }
            if (list.size > 200) {
                Hint("…and ${list.size - 200} more. Export JSON for the full list.")
            }
        }
    }
}

// --------------------------------------------------------------------------- Resources
@Composable
private fun ResourcesTab(r: ApkReport, query: String, onQuery: (String) -> Unit) {
    val filtered = remember(r.resources, query) {
        if (query.isBlank()) r.resources
        else r.resources.filter {
            it.type.contains(query, ignoreCase = true) ||
                it.name.contains(query, ignoreCase = true) ||
                it.value.contains(query, ignoreCase = true) ||
                formatHex(it.id).contains(query, ignoreCase = true)
        }
    }
    val shown = filtered.take(3000)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            label = { Text("Filter by type, name, value or resource id") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Showing ${shown.size} of ${filtered.size} matching entries · ${r.resources.size} resources parsed from resources.arsc",
            style = MaterialTheme.typography.labelMedium,
            color = TextDim,
        )
        if (shown.isEmpty()) {
            Hint(if (r.resources.isEmpty()) "This APK has no parsed resources." else "No resources match the filter.")
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown) { res ->
                    ResourceRow(res)
                    HorizontalDivider(color = BorderColor.copy(alpha = 0.5f))
                }
            }
        }
    }
}

@Composable
private fun ResourceRow(res: ResourceEntry) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(formatHex(res.id), fontFamily = Mono, style = MaterialTheme.typography.bodySmall, color = Accent)
            Text("${res.type}/${res.name}", fontFamily = Mono, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            if (res.isReference) Pill("reference", Violet)
            if (res.isComplex) Pill("complex", Warn)
        }
        if (res.value.isNotEmpty()) {
            Text(res.value, style = MaterialTheme.typography.bodySmall, color = TextDim)
        }
    }
}

// --------------------------------------------------------------------------- Assets
@Composable
private fun AssetsTab(r: ApkReport) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Native libraries (${r.nativeLibraries.size})")
                if (r.nativeLibraries.isEmpty()) {
                    Hint("No lib/*.so files in this APK.")
                } else {
                    r.nativeLibraries.forEach { lib ->
                        Text("• $lib", fontFamily = Mono, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item { SectionTitle("Assets (${r.assets.size})") }
        if (r.assets.isEmpty()) {
            item { Hint("No assets/ entries in this APK.") }
        } else {
            items(r.assets) { asset ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(asset.path, fontFamily = Mono, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Text(humanBytes(asset.sizeBytes), style = MaterialTheme.typography.labelSmall, color = TextDim)
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

// --------------------------------------------------------------------------- Signatures
@Composable
private fun SignaturesTab(r: ApkReport) {
    val sig = r.signatures
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("Signature verification")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Pill(if (sig.verified) "verified" else "not verified", if (sig.verified) Good else Warn)
                    if (sig.schemes.isEmpty()) Pill("no schemes detected", TextDim)
                    else sig.schemes.forEach { Pill(it, Accent) }
                }
                sig.notes.forEach { n -> Text("• $n", style = MaterialTheme.typography.bodySmall, color = TextDim) }
            }
        }
        item { CertGroup("v1 (JAR) certificates", sig.v1Certificates) }
        item { CertGroup("v2 (APK Signature Scheme v2) certificates", sig.v2Certificates) }
        item { CertGroup("v3 (APK Signature Scheme v3) certificates", sig.v3Certificates) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun CertGroup(title: String, certs: List<CertInfo>) {
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(title)
            Pill("${certs.size}", Accent)
        }
        if (certs.isEmpty()) {
            Hint("No certificates in this scheme.")
        } else {
            certs.forEachIndexed { index, cert ->
                if (index > 0) HorizontalDivider(color = BorderColor.copy(alpha = 0.5f), modifier = Modifier.padding(vertical = 6.dp))
                KeyValue("Subject", cert.subject)
                KeyValue("Issuer", cert.issuer)
                KeyValue("SHA-256", cert.sha256)
                KeyValue("Serial", cert.serial)
                KeyValue("Valid from", cert.notBefore)
                KeyValue("Valid until", cert.notAfter)
            }
        }
    }
}

// --------------------------------------------------------------------------- DEX and classes
@Composable
private fun DexClassesTab(r: ApkReport, s: ApkSession) {
    val filtered = remember(r.classes, s.classQuery) {
        if (s.classQuery.isBlank()) r.classes
        else r.classes.filter {
            it.className.contains(s.classQuery, ignoreCase = true) ||
                it.descriptor.contains(s.classQuery, ignoreCase = true) ||
                it.dexName.contains(s.classQuery, ignoreCase = true)
        }
    }
    val shown = filtered.take(2000)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Panel(Modifier.fillMaxWidth()) {
                SectionTitle("DEX files (${r.dexFiles.size})")
                if (r.dexFiles.isEmpty()) {
                    Hint("No classes*.dex files were found in this APK.")
                } else {
                    r.dexFiles.forEach { dex ->
                        Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(dex.name, fontFamily = Mono, style = MaterialTheme.typography.bodySmall, color = Accent, modifier = Modifier.width(130.dp))
                            Text(
                                "v${dex.version} · ${dex.classCount} classes · ${dex.methodCount} methods · ${dex.fieldCount} fields · ${dex.stringCount} strings · ${humanBytes(dex.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextDim,
                            )
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = s.classQuery,
                onValueChange = { s.classQuery = it },
                label = { Text("Search class name, descriptor or DEX file") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Text(
                "${filtered.size} of ${r.classes.size} classes · click a class to open it in Reconstruct",
                style = MaterialTheme.typography.labelMedium,
                color = TextDim,
            )
        }
        if (shown.isEmpty()) {
            item { Hint(if (r.classes.isEmpty()) "No classes were listed." else "No classes match '${s.classQuery}'.") }
        } else {
            items(shown) { cls ->
                val selected = s.selectedClass?.let { it.dexName == cls.dexName && it.descriptor == cls.descriptor } == true
                ClassRow(cls, selected) { s.selectClass(cls) }
            }
            if (filtered.size > shown.size) {
                item { Hint("Showing the first ${shown.size} of ${filtered.size} matches. Type in the search to narrow the list.") }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

// --------------------------------------------------------------------------- Reconstruct
@Composable
private fun ReconstructTab(r: ApkReport, s: ApkSession, app: AppState) {
    val filtered = remember(r.classes, s.classQuery) {
        if (s.classQuery.isBlank()) r.classes
        else r.classes.filter {
            it.className.contains(s.classQuery, ignoreCase = true) ||
                it.descriptor.contains(s.classQuery, ignoreCase = true) ||
                it.dexName.contains(s.classQuery, ignoreCase = true)
        }
    }
    val shown = filtered.take(3000)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            modifier = Modifier.width(380.dp).fillMaxHeight(),
            shape = RoundedCornerShape(14.dp),
            color = SurfaceA,
            border = BorderStroke(1.dp, BorderColor),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = s.classQuery,
                    onValueChange = { s.classQuery = it },
                    label = { Text("Search classes") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "${filtered.size} of ${r.classes.size} classes",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextDim,
                )
                if (shown.isEmpty()) {
                    Hint(if (r.classes.isEmpty()) "This APK has no listed classes." else "No classes match '${s.classQuery}'.")
                } else {
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(shown) { cls ->
                            val selected = s.selectedClass?.let { it.dexName == cls.dexName && it.descriptor == cls.descriptor } == true
                            ClassRow(cls, selected) { s.selectClass(cls) }
                        }
                        if (filtered.size > shown.size) {
                            item { Hint("Showing the first ${shown.size} matches. Narrow the search to see others.") }
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            shape = RoundedCornerShape(14.dp),
            color = SurfaceA,
            border = BorderStroke(1.dp, BorderColor),
        ) {
            Column(Modifier.fillMaxSize()) {
                val cls = s.selectedClass
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            cls?.className ?: "Reconstructed source",
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = Mono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            cls?.let { "${it.dexName} · ${it.descriptor}" } ?: "Select a class on the left",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextDim,
                            fontFamily = Mono,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (cls != null) {
                        SourceMode.entries.forEach { mode ->
                            FilterChip(
                                selected = s.sourceMode == mode,
                                onClick = { s.changeSourceMode(mode) },
                                label = { Text(mode.label, fontSize = 12.sp) },
                            )
                        }
                        IconButton(
                            onClick = { copyToClipboard(s.sourceText) },
                            enabled = s.sourceText.isNotEmpty(),
                        ) { Icon(Icons.Default.ContentCopy, contentDescription = "Copy source") }
                        IconButton(
                            onClick = {
                                app.openInEditor(editorFileName(cls, s.sourceMode), s.sourceText, s.sourceMeta)
                            },
                            enabled = s.sourceText.isNotEmpty(),
                        ) { Icon(Icons.Default.Edit, contentDescription = "Open in editor") }
                    }
                }
                if (s.sourceMeta.isNotEmpty()) {
                    Text(
                        s.sourceMeta,
                        modifier = Modifier.padding(horizontal = 14.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextDim,
                    )
                }
                s.sourceWarning?.let { warning ->
                    Text(
                        "Reconstruction warning: $warning",
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Warn,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp)) {
                    when {
                        cls == null -> Hint(
                            "Pick a class on the left to reconstruct its Java source with the embedded JADX engine, " +
                                "read its Smali disassembly or list its signatures."
                        )
                        s.sourceLoading -> Row(
                            Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Accent)
                            Text(
                                if (s.sourceMode == SourceMode.Java) "Reconstructing Java with JADX…"
                                else "Disassembling DEX with the RECODEX engine…",
                                color = TextDim,
                            )
                        }
                        s.sourceError != null -> Column {
                            ErrorBanner("Could not generate source: ${s.sourceError}")
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { s.loadSource() }) { Text("Try again") }
                        }
                        else -> MonoCode(s.sourceText, Modifier.fillMaxSize())
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (cls != null && !s.sourceLoading && s.sourceMode == SourceMode.Java && s.sourceMethods.isNotEmpty()) {
                        Text(
                            "JADX reports ${s.sourceMethods.size} methods in this class",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextDim,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Reconstruction is best-effort and is not the original source.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextDim,
                    )
                }
            }
        }
    }
}

@Composable
private fun ClassRow(cls: ClassRef, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                cls.className,
                fontFamily = Mono,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) Accent else TextPrimaryC,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${cls.dexName} · ${cls.descriptor}",
                fontFamily = Mono,
                style = MaterialTheme.typography.labelSmall,
                color = TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) Pill("open", Accent)
    }
}

private fun editorFileName(cls: ClassRef, mode: SourceMode): String {
    val simple = cls.className.substringAfterLast('.').replace('$', '_')
    return when (mode) {
        SourceMode.Java -> "$simple.java"
        SourceMode.Smali -> "$simple.smali"
        SourceMode.Signatures -> "$simple.signatures.txt"
    }
}
