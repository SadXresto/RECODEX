package com.recodex.studio.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val MAX_EDITOR_BYTES = 8L * 1024 * 1024

@Composable
fun EditorScreen(app: AppState) {
    val scope = rememberCoroutineScope()

    fun saveTo(file: File) {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    file.parentFile?.mkdirs()
                    file.writeText(app.editorText)
                }
            }
            res.fold(
                onSuccess = {
                    app.editorFile = file
                    app.editorTitle = file.name
                    app.editorNote = file.absolutePath
                    app.editorStatus = "Saved ${file.name}"
                },
                onFailure = { app.editorStatus = "Save failed: ${it.message}" },
            )
        }
    }

    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Code Editor", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = {
                val f = chooseOpenFile("Open file") ?: return@OutlinedButton
                scope.launch {
                    val res = withContext(Dispatchers.IO) {
                        runCatching {
                            if (f.length() > MAX_EDITOR_BYTES) error("File is larger than 8 MB")
                            f.readText()
                        }
                    }
                    res.fold(
                        onSuccess = {
                            app.editorFile = f
                            app.editorTitle = f.name
                            app.editorText = it
                            app.editorNote = f.absolutePath
                            app.editorStatus = "Opened ${f.name}"
                        },
                        onFailure = { app.editorStatus = "Open failed: ${it.message}" },
                    )
                }
            }) { Text("Open") }
            OutlinedButton(onClick = {
                val current = app.editorFile
                if (current != null) {
                    saveTo(current)
                } else {
                    val suggested = app.editorTitle.ifBlank { "untitled.txt" }
                    chooseSaveFile("Save file", suggested)?.let { saveTo(it) }
                }
            }) { Text("Save") }
            OutlinedButton(onClick = {
                val suggested = app.editorTitle.ifBlank { "untitled.txt" }
                chooseSaveFile("Save file as", suggested)?.let { saveTo(it) }
            }) { Text("Save as") }
        }
        if (app.editorNote.isNotEmpty()) {
            Text(app.editorNote, style = MaterialTheme.typography.labelMedium, color = Accent)
        }
        Text(
            buildString {
                append(app.editorTitle)
                append(" · ${app.editorText.lines().size} lines · ${app.editorText.length} chars")
                if (app.editorStatus.isNotEmpty()) append(" · ${app.editorStatus}")
            },
            style = MaterialTheme.typography.labelSmall,
            color = TextDim,
        )
        OutlinedTextField(
            value = app.editorText,
            onValueChange = { app.editorText = it },
            placeholder = { Hint("Open a file, or send reconstructed code here from the APK Analyzer.") },
            textStyle = LocalTextStyle.current.copy(fontFamily = Mono, fontSize = 13.sp, lineHeight = 19.sp),
            modifier = Modifier.fillMaxSize(),
        )
    }
}
