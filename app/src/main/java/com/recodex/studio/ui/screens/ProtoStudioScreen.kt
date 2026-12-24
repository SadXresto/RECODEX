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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.recodex.studio.core.proto.FieldLabel
import com.recodex.studio.core.proto.GeneratedProtoFile
import com.recodex.studio.core.proto.HexInput
import com.recodex.studio.core.proto.ProtoCodeGen
import com.recodex.studio.core.proto.ProtoDescriptors
import com.recodex.studio.core.proto.ProtoEnum
import com.recodex.studio.core.proto.ProtoField
import com.recodex.studio.core.proto.ProtoMessage
import com.recodex.studio.core.proto.ProtoParser
import com.recodex.studio.core.proto.ProtoSchema
import com.recodex.studio.core.proto.ProtoService
import com.recodex.studio.core.proto.ProtoTarget
import com.recodex.studio.data.CodeFileEntity
import com.recodex.studio.data.ProjectEntity
import com.recodex.studio.data.SafeNames
import com.recodex.studio.ui.BannerTone
import com.recodex.studio.ui.BulletList
import com.recodex.studio.ui.CodeBlock
import com.recodex.studio.ui.MetaChip
import com.recodex.studio.ui.NoticeBanner
import com.recodex.studio.ui.Picker
import com.recodex.studio.ui.Pill
import com.recodex.studio.ui.ScreenHeader
import com.recodex.studio.ui.SectionCard
import com.recodex.studio.ui.WorkspaceViewModel
import com.recodex.studio.ui.formatTimestamp
import com.recodex.studio.ui.rememberTextExporter
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.CyanSoft
import com.recodex.studio.ui.theme.ErrorRed
import com.recodex.studio.ui.theme.JetBrainsMono
import com.recodex.studio.ui.theme.SuccessGreen
import com.recodex.studio.ui.theme.TextMuted
import com.recodex.studio.ui.theme.TextPrimary
import com.recodex.studio.ui.theme.TextSecondary
import com.recodex.studio.ui.theme.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SAMPLE_PROTO = """
syntax = "proto3";

package tutorial;

option java_package = "com.example.tutorial";
option java_multiple_files = true;

enum PhoneType {
  MOBILE = 0;
  HOME = 1;
  WORK = 2;
}

message Person {
  string name = 1;
  int32 id = 2;
  optional string nickname = 3;
  repeated PhoneNumber phones = 4;
  map<string, string> labels = 5;

  message PhoneNumber {
    string number = 1;
    PhoneType type = 2;
  }
}

message AddressBook {
  repeated Person people = 1;
}

service AddressBookService {
  rpc GetPerson (Person) returns (Person);
  rpc StreamPeople (stream Person) returns (stream Person);
}
""".trimStart()

private const val SAMPLE_HEX = "0a05416c696365102a1a03416c6922070a0335353510012a0d0a04726f6c65120561646d696e"

private fun editorLanguage(target: ProtoTarget): String = when (target) {
    ProtoTarget.KOTLIN -> "kotlin"
    ProtoTarget.JAVA -> "java"
    ProtoTarget.CPP -> "cpp"
    ProtoTarget.PYTHON -> "python"
    ProtoTarget.GO -> "go"
    ProtoTarget.CSHARP -> "csharp"
    ProtoTarget.JAVASCRIPT -> "javascript"
    ProtoTarget.TYPESCRIPT -> "typescript"
}

