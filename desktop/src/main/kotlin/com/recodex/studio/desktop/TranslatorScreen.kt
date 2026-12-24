package com.recodex.studio.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.recodex.studio.core.translate.SourceLanguage
import com.recodex.studio.core.translate.TranslationEngine

@Composable
fun TranslatorScreen(app: AppState) {
    var source by remember { mutableStateOf("") }
    var sourceLang by remember { mutableStateOf<SourceLanguage?>(null) }
    var targetLang by remember { mutableStateOf(SourceLanguage.KOTLIN) }
    var result by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf<List<String>>(emptyList()) }
    var unsupported by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Code Translator", style = MaterialTheme.typography.headlineSmall)
        Hint("Translate small code snippets between Kotlin, Java, C++, Python and JavaScript. Parsing is local and offline.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("From:", color = TextDim)
            FilterChip(selected = sourceLang == null, onClick = { sourceLang = null }, label = { Text("Auto-detect") })
            SourceLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = sourceLang == lang,
                    onClick = { sourceLang = lang },
                    label = { Text(lang.label) },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("To:", color = TextDim)
            SourceLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = targetLang == lang,
                    onClick = { targetLang = lang },
                    label = { Text(lang.label) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    try {
                        val r = TranslationEngine.translate(source, targetLang, sourceLang)
                        result = r.code
                        notes = r.notes
                        unsupported = r.unsupported
                        status = buildString {
                            append("Translated ${r.sourceLanguage.label} → ${r.target.label}")
                            if (r.detectedAutomatically) append(" · source detected automatically")
                            if (r.notes.isNotEmpty()) append(" · ${r.notes.size} note(s)")
                            if (r.unsupported.isNotEmpty()) append(" · ${r.unsupported.size} unsupported")
                        }
                    } catch (e: Exception) {
                        status = "Error: ${e.message}"
                        result = ""
                        notes = emptyList()
                        unsupported = emptyList()
                    }
                },
                enabled = source.isNotBlank(),
            ) { Text("Translate") }
            OutlinedButton(onClick = { copyToClipboard(result) }, enabled = result.isNotEmpty()) { Text("Copy result") }
            OutlinedButton(
                onClick = { app.openInEditor("translated.${targetLang.extensions.first()}", result, "Translated by RECODEX") },
                enabled = result.isNotEmpty(),
            ) { Text("Open in editor") }
            OutlinedButton(
                onClick = {
                    source = ""
                    result = ""
                    notes = emptyList()
                    unsupported = emptyList()
                    status = ""
                },
            ) { Text("Clear") }
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.labelMedium, color = TextDim)
        if (notes.isNotEmpty() || unsupported.isNotEmpty()) {
            Panel(Modifier.fillMaxWidth()) {
                notes.forEach { Text("• $it", color = TextDim, style = MaterialTheme.typography.bodySmall) }
                unsupported.forEach { Text("Unsupported: $it", color = Warn, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = source,
                onValueChange = { source = it },
                label = { Text("Source code") },
                textStyle = LocalTextStyle.current.copy(fontFamily = Mono, fontSize = 13.sp),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            OutlinedTextField(
                value = result,
                onValueChange = {},
                readOnly = true,
                label = { Text("Result") },
                textStyle = LocalTextStyle.current.copy(fontFamily = Mono, fontSize = 13.sp),
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}
