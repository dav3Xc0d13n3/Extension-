package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.service.AgentNotificationHelper
import com.example.ui.NemoApp
import com.example.ui.NemoViewModel
import com.example.ui.theme.NemoAiTheme

class MainActivity : ComponentActivity() {

    private val viewModel: NemoViewModel by viewModels {
        NemoViewModel.Factory((application as NemoApplication).container)
    }

    private var openTaskId by mutableStateOf<Long?>(null)
    private var openSessionsRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        handleIntent(intent)
        setContent {
            NemoAiTheme {
                NemoApp(
                    viewModel = viewModel,
                    initialTaskId = openTaskId,
                    initialOpenSessions = openSessionsRequested
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val taskId = intent?.getLongExtra(AgentNotificationHelper.EXTRA_OPEN_TASK_ID, -1L) ?: -1L
        if (taskId > 0L) {
            openTaskId = taskId
        }
        if (intent?.getBooleanExtra(AgentNotificationHelper.EXTRA_OPEN_SESSIONS, false) == true) {
            openSessionsRequested = true
        }
    }
}
