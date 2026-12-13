package com.dragonxash.asciiconverter.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.dp
import java.awt.Dimension

fun main() = application {
    val windowState = rememberWindowState(width = 1280.dp, height = 800.dp)
    Window(
        onCloseRequest = ::exitApplication,
        title = "ASCII Converter",
        state = windowState
    ) {
        window.minimumSize = Dimension(960, 600)
        val scope = rememberCoroutineScope()
        val state = remember { AppState(scope) }
        AppScreen(state, scope)
    }
}
