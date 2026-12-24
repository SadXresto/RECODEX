package com.recodex.studio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.selection.SelectionContainer
import com.recodex.studio.ui.theme.CodeBackground
import com.recodex.studio.ui.theme.CodeTextStyle
import com.recodex.studio.ui.theme.Cyan
import com.recodex.studio.ui.theme.CyanSoft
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BannerTone { INFO, WARN, ERROR, SUCCESS }

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = NavyCard,
        border = BorderStroke(1.dp, OutlineNavy),
    ) {
        Column(Modifier.padding(contentPadding)) {
            if (title != null || trailing != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    if (trailing != null) trailing()
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
    }
}

@Composable
fun Pill(text: String, color: Color = Cyan, container: Color = CyanSoft, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(50), color = container) {
        Text(
            text,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun StatusPill(status: String) {
    when (status.uppercase()) {
        "READY" -> Pill("Ready", SuccessGreen, Color(0xFF0E3B2E))
        "ANALYZING", "IMPORTING" -> Pill(status.lowercase().replaceFirstChar { it.uppercase() }, Cyan, CyanSoft)
        "FAILED" -> Pill("Failed", ErrorRed, Color(0xFF43181B))
        else -> Pill(status, TextSecondary, NavyElevated)
    }
}

@Composable
fun NoticeBanner(text: String, tone: BannerTone = BannerTone.INFO, modifier: Modifier = Modifier) {
    val (fg, bg) = when (tone) {
        BannerTone.INFO -> Cyan to CyanSoft
        BannerTone.WARN -> WarningAmber to Color(0xFF3B2E0C)
        BannerTone.ERROR -> ErrorRed to Color(0xFF43181B)
        BannerTone.SUCCESS -> SuccessGreen to Color(0xFF0E3B2E)
    }
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = bg, border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Default.Info, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = fg, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
fun InfoRow(label: String, value: String, mono: Boolean = false, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary, modifier = Modifier.width(130.dp))
        Spacer(Modifier.width(8.dp))
        val style = if (mono) CodeTextStyle.copy(fontSize = 12.sp, lineHeight = 18.sp) else MaterialTheme.typography.bodyMedium
        SelectionContainer(Modifier.weight(1f)) {
            Text(value, style = style, color = TextPrimary)
        }
    }
}

@Composable
fun BulletList(items: List<String>, color: Color = TextSecondary, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            Row(verticalAlignment = Alignment.Top) {
                Text("•", color = Cyan, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.width(8.dp))
                Text(item, style = MaterialTheme.typography.bodySmall, color = color, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = NavyCard, border = BorderStroke(1.dp, OutlineNavy)) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodySmall, color = TextSecondary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun CodeBlock(code: String, modifier: Modifier = Modifier, maxHeight: Dp? = null, backgroundColor: Color = CodeBackground) {
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, OutlineNavy),
    ) {
        SelectionContainer {
            Box(
                Modifier
                    .then(if (maxHeight != null) Modifier.heightIn(max = maxHeight).verticalScroll(vScroll) else Modifier)
                    .horizontalScroll(hScroll)
                    .padding(12.dp)
            ) {
                Text(code, style = CodeTextStyle, color = TextPrimary)
            }
        }
    }
}

@Composable
fun Picker(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val current = options.getOrElse(selectedIndex) { options.firstOrNull() ?: "-" }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                if (label.isBlank()) current else "$label: $current",
                color = TextPrimary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Choose $label", tint = TextSecondary)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.background(NavyElevated),
        ) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option, color = if (index == selectedIndex) Cyan else TextPrimary, style = MaterialTheme.typography.bodyMedium) },
                    onClick = {
                        expanded = false
                        onSelect(index)
                    },
                )
            }
        }
    }
}

/** A small tag line used for code document labels such as "RECONSTRUCTED · READ ONLY". */
@Composable
fun MetaChip(text: String, color: Color = Cyan) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontFamily = JetBrainsMono,
        modifier = Modifier
            .background(color.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
}

fun formatTimestamp(millis: Long): String = try {
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(millis))
} catch (_: Exception) { "-" }

fun formatHexId(id: Int): String = "0x%08x".format(id)

/** Small helper for SAF "save as" exports. */
class TextExporter internal constructor(
    private val launch: (String) -> Unit,
    private val setContent: (String) -> Unit,
) {
    fun export(fileName: String, content: String) {
        setContent(content)
        launch(fileName)
    }
}

@Composable
fun rememberTextExporter(vm: WorkspaceViewModel): TextExporter {
    var pending by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = vm.exportText(uri, pending)
                vm.postMessage(if (ok) "File exported to the selected location." else "Export failed: could not write the file.")
            }
        }
    }
    return remember(launcher) {
        TextExporter(
            launch = { name -> launcher.launch(name) },
            setContent = { pending = it },
        )
    }
}
