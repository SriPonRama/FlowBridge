package com.flowbridge.companion

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import com.flowbridge.companion.navigation.FlowBridgeApp
import com.flowbridge.companion.ui.theme.FlowBridgeColors
import com.flowbridge.companion.ui.theme.FlowBridgeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                FlowBridgeColors.WarmGrey.toArgb(),
                FlowBridgeColors.WarmGrey.toArgb(),
            ),
            navigationBarStyle = SystemBarStyle.light(
                FlowBridgeColors.White.toArgb(),
                FlowBridgeColors.White.toArgb(),
            ),
        )
        setContent {
            FlowBridgeTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = FlowBridgeColors.WarmGrey,
                ) {
                    FlowBridgeApp()
                }
            }
        }
    }
}
