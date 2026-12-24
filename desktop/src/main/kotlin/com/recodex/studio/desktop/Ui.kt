package com.recodex.studio.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.util.Locale

// --------------------------------------------------------------------------- palette
val Background = Color(0xFF0A1020)
val SurfaceA = Color(0xFF111A2E)
val SurfaceB = Color(0xFF17233D)
val CodeBackground = Color(0xFF070D1A)
val BorderColor = Color(0xFF26365A)
val Accent = Color(0xFF22D3EE)
val TextPrimaryC = Color(0xFFE6EDF7)
val TextDim = Color(0xFF93A4C4)
val Good = Color(0xFF34D399)
val Warn = Color(0xFFFBBF24)
val Bad = Color(0xFFF87171)
val Violet = Color(0xFFA78BFA)
val Mono = FontFamily.Monospace

// --------------------------------------------------------------------------- file dialogs
fun chooseOpenFile(title: String, extension: String? = null): File? {
    val fd = FileDialog(null as Frame?, title, FileDialog.LOAD)
    if (extension != null) fd.file = "*.$extension"
    fd.isVisible = true
    val name = fd.file ?: return null
    val dir = fd.directory ?: return null
    return File(dir, name)
}

fun chooseSaveFile(title: String, suggestedName: String): File? {
    val fd = FileDialog(null as Frame?, title, FileDialog.SAVE)
    fd.file = suggestedName
    fd.isVisible = true
    val name = fd.file ?: return null
    val dir = fd.directory ?: return null
    return File(dir, name)
}

fun copyToClipboard(text: String) {
    runCatching {
        val sel = StringSelection(text)
        Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, sel)
    }
}

fun humanBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

fun formatHex(id: Int): String = "0x%08x".format(id)

// --------------------------------------------------------------------------- building blocks
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SurfaceA,
        border = BorderStroke(1.dp, BorderColor),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = Accent,
    )
}

@Composable
fun KeyValue(label: String, value: String, mono: Boolean = true) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
        Text(
            label,
            modifier = Modifier.width(170.dp),
            style = MaterialTheme.typography.labelMedium,
            color = TextDim,
        )
        SelectionContainer(Modifier.weight(1f)) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = if (mono) Mono else FontFamily.Default,
                color = TextPrimaryC,
            )
        }
    }
}

@Composable
fun Pill(text: String, color: Color = Accent) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
fun ErrorBanner(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = Bad.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, Bad.copy(alpha = 0.5f)),
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            style = MaterialTheme.typography.bodySmall,
            color = Bad,
        )
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = TextDim)
}

/** Read-only monospace code area that scrolls on both axes. Text can be selected and copied. */
@Composable
fun MonoCode(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 12.5.sp,
) {
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    Box(
        modifier
            .background(CodeBackground, RoundedCornerShape(10.dp))
            .border(1.dp, BorderColor, RoundedCornerShape(10.dp))
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(vertical)
                .horizontalScroll(horizontal)
                .padding(14.dp)
        ) {
            SelectionContainer {
                Text(
                    text,
                    fontFamily = Mono,
                    fontSize = fontSize,
                    lineHeight = fontSize * 1.5f,
                    color = Color(0xFFD7E3F4),
                )
            }
        }
    }
}
