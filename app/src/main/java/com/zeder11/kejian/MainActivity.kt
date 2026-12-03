package com.zeder11.kejian

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeder11.kejian.data.SitPortalUrls
import com.zeder11.kejian.ui.AppRoot
import com.zeder11.kejian.ui.AppViewModel
import com.zeder11.kejian.ui.KeJianTheme

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()
    private var pendingShortcutUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingShortcutUrl = resolveShortcutUrl(intent)
        setContent {
            KeJianTheme {
                AppRoot(
                    viewModel = viewModel,
                    initialShortcutUrl = pendingShortcutUrl,
                    onConsumeShortcutUrl = {
                        pendingShortcutUrl = null
                        setIntent(Intent(this, MainActivity::class.java))
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShortcutUrl = resolveShortcutUrl(intent)
    }

    private fun resolveShortcutUrl(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return null
        return when (intent.data?.toString()) {
            "kejian://shortcut/qrcode" -> SitPortalUrls.ECARD_QRCODE
            "kejian://shortcut/elec" -> SitPortalUrls.ECARD_ELEC
            "kejian://shortcut/week" -> "shortcut://week"
            "kejian://shortcut/today" -> "shortcut://today"
            else -> null
        }
    }
}
