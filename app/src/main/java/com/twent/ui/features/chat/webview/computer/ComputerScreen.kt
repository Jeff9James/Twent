package com.twent.ui.features.chat.webview.computer

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.twent.terminal.TerminalManager
import com.twent.terminal.rememberTerminalEnv
import com.twent.terminal.main.TerminalScreen

@RequiresApi(Build.VERSION_CODES.O)
@Composable
fun ComputerScreen() {
    val context = LocalContext.current
    
    // Create a TerminalManager and TerminalEnv instance for the terminal
    val terminalManager = remember { TerminalManager.getInstance(context) }
    val terminalEnv = rememberTerminalEnv(terminalManager)
    
    Box(
        modifier = Modifier
            .fillMaxSize()
            // .background(Color.Black) 
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { /* event */ },
                    onDoubleTap = { /* event */ },
                    onLongPress = { /* longperevent */ },
                    onPress = { /* perevent */ }
                )
            }
    ) {
        // Show the terminal interface instead of the web desktop
        TerminalScreen(env = terminalEnv)
    }
} 