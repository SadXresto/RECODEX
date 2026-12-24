package com.recodex.studio.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recodex.studio.data.CodeFileEntity
import com.recodex.studio.data.TranslationEntity
import com.recodex.studio.core.translate.SourceLanguage
import com.recodex.studio.core.translate.TranslationEngine
import com.recodex.studio.core.translate.TranslationResult
import com.recodex.studio.ui.BannerTone
import com.recodex.studio.ui.BulletList
import com.recodex.studio.ui.CodeBlock
import com.recodex.studio.ui.MetaChip
import com.recodex.studio.ui.NoticeBanner
import com.recodex.studio.ui.Picker
import com.recodex.studio.ui.ScreenHeader
import com.recodex.studio.ui.SectionCard
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.formatTimestamp
import com.recodex.studio.ui.rememberTextExporter
import com.recodex.studio.ui.theme.CodeTextStyle
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.ErrorRed
import com.recodex.studio.ui.theme.OutlineNavy
import com.recodex.studio.ui.theme.TextMuted
import com.recodex.studio.ui.theme.TextPrimary
import com.recodex.studio.ui.theme.TextSecondary
import com.recodex.studio.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SAMPLE_KOTLIN = """
fun sumEven(numbers: List<Int>): Int {
    var total = 0
    for (n in numbers) {
        if (n % 2 == 0) {
            total += n
        }
    }
    return total
}

fun countdown(start: Int) {
    for (i in start downTo 1) {
        println(i)
    }
    println("done")
}
""".trimStart()

