package com.friendly.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.friendly.app.data.NotificationHelper
import com.friendly.app.ui.FriendlyApp
import com.friendly.app.ui.theme.FriendlyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannel(this)
        setContent {
            FriendlyTheme {
                FriendlyApp()
            }
        }
    }
}
