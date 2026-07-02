package com.twent.ui.floating.ui.ball

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.twent.R
import com.twent.ui.floating.FloatContext
import com.twent.ui.floating.FloatingMode

/**
 */
@Composable
fun FloatingResultDisplay(floatContext: FloatContext) {
    val lastMessage = floatContext.messages.lastOrNull()
    val displayText = if (lastMessage != null && lastMessage.sender == "ai") {
        lastMessage.content
    } else {
        stringResource(R.string.floating_hello)
    }

    Box(
        modifier = Modifier
            .background(Color.Transparent) // light
            .clickable { 
                floatContext.onModeChange(FloatingMode.BALL) 
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .background(Color.White, RoundedCornerShape(12.dp))
                .clickable { floatContext.onModeChange(FloatingMode.BALL) }
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = displayText,
                color = Color.Black,
                fontSize = 16.sp
            )
        }
    }
}
