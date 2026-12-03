package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.example.sms.OrderNotificationHelper
import com.example.ui.CompanionAppRoot

class MainActivity : ComponentActivity() {

    private var openOrdersPendingSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleDeepLinkIntent(intent)
        setContent {
            CompanionAppRoot(
                openOrdersPendingSignal = openOrdersPendingSignal,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        val dest = intent?.getStringExtra(OrderNotificationHelper.EXTRA_OPEN_DESTINATION)
        if (dest == OrderNotificationHelper.DEST_ORDERS_PENDING) {
            openOrdersPendingSignal++
            intent.removeExtra(OrderNotificationHelper.EXTRA_OPEN_DESTINATION)
        }
    }
}
