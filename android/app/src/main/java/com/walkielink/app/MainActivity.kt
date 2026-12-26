package com.walkielink.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.walkielink.app.ui.chat.ChatScreen
import com.walkielink.app.ui.theme.WalkieTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.parseColor("#121518")),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#1B2026"))
        )
        (application as WalkieApplication).chatRepository.handleNotificationIntent(intent)
        setContent {
            WalkieTheme {
                ChatScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as WalkieApplication).chatRepository.handleNotificationIntent(intent)
    }
}
