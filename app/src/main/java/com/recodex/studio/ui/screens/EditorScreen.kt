package com.recodex.studio.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recodex.studio.data.CodeFileEntity
import com.recodex.studio.ui.BannerTone
import com.recodex.studio.ui.CodeBlock
import com.recodex.studio.ui.EmptyState
import com.recodex.studio.ui.MetaChip
import com.recodex.studio.ui.NoticeBanner
import com.recodex.studio.ui.Picker
import com.recodex.studio.ui.ScreenHeader
import com.recodex.studio.ui.SectionCard
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.formatTimestamp
import com.recodex.studio.ui.rememberTextExporter
import com.recodex.studio.ui.theme.CodeBackground
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.ElectricBlue
import com.recodex.studio.ui.theme.ElectricBlueSoft
import com.recodex.studio.ui.theme.ErrorRed
import com.recodex.studio.ui.theme.JetBrainsMono
import com.recodex.studio.ui.theme.NavyCard
import com.recodex.studio.ui.theme.NavyElevated
import com.recodex.studio.ui.theme.OutlineNavy
import com.recodex.studio.ui.theme.SuccessGreen
import com.recodex.studio.ui.theme.TextMuted
import com.recodex.studio.ui.theme.TextPrimary
import com.recodex.studio.ui.theme.TextSecondary
import com.recodex.studio.ui.theme.WarningAmber
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class EditorLanguage(val id: String, val label: String, val ext: String)

private val editorLanguages = listOf(
    EditorLanguage("kotlin", "Kotlin", "kt"),
    EditorLanguage("java", "Java", "java"),
    EditorLanguage("cpp", "C++", "cpp"),
    EditorLanguage("python", "Python", "py"),
    EditorLanguage("javascript", "JavaScript", "js"),
    EditorLanguage("go", "Go", "go"),
    EditorLanguage("csharp", "C#", "cs"),
    EditorLanguage("typescript", "TypeScript", "ts"),
    EditorLanguage("proto", "Proto", "proto"),
    EditorLanguage("smali", "Smali", "smali"),
    EditorLanguage("plain", "Plain text", "txt"),
)

private fun languageById(id: String): EditorLanguage? = editorLanguages.firstOrNull { it.id == id }

private data class EditorTab(
    val key: Long,
    val fileId: Long?,
    val projectId: Long?,
    val name: String,
    val language: String,
    val content: String,
    val isOriginal: Boolean,
    val origin: String,
    val dirty: Boolean,
)

private data class FoldRange(val start: Int, val end: Int)

private val EditorCodeStyle = TextStyle(
    fontFamily = JetBrainsMono,
    fontSize = 13.sp,
    lineHeight = 21.sp,
    letterSpacing = 0.sp,
    color = TextPrimary,
)

private const val APPROX_CHAR_DP = 7.9f

/** Finds brace-delimited blocks (C-like languages) and indented colon blocks (Python). */
private fun computeFoldRanges(lines: List<String>, language: String): List<FoldRange> {
    val out = mutableListOf<FoldRange>()
    if (language == "python") {
        for (i in lines.indices) {
            val raw = lines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || !trimmed.endsWith(":")) continue
            val baseIndent = raw.takeWhile { it == ' ' || it == '\t' }.length
            var j = i + 1
            var last = i
            while (j < lines.size) {
                val line = lines[j]
                if (line.isBlank()) { j++; continue }
                val ind = line.takeWhile { it == ' ' || it == '\t' }.length
                if (ind <= baseIndent) break
                last = j
                j++
            }
            if (last > i) out += FoldRange(i, last)
        }
        return out
    }
    for (i in lines.indices) {
        val line = lines[i]
        var depth = 0
        var opened = false
        var quote: Char? = null
        var k = 0
        while (k < line.length) {
            val c = line[k]
            if (quote != null) {
                if (c == '\\') k += 2 else { if (c == quote) quote = null; k++ }
                continue
            }
            when {
                c == '"' || c == '\'' -> { quote = c; k++ }
                c == '/' && k + 1 < line.length && line[k + 1] == '/' -> break
                c == '{' -> { depth++; opened = true; k++ }
                c == '}' -> { depth--; k++ }
                else -> k++
            }
        }
        if (!opened || depth <= 0) continue
        var totalDepth = depth
        var end = -1
        var j = i + 1
        while (j < lines.size) {
            val l = lines[j]
            var q: Char? = null
            var m = 0
            while (m < l.length) {
                val c = l[m]
                if (q != null) {
                    if (c == '\\') m += 2 else { if (c == q) q = null; m++ }
                    continue
                }
                when {
                    c == '"' || c == '\'' -> { q = c; m++ }
                    c == '/' && m + 1 < l.length && l[m + 1] == '/' -> break
                    c == '{' -> { totalDepth++; m++ }
                    c == '}' -> { totalDepth--; m++ }
                    else -> m++
                }
            }
            if (totalDepth <= 0) { end = j; break }
            j++
        }
        if (end > i) out += FoldRange(i, end)
    }
    return out
}

