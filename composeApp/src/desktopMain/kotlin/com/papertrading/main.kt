package com.papertrading

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.papertrading.ui.debug.PlatformDebug
import java.io.File

/** Desktop entry point – a developer preview for fast UI iteration. Ships Android + iOS. */
fun main() {
    val directory = File(System.getProperty("user.home"), ".papertrading").apply { mkdirs() }
    val graph = AppGraph.get(directory.absolutePath)
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Paper Trading League",
            state = rememberWindowState(width = 1280.dp, height = 860.dp),
        ) {
            App(graph, debug = PlatformDebug())
        }
    }
}