@Composable
fun TranslatorScreen(vm: WorkspaceViewModel, onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val exporter = rememberTextExporter(vm)
    val translations by vm.translations.collectAsStateWithLifecycle()
    val busy by vm.busyLabel.collectAsStateWithLifecycle()

    val languages = SourceLanguage.values().toList()
    var source by remember { mutableStateOf(SAMPLE_KOTLIN) }
    var sourceName by remember { mutableStateOf("sample.kt") }
    var sourceChoice by remember { mutableStateOf(0) } // 0 = Auto-detect, n = languages[n - 1]
    var targetChoice by remember { mutableStateOf(SourceLanguage.PYTHON.ordinal) }
    var result by remember { mutableStateOf<TranslationResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var translating by remember { mutableStateOf(false) }

    val sourceOptions = remember { listOf("Auto-detect") + languages.map { it.label } }
    val targetOptions = remember { languages.map { it.label } }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = vm.importSourceText(uri)
                if (imported != null) {
                    source = imported.text
                    sourceName = imported.displayName
                    sourceChoice = 0
                    result = null
                    error = null
                    val detected = TranslationEngine.detectLanguage(imported.text, imported.displayName)
                    if (detected != null) {
                        vm.postMessage("Imported ${imported.displayName} · detected ${detected.label}.")
                        if (targetChoice == detected.ordinal) targetChoice = (detected.ordinal + 1) % languages.size
                    } else {
                        vm.postMessage("Imported ${imported.displayName}. Could not detect the language automatically; choose it manually.")
                    }
                }
            }
        }
    }

    fun runTranslation() {
        if (translating) return
        if (source.isBlank()) {
            error = "Enter, paste or import source code first."
            result = null
            return
        }
        if (source.length > TranslationEngine.MAX_SOURCE_CHARS) {
            error = "Source is too large (${source.length} characters). The limit is ${TranslationEngine.MAX_SOURCE_CHARS} characters; split the file into smaller parts."
            result = null
            return
        }
        val manual = if (sourceChoice == 0) null else languages[sourceChoice - 1]
        val target = languages[targetChoice]
        translating = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.Default) {
                runCatching { TranslationEngine.translate(source, target, manual, sourceName) }
            }
            translating = false
            outcome.fold(
                onSuccess = { result = it; error = null },
                onFailure = { error = it.message ?: "Translation failed."; result = null },
            )
        }
    }

    fun outputName(res: TranslationResult): String {
        val base = sourceName.substringBeforeLast('.', "").ifBlank { "translated" }
        return "$base.${TranslationEngine.extensionFor(res.target)}"
    }

    fun notesText(res: TranslationResult): String = buildString {
        if (res.unsupported.isNotEmpty()) {
            append("UNSUPPORTED (not translated):\n")
            res.unsupported.forEach { append("- ").append(it).append('\n') }
        }
        if (res.notes.isNotEmpty()) {
            append("NOTES:\n")
            res.notes.forEach { append("- ").append(it).append('\n') }
        }
    }.ifBlank { "No review notes." }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Code Translator", "Kotlin · Java · C++ · Python · JavaScript subset translator")
        NoticeBanner(
            "RECODEX translates a documented subset and lists unsupported features instead of guessing. Output is never compiled or executed here, so never assume it is correct without building and testing it with the target toolchain.",
            BannerTone.INFO,
        )
        if (busy != null) NoticeBanner(busy!!, BannerTone.INFO)

        SectionCard(title = "Source", subtitle = "Limit ${TranslationEngine.MAX_SOURCE_CHARS} characters · ${source.length} characters") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Picker("Source", sourceOptions, sourceChoice, { sourceChoice = it }, Modifier.weight(1f))
                Picker("Target", targetOptions, targetChoice, { targetChoice = it }, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = source,
                onValueChange = { source = it; if (result != null) result = null; if (error != null) error = null },
                label = { Text("Source code ($sourceName)") },
                textStyle = CodeTextStyle,
                modifier = Modifier.fillMaxWidth().height(240.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { runTranslation() }, enabled = !translating) {
                    if (translating) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (translating) "Translating…" else "Translate")
                }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, enabled = !translating) { Text("Import file") }
                OutlinedButton(onClick = {
                    source = SAMPLE_KOTLIN
                    sourceName = "sample.kt"
                    sourceChoice = 0
                    targetChoice = SourceLanguage.PYTHON.ordinal
                    result = null
                    error = null
                }, enabled = !translating) { Text("Sample") }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Import accepts .kt .kts .java .cpp .cc .cxx .h .hpp .py .js .mjs up to 2 MB. Imported files are copied to app-private storage only.",
                style = MaterialTheme.typography.labelSmall, color = TextMuted,
            )
        }

        if (error != null) {
            NoticeBanner(error!!, BannerTone.ERROR)
        }

        result?.let { res ->
            val editable = res.unsupported.isEmpty()
            SectionCard(
                title = "Translated output · ${res.sourceLanguage.label} → ${res.target.label}",
                subtitle = "Detected automatically: ${if (res.detectedAutomatically) "yes" else "no (manual source language)"}",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MetaChip("UNVERIFIED OUTPUT", if (editable) Cyan else WarningAmber)
                    MetaChip("NOT COMPILED OR EXECUTED", WarningAmber)
                }
                Spacer(Modifier.height(10.dp))
                if (res.unsupported.isNotEmpty()) {
                    NoticeBanner(
                        "${res.unsupported.size} unsupported feature(s) were skipped and NOT translated. Treat this output as incomplete and review every item.",
                        BannerTone.WARN,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                if (res.notes.isNotEmpty()) {
                    NoticeBanner("${res.notes.size} note(s) for manual review (type mappings, operator differences, dropped defaults).", BannerTone.INFO)
                    Spacer(Modifier.height(8.dp))
                }
                if (res.unsupported.isEmpty() && res.notes.isEmpty()) {
                    NoticeBanner("No unsupported features or review notes were reported for this subset. Compile and test before relying on it.", BannerTone.SUCCESS)
                    Spacer(Modifier.height(8.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        clipboard.setText(AnnotatedString(res.code))
                        vm.postMessage("Translated code copied to the clipboard.")
                    }, modifier = Modifier.weight(1f)) { Text("Copy", maxLines = 1) }
                    OutlinedButton(onClick = { exporter.export(outputName(res), res.code) }, modifier = Modifier.weight(1f)) { Text("Export", maxLines = 1) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            vm.repo.db.translationDao().insert(
                                TranslationEntity(
                                    projectId = null,
                                    title = "${sourceName.ifBlank { "Snippet" }} → ${res.target.label}",
                                    sourceLang = res.sourceLanguage.id,
                                    targetLang = res.target.id,
                                    sourceCode = source,
                                    translatedCode = res.code,
                                    notes = notesText(res),
                                )
                            )
                            vm.refreshStorage()
                            vm.postMessage("Translation saved to history.")
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Save history", maxLines = 1) }
                    OutlinedButton(onClick = {
                        scope.launch {
                            val file = CodeFileEntity(
                                projectId = null,
                                name = outputName(res),
                                language = res.target.id,
                                content = res.code,
                                isOriginal = false,
                                origin = "Translation ${res.sourceLanguage.label} → ${res.target.label} · unverified",
                            )
                            val id = vm.repo.saveCodeFile(file)
                            vm.focusCodeFile(id)
                            onNavigate("editor")
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Open in Editor", maxLines = 1) }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    source = res.code
                    sourceName = outputName(res)
                    sourceChoice = res.target.ordinal + 1
                    targetChoice = res.sourceLanguage.ordinal
                    result = null
                    error = null
                    vm.postMessage("Translated output is now the source. Choose a target and translate again.")
                }, modifier = Modifier.fillMaxWidth()) { Text("Use output as source (reverse direction)") }
                Spacer(Modifier.height(10.dp))
                Text("Output file: ${outputName(res)}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Spacer(Modifier.height(6.dp))
                CodeBlock(res.code)
                if (res.unsupported.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Unsupported features (not translated)", style = MaterialTheme.typography.titleSmall, color = WarningAmber)
                    Spacer(Modifier.height(4.dp))
                    BulletList(res.unsupported, color = MaterialTheme.colorScheme.onSurface)
                }
                if (res.notes.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text("Review notes", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    Spacer(Modifier.height(4.dp))
                    BulletList(res.notes, color = TextSecondary)
                }
            }
        }

        SectionCard(title = "Supported subset", subtitle = "What the translator understands today") {
            BulletList(TranslationEngine.SUPPORTED_FEATURES, color = TextSecondary)
            Spacer(Modifier.height(10.dp))
            Text("Known limitations", style = MaterialTheme.typography.titleSmall, color = WarningAmber)
            Spacer(Modifier.height(4.dp))
            BulletList(TranslationEngine.KNOWN_LIMITATIONS, color = TextSecondary)
        }

        SectionCard(title = "Translation history", subtitle = "${translations.size} saved on this device") {
            if (translations.isEmpty()) {
                Text("No saved translations. Use 'Save history' after translating to keep the source, output and review notes.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                translations.take(8).forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 6.dp))
                    Column(Modifier.fillMaxWidth()) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                        Text(
                            "${item.sourceLang} → ${item.targetLang} · ${formatTimestamp(item.createdAt)} · ${item.sourceCode.length} chars in / ${item.translatedCode.length} chars out",
                            style = MaterialTheme.typography.labelSmall, color = TextMuted,
                        )
                        if (item.notes.isNotBlank() && item.notes != "No review notes.") {
                            Spacer(Modifier.height(3.dp))
                            Text(item.notes.lineSequence().take(3).joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = WarningAmber, maxLines = 2)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                val src = languages.firstOrNull { it.id == item.sourceLang }
                                val dst = languages.firstOrNull { it.id == item.targetLang }
                                if (src != null && dst != null) {
                                    source = item.sourceCode
                                    sourceName = "history_${item.id}.${TranslationEngine.extensionFor(src)}"
                                    sourceChoice = src.ordinal + 1
                                    targetChoice = dst.ordinal
                                    result = TranslationResult(
                                        sourceLanguage = src,
                                        target = dst,
                                        code = item.translatedCode,
                                        notes = emptyList(),
                                        unsupported = emptyList(),
                                        detectedAutomatically = false,
                                    )
                                    error = null
                                    vm.postMessage("Saved translation loaded. Re-run Translate to refresh review notes.")
                                }
                            }) { Text("Load") }
                            TextButton(onClick = { vm.deleteTranslation(item) }) { Text("Delete", color = ErrorRed) }
                        }
                    }
                }
                if (translations.size > 8) {
                    Text("Showing the 8 most recent of ${translations.size}.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