private fun findMatches(text: String, query: String): List<IntRange> {
    if (query.isEmpty()) return emptyList()
    val out = mutableListOf<IntRange>()
    var index = text.indexOf(query, 0, ignoreCase = true)
    while (index >= 0) {
        out += index until (index + query.length)
        index = text.indexOf(query, index + query.length.coerceAtLeast(1), ignoreCase = true)
    }
    return out
}

@Composable
fun EditorScreen(vm: WorkspaceViewModel) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val exporter = rememberTextExporter(vm)
    val files by vm.codeFiles.collectAsStateWithLifecycle()
    val focusedFileId by vm.focusedCodeFileId.collectAsStateWithLifecycle()
    val density = LocalDensity.current

    val tabs = remember { mutableStateListOf<EditorTab>() }
    var activeKey by remember { mutableStateOf<Long?>(null) }
    var nextLocalKey by remember { mutableStateOf(-1L) }
    val foldedByTab = remember { mutableStateMapOf<Long, Set<Int>>() }
    var showSaved by remember { mutableStateOf(false) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var currentMatch by remember { mutableStateOf<IntRange?>(null) }
    var matchInfo by remember { mutableStateOf<String?>(null) }
    var fieldValue by remember { mutableStateOf(TextFieldValue("")) }
    var closeCandidate by remember { mutableStateOf<EditorTab?>(null) }
    val editorVScroll = rememberScrollState()

    fun updateTab(key: Long, transform: (EditorTab) -> EditorTab) {
        val index = tabs.indexOfFirst { it.key == key }
        if (index >= 0) tabs[index] = transform(tabs[index])
    }

    fun openFile(f: CodeFileEntity) {
        val existing = tabs.firstOrNull { it.fileId == f.id }
        if (existing != null) {
            activeKey = existing.key
            showSaved = false
            return
        }
        val key = nextLocalKey
        nextLocalKey -= 1
        tabs += EditorTab(
            key = key,
            fileId = f.id,
            projectId = f.projectId,
            name = f.name,
            language = f.language,
            content = f.content,
            isOriginal = f.isOriginal,
            origin = f.origin,
            dirty = false,
        )
        activeKey = key
        showSaved = false
    }

    fun newFile() {
        val key = nextLocalKey
        nextLocalKey -= 1
        val lang = editorLanguages.first()
        tabs += EditorTab(
            key = key,
            fileId = null,
            projectId = null,
            name = "untitled.${lang.ext}",
            language = lang.id,
            content = "",
            isOriginal = false,
            origin = "New document",
            dirty = false,
        )
        activeKey = key
        showSaved = false
    }

    fun doClose(tab: EditorTab) {
        val index = tabs.indexOfFirst { it.key == tab.key }
        if (index < 0) return
        tabs.removeAt(index)
        foldedByTab.remove(tab.key)
        if (activeKey == tab.key) activeKey = tabs.getOrNull(index.coerceAtMost(tabs.lastIndex))?.key
    }

    fun closeTab(tab: EditorTab) {
        if (tab.dirty && !tab.isOriginal) closeCandidate = tab else doClose(tab)
    }

    fun saveTab(tab: EditorTab) {
        if (tab.isOriginal) {
            vm.postMessage("This document is an original/reconstructed source and is read-only. Use Duplicate to edit.")
            return
        }
        scope.launch {
            val now = System.currentTimeMillis()
            val entity = CodeFileEntity(
                id = tab.fileId ?: 0L,
                projectId = tab.projectId,
                name = tab.name,
                language = tab.language,
                content = tab.content,
                isOriginal = false,
                origin = tab.origin.ifBlank { "Edited document" },
                createdAt = now,
                updatedAt = now,
            )
            val id = vm.repo.saveCodeFile(entity)
            updateTab(tab.key) { it.copy(fileId = id, dirty = false) }
            vm.refreshStorage()
            vm.postMessage("Saved ${tab.name}.")
        }
    }

    fun duplicateTab(tab: EditorTab) {
        scope.launch {
            val base = tab.name.substringBeforeLast('.', tab.name)
            val ext = tab.name.substringAfterLast('.', "").ifBlank { languageById(tab.language)?.ext ?: "txt" }
            val newName = "${base}_edit.$ext"
            val entity = CodeFileEntity(
                projectId = tab.projectId,
                name = newName,
                language = tab.language,
                content = tab.content,
                isOriginal = false,
                origin = "Editable copy of ${tab.name} · source: ${tab.origin}",
            )
            val id = vm.repo.saveCodeFile(entity)
            vm.refreshStorage()
            val key = nextLocalKey
            nextLocalKey -= 1
            tabs += EditorTab(
                key = key,
                fileId = id,
                projectId = tab.projectId,
                name = newName,
                language = tab.language,
                content = tab.content,
                isOriginal = false,
                origin = entity.origin,
                dirty = false,
            )
            activeKey = key
            vm.postMessage("Created editable copy '$newName'. The original stays read-only.")
        }
    }

    fun toggleFold(tabKey: Long, startLine: Int) {
        val current = foldedByTab[tabKey] ?: emptySet()
        foldedByTab[tabKey] = if (startLine in current) current - startLine else current + startLine
        currentMatch = null
    }

    LaunchedEffect(focusedFileId, files) {
        val id = focusedFileId
        if (id != null) {
            val f = files.firstOrNull { it.id == id }
            if (f != null) {
                openFile(f)
                vm.clearFocusedCodeFile()
            }
        }
    }

    LaunchedEffect(Unit) {
        showSaved = tabs.isEmpty()
    }

    val active = tabs.firstOrNull { it.key == activeKey } ?: tabs.firstOrNull()
    LaunchedEffect(active?.key) {
        val a = active
        fieldValue = TextFieldValue(a?.content ?: "", selection = TextRange((a?.content ?: "").length))
        currentMatch = null
        matchInfo = null
        editorVScroll.scrollTo(0)
    }

    fun findNext() {
        val tab = active ?: return
        val q = findQuery
        if (q.isEmpty()) { matchInfo = "Enter text to find."; return }
        val matches = findMatches(tab.content, q)
        if (matches.isEmpty()) { matchInfo = "No matches for '${q}'."; currentMatch = null; return }
        val startPos = currentMatch?.last?.plus(1) ?: 0
        var nextIndex = matches.indexOfFirst { it.first >= startPos }
        if (nextIndex < 0) nextIndex = 0
        val m = matches[nextIndex]
        currentMatch = m
        val readOnlyView = tab.isOriginal || (foldedByTab[tab.key]?.isNotEmpty() == true)
        if (!readOnlyView) {
            fieldValue = fieldValue.copy(text = tab.content, selection = TextRange(m.first, m.last + 1))
        }
        matchInfo = "Match ${nextIndex + 1} of ${matches.size}"
        val line = tab.content.substring(0, m.first.coerceIn(0, tab.content.length)).count { it == '\n' }
        val targetY = with(density) { (line * 21f * density.fontScale).dp.roundToPx() }
        scope.launch {
            runCatching { editorVScroll.animateScrollTo(targetY.coerceAtMost(editorVScroll.maxValue)) }
        }
    }

    fun replaceCurrent() {
        val tab = active ?: return
        if (tab.isOriginal || (foldedByTab[tab.key]?.isNotEmpty() == true)) {
            vm.postMessage("Read-only view: duplicate this document (or Unfold all) before replacing text.")
            return
        }
        val q = findQuery
        val m = currentMatch
        if (q.isEmpty() || m == null || m.last >= tab.content.length || !tab.content.substring(m.first, m.last + 1).equals(q, ignoreCase = true)) {
            vm.postMessage("No active match. Use Find next first, then Replace.")
            return
        }
        val newText = tab.content.replaceRange(m.first, m.last + 1, replaceQuery)
        val cursor = (m.first + replaceQuery.length).coerceAtMost(newText.length)
        fieldValue = TextFieldValue(newText, selection = TextRange(cursor))
        updateTab(tab.key) { it.copy(content = newText, dirty = true) }
        currentMatch = null
        matchInfo = "Replaced 1 match."
    }

    fun replaceAll() {
        val tab = active ?: return
        if (tab.isOriginal || (foldedByTab[tab.key]?.isNotEmpty() == true)) {
            vm.postMessage("Read-only view: duplicate this document (or Unfold all) before replacing text.")
            return
        }
        val q = findQuery
        if (q.isEmpty()) { matchInfo = "Enter text to find first."; return }
        val regex = Regex(Regex.escape(q), RegexOption.IGNORE_CASE)
        val count = regex.findAll(tab.content).count()
        if (count == 0) { matchInfo = "No matches for '${q}'."; return }
        val newText = regex.replace(tab.content, Regex.escapeReplacement(replaceQuery))
        fieldValue = TextFieldValue(newText, selection = TextRange(newText.length.coerceAtMost(fieldValue.selection.end)))
        updateTab(tab.key) { it.copy(content = newText, dirty = true) }
        currentMatch = null
        matchInfo = "Replaced $count match(es)."
        vm.postMessage("Replaced $count match(es).")
    }

    // ------------------------------------------------------------------ empty state
    if (tabs.isEmpty()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScreenHeader("Code Editor", "Tabs · folding · line numbers · find & replace")
            EmptyState(
                "No document open",
                "Open a saved document below, create a new file, or use 'Save to Editor' in the APK Analyzer, Translator or Proto Studio. Originals and generated documents are always flagged and never merged.",
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { newFile() }) { Text("New file") }
                OutlinedButton(onClick = { showSaved = !showSaved }) { Text(if (showSaved) "Hide saved" else "Saved files (${files.size})") }
            }
            if (showSaved) {
                SavedFilesCard(files, onOpen = { openFile(it) }, onDelete = { f ->
                    scope.launch {
                        vm.repo.deleteCodeFile(f)
                        vm.refreshStorage()
                        vm.postMessage("Deleted saved document '${f.name}'.")
                    }
                })
            }
        }
        return
    }

    val tab = active ?: return
    val readOnly = tab.isOriginal || (foldedByTab[tab.key]?.isNotEmpty() == true)
    val foldedStarts: Set<Int> = foldedByTab[tab.key] ?: emptySet()
    val lines = remember(tab.content) { tab.content.split('\n') }
    val foldRanges = remember(tab.content, tab.language) { computeFoldRanges(lines, tab.language) }
    val rangesByStart = remember(foldRanges) { foldRanges.associateBy { it.start } }
    val visibleLines = remember(lines, foldedStarts, rangesByStart) {
        val out = mutableListOf<Int>()
        var i = 0
        while (i < lines.size) {
            out += i
            val r = rangesByStart[i]
            if (r != null && i in foldedStarts) i = r.end + 1 else i++
        }
        out
    }
    val visibleText = remember(visibleLines, lines) { visibleLines.joinToString("\n") { lines[it] } }
    val foldedCount = foldedStarts.count { rangesByStart[it]?.let { r -> r.end > r.start } == true }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ScreenHeader("Code Editor", "Tabs · folding · line numbers · find & replace")

        // Tabs
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { t ->
                val selected = t.key == tab.key
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) ElectricBlueSoft else NavyCard,
                    border = BorderStroke(1.dp, if (selected) ElectricBlue else OutlineNavy),
                    modifier = Modifier.clickable { activeKey = t.key },
                ) {
                    Row(
                        Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (t.isOriginal) Text("R ", style = MaterialTheme.typography.labelSmall, color = Cyan, fontWeight = FontWeight.Bold)
                        Text(
                            (if (t.dirty) "● " else "") + t.name,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 12.sp,
                            color = if (selected) TextPrimary else TextSecondary,
                            maxLines = 1,
                        )
                        if (selected) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "✕",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary,
                                modifier = Modifier.clickable { closeTab(t) }.padding(horizontal = 5.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { newFile() },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("+ New", fontSize = 12.sp, maxLines = 1) }
            OutlinedButton(
                onClick = { showSaved = !showSaved },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            ) { Text("Files (${files.size})", fontSize = 12.sp, maxLines = 1) }
        }

        // Toolbar
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tab.isOriginal) {
                MetaChip("ORIGINAL / RECONSTRUCTED · READ ONLY", Cyan)
                OutlinedButton(onClick = { duplicateTab(tab) }) { Text("Duplicate to edit", maxLines = 1) }
            } else if (readOnly) {
                MetaChip("FOLDED VIEW · READ ONLY", WarningAmber)
                Button(onClick = { foldedByTab[tab.key] = emptySet() }) { Text("Unfold all", maxLines = 1) }
            } else {
                MetaChip("EDITABLE GENERATED DOCUMENT", SuccessGreen)
                Button(onClick = { saveTab(tab) }, enabled = tab.dirty || tab.fileId == null) {
                    Text(if (tab.dirty || tab.fileId == null) "Save" else "Saved", maxLines = 1)
                }
            }
            if (foldedCount > 0 && !tab.isOriginal) {
                OutlinedButton(onClick = { foldedByTab[tab.key] = emptySet() }) { Text("Unfold all", maxLines = 1) }
            }
            OutlinedButton(onClick = { showFind = !showFind; if (!showFind) currentMatch = null }) {
                Text(if (showFind) "Hide find" else "Find & replace", maxLines = 1)
            }
            val langIndex = editorLanguages.indexOfFirst { it.id == tab.language }.coerceAtLeast(0)
            Picker(
                label = "Language",
                options = editorLanguages.map { it.label },
                selectedIndex = langIndex,
                onSelect = { i ->
                    val lang = editorLanguages[i]
                    val newName = if (tab.name.startsWith("untitled", ignoreCase = true)) {
                        "untitled.${lang.ext}"
                    } else tab.name
                    updateTab(tab.key) { it.copy(language = lang.id, name = newName) }
                },
                modifier = Modifier.width(180.dp),
                enabled = !tab.isOriginal,
            )
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(tab.content)); vm.postMessage("Document copied to the clipboard.") }) {
                Text("Copy all", maxLines = 1)
            }
            OutlinedButton(onClick = { exporter.export(tab.name, tab.content) }) { Text("Export", maxLines = 1) }
        }

        if (showSaved) {
            SavedFilesCard(files, onOpen = { openFile(it) }, onDelete = { f ->
                scope.launch {
                    vm.repo.deleteCodeFile(f)
                    vm.refreshStorage()
                    if (tabs.any { it.fileId == f.id && !it.dirty }) {
                        tabs.firstOrNull { it.fileId == f.id }?.let { t -> doClose(t); vm.postMessage("Deleted '${f.name}' and closed its saved tab.") }
                    } else {
                        vm.postMessage("Deleted saved document '${f.name}'.")
                    }
                }
            }, compact = true)
        }

        if (showFind) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = NavyCard,
                border = BorderStroke(1.dp, OutlineNavy),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = findQuery,
                            onValueChange = { findQuery = it; currentMatch = null; matchInfo = null },
                            label = { Text("Find") },
                            singleLine = true,
                            textStyle = EditorCodeStyle.copy(fontSize = 12.sp),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = replaceQuery,
                            onValueChange = { replaceQuery = it },
                            label = { Text("Replace with") },
                            singleLine = true,
                            textStyle = EditorCodeStyle.copy(fontSize = 12.sp),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = { findNext() }) { Text("Find next", maxLines = 1) }
                        OutlinedButton(onClick = { replaceCurrent() }, enabled = !readOnly) { Text("Replace", maxLines = 1) }
                        OutlinedButton(onClick = { replaceAll() }, enabled = !readOnly) { Text("Replace all", maxLines = 1) }
                        if (matchInfo != null) {
                            Text(matchInfo!!, style = MaterialTheme.typography.labelSmall, color = Cyan, maxLines = 1)
                        }
                    }
                    if (readOnly) {
                        Text(
                            if (tab.isOriginal) "Read-only original/reconstructed document: duplicate it to edit or replace text."
                            else "Folded view is read-only. Press Unfold all to edit or replace text.",
                            style = MaterialTheme.typography.labelSmall, color = WarningAmber,
                        )
                    } else {
                        Text(
                            "Find is case-insensitive. Replace uses the active match from 'Find next'; Replace all replaces every match case-insensitively with literal replacement text.",
                            style = MaterialTheme.typography.labelSmall, color = TextMuted,
                        )
                    }
                }
            }
        }

        Text(
            "${tab.origin} · ${tab.name} · ${languageById(tab.language)?.label ?: tab.language} · ${lines.size} line(s)" + if (tab.dirty) " · UNSAVED CHANGES" else "",
            style = MaterialTheme.typography.labelSmall,
            color = if (tab.dirty) WarningAmber else TextMuted,
            maxLines = 1,
        )

        if (tab.isOriginal) {
            NoticeBanner("This is an original/reconstructed document. It is read-only so source and generated work never mix. Use Duplicate to edit a separate generated copy.", BannerTone.INFO)
        } else if (foldedCount > 0) {
            NoticeBanner("$foldedCount folded region(s). The folded view is read-only; press Unfold all in the toolbar to edit again.", BannerTone.WARN)
        }

        // Editor surface with line-number gutter and fold markers
        Surface(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = CodeBackground,
            border = BorderStroke(1.dp, OutlineNavy),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val viewport = this.maxWidth
                val longest = lines.maxOfOrNull { it.length } ?: 0
                val contentWidth = maxOf(viewport - 56.dp, (longest * APPROX_CHAR_DP + 40f).coerceAtMost(20000f).dp)
                val hScroll = rememberScrollState()
                Box(Modifier.fillMaxSize().verticalScroll(editorVScroll)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        // Gutter
                        Column(Modifier.width(52.dp)) {
                            if (readOnly) {
                                visibleLines.forEach { originalIndex ->
                                    val range = rangesByStart[originalIndex]
                                    val isFolded = originalIndex in foldedStarts
                                    Row(Modifier.height(21.sp.toDpHeight(density)).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                                            if (range != null) {
                                                Text(
                                                    if (isFolded) "▸" else "▾",
                                                    style = EditorCodeStyle.copy(fontSize = 11.sp),
                                                    color = Cyan,
                                                    modifier = Modifier.clickable { toggleFold(tab.key, originalIndex) }.padding(horizontal = 3.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            (originalIndex + 1).toString(),
                                            style = EditorCodeStyle.copy(color = TextMuted, fontSize = 12.sp),
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            } else {
                                lines.forEachIndexed { index, _ ->
                                    val foldable = rangesByStart.containsKey(index)
                                    Row(Modifier.height(21.sp.toDpHeight(density)).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                                            if (foldable) {
                                                Text(
                                                    "▾",
                                                    style = EditorCodeStyle.copy(fontSize = 11.sp),
                                                    color = Cyan,
                                                    modifier = Modifier.clickable { toggleFold(tab.key, index) }.padding(horizontal = 3.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            (index + 1).toString(),
                                            style = EditorCodeStyle.copy(color = TextMuted, fontSize = 12.sp),
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                        // Code area
                        Box(Modifier.weight(1f).horizontalScroll(hScroll)) {
                            if (readOnly) {
                                SelectionContainer {
                                    Text(
                                        visibleText,
                                        style = EditorCodeStyle,
                                        modifier = Modifier.width(contentWidth).padding(start = 8.dp, end = 24.dp),
                                    )
                                }
                            } else {
                                BasicTextField(
                                    value = fieldValue,
                                    onValueChange = { nv ->
                                        fieldValue = nv
                                        if (nv.text != tab.content) {
                                            updateTab(tab.key) { it.copy(content = nv.text, dirty = true) }
                                            if (currentMatch != null) currentMatch = null
                                        }
                                    },
                                    textStyle = EditorCodeStyle,
                                    cursorBrush = SolidColor(Cyan),
                                    modifier = Modifier.width(contentWidth).padding(start = 8.dp, end = 24.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    closeCandidate?.let { candidate ->
        AlertDialog(
            onDismissRequest = { closeCandidate = null },
            title = { Text("Discard unsaved changes?") },
            text = { Text("'${candidate.name}' has unsaved changes. Closing the tab discards them.") },
            confirmButton = {
                TextButton(onClick = { doClose(candidate); closeCandidate = null }) { Text("Discard", color = ErrorRed) }
            },
            dismissButton = { TextButton(onClick = { closeCandidate = null }) { Text("Cancel") } },
        )
    }
}

/** Converts a 21sp line height to dp for fixed-height gutter rows. */
private fun androidx.compose.ui.unit.TextUnit.toDpHeight(density: androidx.compose.ui.unit.Density): androidx.compose.ui.unit.Dp =
    with(density) { this@toDpHeight.toDp() }

@Composable
private fun SavedFilesCard(
    files: List<CodeFileEntity>,
    onOpen: (CodeFileEntity) -> Unit,
    onDelete: (CodeFileEntity) -> Unit,
    compact: Boolean = false,
) {
    val content: @Composable () -> Unit = {
        if (files.isEmpty()) {
            Text("No saved documents yet. New files and 'Save to Editor' outputs appear here.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        } else {
            files.forEachIndexed { index, f ->
                if (index > 0) HorizontalDivider(color = OutlineNavy, modifier = Modifier.padding(vertical = 4.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { onOpen(f) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(f.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(6.dp))
                            if (f.isOriginal) MetaChip("ORIGINAL / READ ONLY", Cyan) else MetaChip("GENERATED · EDITABLE", SuccessGreen)
                        }
                        Text(
                            "${f.origin} · ${formatTimestamp(f.updatedAt)} · ${f.content.length} chars",
                            style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 2,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = { onOpen(f) }) { Text("Open") }
                    TextButton(onClick = { onDelete(f) }) { Text("Delete", color = ErrorRed) }
                }
            }
        }
    }
    if (compact) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = NavyCard,
            border = BorderStroke(1.dp, OutlineNavy),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth().heightIn(max = 190.dp).verticalScroll(rememberScrollState()).padding(10.dp)) {
                Text("Saved documents", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                content()
            }
        }
    } else {
        SectionCard(title = "Saved documents", subtitle = "Originals/reconstructed notes are read-only; generated translations and copies are editable") {
            content()
        }
    }
}