@Composable
fun ProtoStudioScreen(vm: WorkspaceViewModel, onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val exporter = rememberTextExporter(vm)
    val projects by vm.projects.collectAsStateWithLifecycle()
    val focusedProjectId by vm.focusedProjectId.collectAsStateWithLifecycle()
    val busy by vm.busyLabel.collectAsStateWithLifecycle()

    var schemaText by remember { mutableStateOf(SAMPLE_PROTO) }
    var sourceName by remember { mutableStateOf("sample.proto") }
    var projectId by remember { mutableStateOf<Long?>(null) }
    var loadedProjectId by remember { mutableStateOf<Long?>(null) }
    var schema by remember { mutableStateOf<ProtoSchema?>(null) }
    var parseError by remember { mutableStateOf<String?>(null) }
    var parsing by remember { mutableStateOf(false) }
    var parsedOnce by remember { mutableStateOf(false) }

    var targetChoice by remember { mutableStateOf(ProtoTarget.KOTLIN.ordinal) }
    var generated by remember { mutableStateOf<List<GeneratedProtoFile>>(emptyList()) }
    var generatedFor by remember { mutableStateOf<ProtoTarget?>(null) }
    var genFileIndex by remember { mutableStateOf(0) }
    var genError by remember { mutableStateOf<String?>(null) }
    var generating by remember { mutableStateOf(false) }

    var messageNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var messageChoice by remember { mutableStateOf(0) }
    var hexInput by remember { mutableStateOf("") }
    var binaryBytes by remember { mutableStateOf<ByteArray?>(null) }
    var binaryName by remember { mutableStateOf<String?>(null) }
    var decodeOutput by remember { mutableStateOf<String?>(null) }
    var decodeError by remember { mutableStateOf<String?>(null) }
    var decoding by remember { mutableStateOf(false) }

    fun parseNow(showToast: Boolean) {
        if (parsing) return
        if (schemaText.isBlank()) {
            parseError = "Schema text is empty."
            schema = null
            return
        }
        val text = schemaText
        val name = sourceName
        parsing = true
        parseError = null
        scope.launch {
            val outcome = withContext(Dispatchers.Default) { runCatching { ProtoParser(text, name).parse() } }
            parsing = false
            parsedOnce = true
            outcome.fold(
                onSuccess = { parsed ->
                    schema = parsed
                    parseError = null
                    generated = emptyList()
                    generatedFor = null
                    genFileIndex = 0
                    genError = null
                    decodeOutput = null
                    decodeError = null
                    val names = ProtoDescriptors.topLevelMessages(parsed)
                    messageNames = names
                    messageChoice = names.indexOfFirst { it == "Person" || it.endsWith(".Person") }.coerceAtLeast(0)
                    if (showToast) vm.postMessage("Parsed ${parsed.totalMessageCount} message(s), ${parsed.totalEnumCount} enum(s), ${parsed.totalRpcCount} RPC(s).")
                },
                onFailure = { e ->
                    schema = null
                    messageNames = emptyList()
                    generated = emptyList()
                    generatedFor = null
                    parseError = e.message ?: "Proto parse failed."
                },
            )
        }
    }

    fun loadProject(p: ProjectEntity) {
        scope.launch {
            val text = vm.readProtoProjectText(p) ?: return@launch
            schemaText = text
            sourceName = p.originalName
            projectId = p.id
            loadedProjectId = p.id
            vm.focusProject(p.id)
            parseNow(showToast = true)
        }
    }

    LaunchedEffect(Unit) { if (!parsedOnce) parseNow(showToast = false) }

    LaunchedEffect(focusedProjectId, projects) {
        val id = focusedProjectId
        if (id != null && id != loadedProjectId) {
            val p = projects.firstOrNull { it.id == id && it.kind == ProjectEntity.KIND_PROTO } ?: return@LaunchedEffect
            val text = vm.readProtoProjectText(p) ?: return@LaunchedEffect
            schemaText = text
            sourceName = p.originalName
            projectId = p.id
            loadedProjectId = p.id
            parseNow(showToast = true)
        }
    }

    val protoImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val id = vm.importProto(uri) ?: return@launch
                val p = vm.repo.getProject(id) ?: return@launch
                val text = vm.readProtoProjectText(p) ?: return@launch
                schemaText = text
                sourceName = p.originalName
                projectId = p.id
                loadedProjectId = p.id
                vm.focusProject(p.id)
                parseNow(showToast = false)
            }
        }
    }

    val binaryImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = vm.repo.importBinary(uri).getOrElse { e ->
                    vm.postMessage("Binary import failed: ${e.message ?: "unknown error"}")
                    return@launch
                }
                val bytes = vm.repo.readBinaryFile(imported.file.absolutePath).getOrElse { e ->
                    vm.postMessage("Could not read binary file: ${e.message ?: "unknown error"}")
                    return@launch
                }
                binaryBytes = bytes
                binaryName = imported.displayName
                hexInput = ""
                decodeError = null
                decodeOutput = null
                vm.refreshStorage()
                vm.postMessage("Loaded ${bytes.size} bytes for decoding.")
            }
        }
    }

    fun generateCode() {
        val s = schema
        if (s == null) {
            genError = "Parse a valid schema before generating code."
            return
        }
        if (generating) return
        val target = ProtoTarget.values()[targetChoice]
        generating = true
        genError = null
        scope.launch {
            val outcome = withContext(Dispatchers.Default) { runCatching { ProtoCodeGen.generate(s, target) } }
            generating = false
            outcome.fold(
                onSuccess = { files ->
                    generated = files
                    generatedFor = target
                    genFileIndex = 0
                },
                onFailure = { e ->
                    generated = emptyList()
                    generatedFor = null
                    genError = e.message ?: "Code generation failed."
                },
            )
        }
    }

    fun runDecode() {
        val s = schema
        if (s == null) {
            decodeError = "Parse a valid schema before decoding data."
            decodeOutput = null
            return
        }
        val name = messageNames.getOrNull(messageChoice)
        if (name == null) {
            decodeError = "The schema has no top-level message to decode."
            decodeOutput = null
            return
        }
        if (decoding) return
        val loaded = binaryBytes
        val bytes: ByteArray = if (loaded != null) loaded else {
            try {
                HexInput.parse(hexInput)
            } catch (e: Exception) {
                decodeError = "Hex input error: ${e.message ?: "invalid hex"}"
                decodeOutput = null
                return
            }
        }
        if (bytes.isEmpty()) {
            decodeError = "Enter hex bytes, use the example hex, or import a binary .bin file."
            decodeOutput = null
            return
        }
        decoding = true
        decodeError = null
        scope.launch {
            val outcome = withContext(Dispatchers.Default) { runCatching { ProtoDescriptors.decode(s, name, bytes) } }
            decoding = false
            outcome.fold(
                onSuccess = { decodeOutput = it; decodeError = null },
                onFailure = { e -> decodeError = e.message ?: "Decode failed."; decodeOutput = null },
            )
        }
    }

    val protoProjects = projects.filter { it.kind == ProjectEntity.KIND_PROTO }
    val targets = ProtoTarget.values().toList()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ScreenHeader("Proto Studio", "Parse .proto schemas, inspect messages, generate DTO code, decode binary data")
        NoticeBanner(
            "Schema parsing and binary decoding are real and local (protobuf-java DynamicMessage). Code generation uses RECODEX's custom DTO scaffold generator for 8 languages; it is not the official protoc compiler, official protoc code generation is Planned, and no protoc binary ships with the app.",
            BannerTone.INFO,
        )
        if (busy != null) NoticeBanner(busy!!, BannerTone.INFO)

        SectionCard(
            title = "Schema source",
            subtitle = if (projectId != null) "Linked to project #$projectId ($sourceName)" else "Not linked to a project · import a .proto to store it in Projects",
        ) {
            OutlinedTextField(
                value = schemaText,
                onValueChange = { schemaText = it; if (parseError != null) parseError = null },
                label = { Text("Proto file ($sourceName)") },
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = JetBrainsMono, fontSize = 12.5.sp, lineHeight = 19.sp, color = TextPrimary),
                modifier = Modifier.fillMaxWidth().height(250.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { parseNow(showToast = true) }, enabled = !parsing) { Text(if (parsing) "Parsing…" else "Parse & analyze") }
                OutlinedButton(onClick = { protoImporter.launch(arrayOf("*/*")) }) { Text("Import .proto") }
                OutlinedButton(onClick = {
                    schemaText = SAMPLE_PROTO
                    sourceName = "sample.proto"
                    projectId = null
                    loadedProjectId = null
                    parseNow(showToast = true)
                }) { Text("Sample") }
            }
            if (parsing) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cyan)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Proto import accepts .proto files up to 2 MB, validates them before saving and never uploads them.",
                style = MaterialTheme.typography.labelSmall, color = TextMuted,
            )
        }

        if (parseError != null) NoticeBanner("Parse error: ${parseError!!}", BannerTone.ERROR)

        schema?.let { s ->
            SectionCard(
                title = "Parsed schema",
                subtitle = "syntax=${s.syntax} · package ${s.packageName.ifEmpty { "(none)" }} · ${s.totalMessageCount} messages · ${s.totalFieldCount} fields · ${s.totalEnumCount} enums · ${s.totalRpcCount} RPCs",
            ) {
                if (s.warnings.isNotEmpty()) {
                    NoticeBanner("${s.warnings.size} parser warning(s)", BannerTone.WARN)
                    Spacer(Modifier.height(6.dp))
                    BulletList(s.warnings, color = WarningAmber)
                    Spacer(Modifier.height(8.dp))
                }
                if (s.imports.isNotEmpty()) {
                    Text("Imports", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    BulletList(s.imports, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                }
                val options = listOfNotNull(
                    s.javaPackage?.let { "java_package = \"$it\"" },
                    if (s.javaMultipleFiles) "java_multiple_files = true" else null,
                    s.javaOuterClassname?.let { "java_outer_classname = \"$it\"" },
                )
                if (options.isNotEmpty()) {
                    Text("Selected options", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    options.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary, fontFamily = JetBrainsMono, modifier = Modifier.padding(vertical = 2.dp)) }
                    Spacer(Modifier.height(8.dp))
                }
                if (s.messages.isEmpty() && s.enums.isEmpty() && s.services.isEmpty()) {
                    Text("The schema has no messages, enums or services.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                s.messages.forEach { MessageBlock(it, 0) }
                if (s.enums.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Top-level enums", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    Spacer(Modifier.height(4.dp))
                    s.enums.forEach { EnumBlock(it) }
                }
                if (s.services.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Services", style = MaterialTheme.typography.titleSmall, color = Cyan)
                    Spacer(Modifier.height(4.dp))
                    s.services.forEach { ServiceBlock(it) }
                }
            }

            SectionCard(title = "Code generation", subtitle = "Custom DTO scaffold · not official protoc · official protoc is Planned · generated files are separate from your source") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Picker("Target", targets.map { it.displayName }, targetChoice, { targetChoice = it }, Modifier.weight(1f))
                    Button(onClick = { generateCode() }, enabled = !generating) { Text(if (generating) "Generating…" else "Generate") }
                }
                if (genError != null) {
                    Spacer(Modifier.height(8.dp))
                    NoticeBanner(genError!!, BannerTone.ERROR)
                }
                if (generated.isNotEmpty()) {
                    val files = generated
                    val idx = genFileIndex.coerceIn(0, files.lastIndex)
                    val file = files[idx]
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        MetaChip("DTO SCAFFOLD", WarningAmber)
                        MetaChip("${file.language} · ${file.target.displayName}", Cyan)
                    }
                    if (files.size > 1) {
                        Spacer(Modifier.height(8.dp))
                        Picker("Generated file", files.map { it.fileName }, idx, { genFileIndex = it }, Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("${file.fileName} · ${file.content.length} chars", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            clipboard.setText(AnnotatedString(file.content))
                            vm.postMessage("Generated code copied to the clipboard.")
                        }, modifier = Modifier.weight(1f)) { Text("Copy", maxLines = 1) }
                        OutlinedButton(onClick = { exporter.export(file.fileName, file.content) }, modifier = Modifier.weight(1f)) { Text("Export", maxLines = 1) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            val pid = projectId
                            if (pid == null) {
                                vm.postMessage("Load or import a .proto project first; generated files are stored inside a project.")
                            } else {
                                try {
                                    val saved = vm.repo.writeGenerated(pid, file.fileName, file.content)
                                    vm.refreshStorage()
                                    vm.postMessage("Saved generated file to ${saved.parentFile?.name}/${saved.name}.")
                                } catch (e: Exception) {
                                    vm.postMessage("Could not save generated file: ${e.message}")
                                }
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Save project", maxLines = 1) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val entity = CodeFileEntity(
                                    projectId = projectId,
                                    name = file.fileName,
                                    language = editorLanguage(file.target),
                                    content = file.content,
                                    isOriginal = false,
                                    origin = "Generated by RECODEX Proto Studio (${file.target.displayName} DTO scaffold)",
                                )
                                val id = vm.repo.saveCodeFile(entity)
                                vm.focusCodeFile(id)
                                onNavigate("editor")
                            }
                        }, modifier = Modifier.weight(1f)) { Text("Save to Editor", maxLines = 1) }
                    }
                    Spacer(Modifier.height(10.dp))
                    CodeBlock(file.content, maxHeight = 360.dp)
                } else if (genError == null) {
                    Spacer(Modifier.height(8.dp))
                    Text("Choose a target and press Generate. The first line of every generated file says it is a custom DTO scaffold, not official protoc output. Official protoc code generation is Planned. Wire serialization needs a protobuf runtime for that language.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                if (generatedFor != null && generated.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val stored = projectId?.let { vm.repo.listGenerated(it) }.orEmpty()
                    if (stored.isNotEmpty()) {
                        Text("Project generated files: ${stored.joinToString(", ") { it.name }}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }

            SectionCard(title = "Decode binary protobuf", subtitle = "Real decoding with protobuf-java DynamicMessage using the parsed schema") {
                if (messageNames.isEmpty()) {
                    NoticeBanner("This schema has no top-level message, so there is nothing to decode.", BannerTone.WARN)
                } else {
                    Picker("Message", messageNames, messageChoice.coerceIn(0, messageNames.lastIndex), { messageChoice = it; decodeOutput = null; decodeError = null }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = {
                            hexInput = it
                            if (binaryBytes != null) { binaryBytes = null; binaryName = null }
                            if (decodeError != null) decodeError = null
                        },
                        label = { Text("Hex bytes (ignored while a binary file is loaded)") },
                        textStyle = androidx.compose.ui.text.TextStyle(fontFamily = JetBrainsMono, fontSize = 12.5.sp, lineHeight = 19.sp, color = TextPrimary),
                        modifier = Modifier.fillMaxWidth().height(110.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { runDecode() }, enabled = !decoding) { Text(if (decoding) "Decoding…" else "Decode") }
                        OutlinedButton(onClick = {
                            hexInput = SAMPLE_HEX
                            binaryBytes = null
                            binaryName = null
                            decodeError = null
                            decodeOutput = null
                            val idx = messageNames.indexOfFirst { it == "Person" || it.endsWith(".Person") }
                            if (idx >= 0) messageChoice = idx
                        }) { Text("Example hex", maxLines = 1) }
                        OutlinedButton(onClick = { binaryImporter.launch(arrayOf("*/*")) }) { Text("Import binary", maxLines = 1) }
                    }
                    if (binaryName != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Binary input: $binaryName (${binaryBytes?.size ?: 0} bytes)",
                                style = MaterialTheme.typography.labelSmall, color = Cyan, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { binaryBytes = null; binaryName = null; decodeOutput = null; decodeError = null }) { Text("Clear") }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "The example hex matches the sample schema (tutorial.Person with name, id, nickname, a phone number and a labels entry). Binary imports accept any file up to 2 MB; unknown fields are shown by number.",
                        style = MaterialTheme.typography.labelSmall, color = TextMuted,
                    )
                    if (decodeError != null) {
                        Spacer(Modifier.height(8.dp))
                        NoticeBanner(decodeError!!, BannerTone.ERROR)
                    }
                    if (decodeOutput != null) {
                        Spacer(Modifier.height(10.dp))
                        Text("Decoded ${messageNames.getOrElse(messageChoice) { "message" }}", style = MaterialTheme.typography.titleSmall, color = SuccessGreen)
                        Spacer(Modifier.height(6.dp))
                        CodeBlock(decodeOutput!!, maxHeight = 320.dp)
                    }
                }
            }
        }

        SectionCard(title = "Proto projects", subtitle = "${protoProjects.size} saved on this device") {
            if (protoProjects.isEmpty()) {
                Text("No proto projects yet. Use 'Import .proto' above to validate and save one into Projects.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                protoProjects.forEachIndexed { index, p ->
                    if (index > 0) HorizontalDivider(color = com.recodex.studio.ui.theme.OutlineNavy, modifier = Modifier.padding(vertical = 4.dp))
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text("${p.originalName} · ${SafeNames.humanBytes(p.sizeBytes)} · ${formatTimestamp(p.createdAt)}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        if (projectId == p.id) {
                            Pill("Open", SuccessGreen, androidx.compose.ui.graphics.Color(0xFF0E3B2E))
                            Spacer(Modifier.width(6.dp))
                        }
                        TextButton(onClick = { loadProject(p) }) { Text("Load") }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun MessageBlock(message: ProtoMessage, depth: Int) {
    val pad = Modifier.padding(start = (depth * 14).dp)
    Column(Modifier.fillMaxWidth().then(pad).padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("message", style = MaterialTheme.typography.labelSmall, color = Cyan, fontFamily = JetBrainsMono)
            Spacer(Modifier.width(6.dp))
            Text(message.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Text("${message.fields.size} field(s)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        if (message.fields.isEmpty()) {
            Text("(no fields)", style = MaterialTheme.typography.labelSmall, color = TextMuted, modifier = Modifier.padding(start = 10.dp, top = 2.dp))
        }
        message.fields.forEach { FieldRow(it) }
        if (message.oneofs.isNotEmpty()) {
            Text("oneof: ${message.oneofs.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = JetBrainsMono, modifier = Modifier.padding(start = 10.dp, top = 3.dp))
        }
        message.enums.forEach { EnumBlock(it, depth + 1) }
        message.messages.forEach { MessageBlock(it, depth + 1) }
    }
}

@Composable
private fun FieldRow(field: ProtoField) {
    val label = when {
        field.type.isMap -> "map"
        field.label == FieldLabel.REPEATED -> "repeated"
        field.label == FieldLabel.OPTIONAL -> "optional"
        field.label == FieldLabel.REQUIRED -> "required"
        else -> ""
    }
    val typeText = if (field.type.isMap) "map<${field.type.mapKey}, ${field.type.mapValue}>" else field.type.name
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                buildString {
                    if (label.isNotEmpty()) append(label).append(' ')
                    append(typeText).append(' ').append(field.name).append(" = ").append(field.number)
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
                fontFamily = JetBrainsMono,
            )
            val extras = listOfNotNull(
                field.oneofName?.let { "oneof $it" },
                field.jsonName?.let { "json=$it" },
                if (field.deprecated) "deprecated" else null,
            )
            if (extras.isNotEmpty()) {
                Text(extras.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
    }
}

@Composable
private fun EnumBlock(enum: ProtoEnum, depth: Int = 0) {
    Column(Modifier.fillMaxWidth().padding(start = (depth * 14).dp, top = 4.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("enum", style = MaterialTheme.typography.labelSmall, color = Cyan, fontFamily = JetBrainsMono)
            Spacer(Modifier.width(6.dp))
            Text(enum.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            if (enum.allowAlias) {
                Spacer(Modifier.width(6.dp))
                Pill("allow_alias", Cyan, CyanSoft)
            }
        }
        enum.values.forEach { value ->
            Text(
                "${value.name} = ${value.number}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                fontFamily = JetBrainsMono,
                modifier = Modifier.padding(start = 10.dp, top = 2.dp),
            )
        }
    }
}

@Composable
private fun ServiceBlock(service: ProtoService) {
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("service", style = MaterialTheme.typography.labelSmall, color = Cyan, fontFamily = JetBrainsMono)
            Spacer(Modifier.width(6.dp))
            Text(service.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        }
        service.rpcs.forEach { rpc ->
            val inPrefix = if (rpc.clientStreaming) "stream " else ""
            val outPrefix = if (rpc.serverStreaming) "stream " else ""
            Text(
                "rpc ${rpc.name} ($inPrefix${rpc.requestType}) returns ($outPrefix${rpc.responseType})",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                fontFamily = JetBrainsMono,
                modifier = Modifier.padding(start = 10.dp, top = 2.dp),
            )
        }
    }
}
