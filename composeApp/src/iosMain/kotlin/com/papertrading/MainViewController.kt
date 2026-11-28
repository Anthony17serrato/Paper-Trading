package com.papertrading

import androidx.compose.ui.window.ComposeUIViewController
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIViewController

@Suppress("FunctionName", "unused") // Called from Swift.
fun MainViewController(): UIViewController {
    val graph = AppGraph.get(storageDirectory())
    return ComposeUIViewController { App(graph) }
}

private fun storageDirectory(): String {
    val base = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: error("Application Support directory unavailable")
    return "$base/PaperTrading"
}
