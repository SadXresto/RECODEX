package com.recodex.studio.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CoroutineScope
import java.io.File

enum class Screen(val label: String, val icon: ImageVector) {
    Dashboard("Home", Icons.Default.Home),
    Analyzer("APK Analyzer", Icons.Default.Search),
    Translator("Translator", Icons.Default.Translate),
    Proto("Proto Studio", Icons.Default.Code),
    Editor("Code Editor", Icons.Default.Edit),
    Projects("Projects", Icons.Default.Folder),
    Settings("Settings", Icons.Default.Settings),
}

data class RecentApk(
    val file: File,
    val packageName: String,
    val versionName: String?,
    val classCount: Int,
    val analyzedAt: Long,
)

class AppState(val scope: CoroutineScope) {
    var screen by mutableStateOf(Screen.Dashboard)
    val recent = mutableStateListOf<RecentApk>()
    val cacheDir: File = File(System.getProperty("java.io.tmpdir") ?: ".", "recodex-cache").apply { mkdirs() }

    var editorFile by mutableStateOf<File?>(null)
    var editorTitle by mutableStateOf("untitled.txt")
    var editorText by mutableStateOf("")
    var editorNote by mutableStateOf("")
    var editorStatus by mutableStateOf("")

    val session = ApkSession(scope, cacheDir) { f, report -> recordRecent(f, report) }

    fun openApk(f: File) {
        screen = Screen.Analyzer
        session.open(f)
    }

    fun openInEditor(name: String, text: String, note: String) {
        editorFile = null
        editorTitle = name
        editorText = text
        editorNote = note
        editorStatus = ""
        screen = Screen.Editor
    }

    private fun recordRecent(f: File, report: com.recodex.studio.core.apk.ApkReport) {
        recent.removeAll { it.file.absolutePath == f.absolutePath }
        recent.add(
            0,
            RecentApk(
                file = f,
                packageName = report.manifest.packageName,
                versionName = report.manifest.versionName,
                classCount = report.classes.size,
                analyzedAt = System.currentTimeMillis(),
            ),
        )
        while (recent.size > 12) recent.removeAt(recent.size - 1)
    }
}

private val RecodexColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF04222B),
    secondary = Violet,
    onSecondary = Color(0xFF1B1030),
    background = Background,
    onBackground = TextPrimaryC,
    surface = SurfaceA,
    onSurface = TextPrimaryC,
    surfaceVariant = SurfaceB,
    onSurfaceVariant = TextDim,
    outline = BorderColor,
    error = Bad,
    onError = Color(0xFF2A0A0A),
    secondaryContainer = Color(0xFF14304A),
    onSecondaryContainer = Color(0xFFCDEBFF),
)

@Composable
fun DesktopApp(initialApk: File? = null) {
    val scope = rememberCoroutineScope()
    val app = remember { AppState(scope) }
    LaunchedEffect(Unit) {
        if (initialApk != null && initialApk.isFile) app.openApk(initialApk)
    }
    MaterialTheme(colorScheme = RecodexColors) {
        Surface(Modifier.fillMaxSize(), color = Background) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = SurfaceA,
                    header = {
                        Text(
                            "R",
                            modifier = Modifier.padding(vertical = 14.dp),
                            style = MaterialTheme.typography.headlineSmall,
                            color = Accent,
                        )
                    },
                ) {
                    Screen.entries.forEach { s ->
                        NavigationRailItem(
                            selected = app.screen == s,
                            onClick = { app.screen = s },
                            icon = { Icon(s.icon, contentDescription = s.label) },
                            label = {
                                Text(
                                    s.label,
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = Accent,
                                selectedTextColor = Accent,
                                indicatorColor = Accent.copy(alpha = 0.14f),
                                unselectedIconColor = TextDim,
                                unselectedTextColor = TextDim,
                            ),
                        )
                    }
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(BorderColor))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (app.screen) {
                        Screen.Dashboard -> DashboardScreen(app)
                        Screen.Analyzer -> AnalyzerScreen(app)
                        Screen.Translator -> TranslatorScreen(app)
                        Screen.Proto -> ProtoScreen(app)
                        Screen.Editor -> EditorScreen(app)
                        Screen.Projects -> ProjectsScreen(app)
                        Screen.Settings -> SettingsScreen(app)
                    }
                }
            }
        }
    }
}

fun main(args: Array<String>) {
    val initial = args.firstOrNull { !it.startsWith("-") }
        ?.let { File(it) }
        ?.takeIf { it.isFile }
    application {
        val state = rememberWindowState(
            width = 1360.dp,
            height = 880.dp,
            position = WindowPosition(Alignment.Center),
        )
        Window(
            onCloseRequest = ::exitApplication,
            title = "RECODEX — Android APK Reverse Engineering Studio",
            state = state,
        ) {
            DesktopApp(initial)
        }
    }
}
