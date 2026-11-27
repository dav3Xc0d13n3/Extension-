package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.agent.AgentEngine
import com.example.agent.StreamingAgentState
import com.example.ai.LlmClient
import com.example.data.AgentTask
import com.example.data.TaskCheckpoint
import com.example.data.TaskEvent
import com.example.data.TaskRepository
import com.example.data.TaskStep
import com.example.settings.ProviderSettings
import com.example.settings.SettingsStore
import com.example.tasks.TaskCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed class ConnectionTestState {
    data object Idle : ConnectionTestState()
    data object Testing : ConnectionTestState()
    data class Success(val modelCount: Int, val message: String) : ConnectionTestState()
    data class Error(val message: String) : ConnectionTestState()
}

@OptIn(ExperimentalCoroutinesApi::class)
class NemoViewModel(
    private val taskRepository: TaskRepository,
    private val taskCoordinator: TaskCoordinator,
    private val settingsStore: SettingsStore,
    private val llmClient: LlmClient,
    private val agentEngine: AgentEngine
) : ViewModel() {

    val settings: StateFlow<ProviderSettings> = settingsStore.settings
    val streamingState: StateFlow<StreamingAgentState> = agentEngine.streamingState

    val allTasks: StateFlow<List<AgentTask>> = taskRepository.allTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val openTasks: StateFlow<List<AgentTask>> = taskRepository.openTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val historyTasks: StateFlow<List<AgentTask>> = taskRepository.historyTasks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTaskId = MutableStateFlow<Long?>(null)

    val effectiveSelectedTaskId: StateFlow<Long?> = combine(
        _selectedTaskId,
        openTasks,
        allTasks
    ) { explicitId, open, all ->
        when {
            explicitId != null && all.any { it.id == explicitId } -> explicitId
            open.isNotEmpty() -> open.first().id
            all.isNotEmpty() -> all.first().id
            else -> null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedTask: StateFlow<AgentTask?> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(null) else taskRepository.observeTask(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val selectedSteps: StateFlow<List<TaskStep>> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else taskRepository.observeSteps(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedEvents: StateFlow<List<TaskEvent>> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else taskRepository.observeEvents(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val selectedCheckpoints: StateFlow<List<TaskCheckpoint>> = effectiveSelectedTaskId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else taskRepository.observeCheckpoints(id)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _connectionTestState = MutableStateFlow<ConnectionTestState>(ConnectionTestState.Idle)
    val connectionTestState: StateFlow<ConnectionTestState> = _connectionTestState.asStateFlow()

    private val _homeFeedback = MutableStateFlow<String?>(null)
    val homeFeedback: StateFlow<String?> = _homeFeedback.asStateFlow()

    fun selectTask(taskId: Long) {
        _selectedTaskId.value = taskId
    }

    fun clearHomeFeedback() {
        _homeFeedback.value = null
    }

    fun launchTask(
        goal: String,
        maxRequests: Int? = null,
        maxTokens: Int? = null,
        maxDurationSec: Int? = null,
        onTaskCreated: (Long) -> Unit = {}
    ) {
        val trimmed = goal.trim()
        if (trimmed.isBlank()) {
            _homeFeedback.value = "Enter a task objective first."
            return
        }
        val currentSettings = settings.value
        if (!currentSettings.hasApiKey) {
            _homeFeedback.value = "Configure your NVIDIA API key in Settings first."
            return
        }
        if (currentSettings.selectedModel.isBlank()) {
            _homeFeedback.value = "Run 'Test connection' in Settings and pick a model first."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val taskId = taskCoordinator.createAndStartTask(
                goal = trimmed,
                maxRequests = maxRequests,
                maxTokens = maxTokens,
                maxDurationSec = maxDurationSec
            )
            _selectedTaskId.value = taskId
            _homeFeedback.value = null
            viewModelScope.launch(Dispatchers.Main) {
                onTaskCreated(taskId)
            }
        }
    }

    fun pauseTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.pauseTask(taskId)
        }
    }

    fun resumeTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.resumeTask(taskId)
        }
    }

    fun stopTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.stopTask(taskId)
        }
    }

    fun deleteTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            if (_selectedTaskId.value == taskId) {
                _selectedTaskId.value = null
            }
            taskCoordinator.deleteTask(taskId)
        }
    }

    fun submitConfirmation(taskId: Long, approved: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            taskCoordinator.submitConfirmation(taskId, approved)
        }
    }

    fun updateApiKey(apiKey: String) {
        settingsStore.updateApiKey(apiKey)
        _connectionTestState.value = ConnectionTestState.Idle
    }

    fun updateBaseUrl(baseUrl: String) {
        settingsStore.updateBaseUrl(baseUrl)
        _connectionTestState.value = ConnectionTestState.Idle
    }

    fun resetBaseUrl() {
        settingsStore.resetBaseUrl()
        _connectionTestState.value = ConnectionTestState.Idle
    }

    fun selectModel(modelId: String) {
        settingsStore.updateSelectedModel(modelId)
    }

    fun updateBudgets(maxRequests: Int, maxTokens: Int, maxDurationSec: Int) {
        settingsStore.updateBudgets(maxRequests, maxTokens, maxDurationSec)
    }

    fun testConnection() {
        val current = settings.value
        if (current.apiKey.isBlank()) {
            _connectionTestState.value = ConnectionTestState.Error(
                "Enter your NVIDIA API key before testing."
            )
            return
        }
        _connectionTestState.value = ConnectionTestState.Testing
        viewModelScope.launch(Dispatchers.IO) {
            val result = llmClient.fetchModels(current.baseUrl, current.apiKey)
            result.fold(
                onSuccess = { models ->
                    val ids = models.map { it.id }
                    settingsStore.updateAvailableModels(ids)
                    _connectionTestState.value = if (ids.isEmpty()) {
                        ConnectionTestState.Error("Connected, but /models returned 0 models.")
                    } else {
                        ConnectionTestState.Success(
                            modelCount = ids.size,
                            message = "Connected! Loaded ${ids.size} models from ${current.baseUrl}."
                        )
                    }
                },
                onFailure = { error ->
                    _connectionTestState.value = ConnectionTestState.Error(
                        error.message ?: "Failed to connect to provider."
                    )
                }
            )
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return NemoViewModel(
                taskRepository = container.taskRepository,
                taskCoordinator = container.taskCoordinator,
                settingsStore = container.settingsStore,
                llmClient = container.llmClient,
                agentEngine = container.agentEngine
            ) as T
        }
    }
}
