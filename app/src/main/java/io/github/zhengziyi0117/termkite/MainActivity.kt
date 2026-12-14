package io.github.zhengziyi0117.termkite

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.data.AppThemeMode
import io.github.zhengziyi0117.termkite.service.SshForegroundService
import io.github.zhengziyi0117.termkite.ui.screens.MainShell
import io.github.zhengziyi0117.termkite.ui.theme.TermKiteTheme

class MainActivity : ComponentActivity() {
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Foreground service checks permission dynamically */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()

        val sessionManager = (application as TermKiteApp).sessionManager
        dispatchNotificationIntent(intent)

        setContent {
            val prefs by sessionManager.preferences.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val useDark = when (prefs.themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }

            LaunchedEffect(useDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    },
                    navigationBarStyle = if (useDark) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    },
                )
            }

            TermKiteTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
            ) {
                MainShell(sessionManager = sessionManager)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchNotificationIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        (application as? TermKiteApp)?.sessionManager?.setAppForeground(true)
    }

    override fun onStop() {
        super.onStop()
        (application as? TermKiteApp)?.sessionManager?.setAppForeground(false)
    }

    private fun dispatchNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val sessionId = intent.getLongExtra(SshForegroundService.EXTRA_NAV_SESSION_ID, -1L)
        val hostId = intent.getStringExtra(SshForegroundService.EXTRA_NAV_HOST_ID).orEmpty()
        val itemId = intent.getStringExtra(SshForegroundService.EXTRA_NAV_ITEM_ID).orEmpty()
        val openAi = intent.getBooleanExtra(SshForegroundService.EXTRA_NAV_OPEN_AI, false)
        if (sessionId > 0L || hostId.isNotBlank()) {
            (application as? TermKiteApp)?.sessionManager?.requestNavigationFromNotification(
                sessionId = sessionId,
                hostId = hostId,
                itemId = itemId,
                openAi = openAi,
            )
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
