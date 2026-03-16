package com.nicks.ipfsFetcher.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nicks.ipfsFetcher.TEST_CID
import com.nicks.ipfsFetcher.data.NabuRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class IpfsUiState(
    val cidInput: String = TEST_CID,
    val latencyText: String = "n/a",
    val resultText: String = "",
    val statusMessage: String = "Готово",
    val isLoading: Boolean = false,
)

class IpfsViewModel(
    application: Application,
) : AndroidViewModel(application) {
    companion object {
        private const val PING_INTERVAL_MS = 3_000L
    }

    private val repository = NabuRepository(application.filesDir.toPath())
    private val _uiState = MutableStateFlow(IpfsUiState())
    val uiState: StateFlow<IpfsUiState> = _uiState.asStateFlow()
    private var pingJob: Job? = null

    init {
        startPingLoop()
    }

    fun onCidChange(value: String) {
        _uiState.update {
            it.copy(cidInput = value)
        }
    }

    fun fetchCurrentCid() {
        val cid = uiState.value.cidInput.trim()

        if (cid.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Введите CID") }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(isLoading = true, statusMessage = "Загрузка блока...")
            }

            val result = repository.fetchCid(cid)
            result
                .onSuccess { fetchResult ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = "CID загружен",
                            resultText = fetchResult.toResultText(),
                        )
                    }
                }.onFailure { error ->
                    val message = error.toUserMessage()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            statusMessage = message,
                            resultText = it.resultText.ifBlank { message },
                        )
                    }
                }
        }
    }

    fun refreshLatency() {
        if (pingJob?.isActive == true) return

        pingJob =
            viewModelScope.launch {
                repository
                    .pingNode()
                    .onSuccess { latency ->
                        _uiState.update {
                            it.copy(latencyText = "$latency ms")
                        }
                    }.onFailure { error ->
                        _uiState.update {
                            it.copy(
                                latencyText = "n/a",
                                statusMessage = error.toUserMessage(),
                            )
                        }
                    }
            }
    }

    private fun startPingLoop() {
        viewModelScope.launch {
            while (isActive) {
                refreshLatency()
                delay(PING_INTERVAL_MS)
            }
        }
    }
}

private fun NabuRepository.FetchResult.toResultText(): String =
    buildString {
        appendLine("CID: $cid")
        appendLine("Размер: $sizeBytes байт")
        appendLine()
        append(contentPreview)
    }

private fun Throwable.toUserMessage(): String {
    val text = message.orEmpty()
    return when {
        this is IllegalArgumentException -> {
            text.ifBlank { "Неверный CID" }
        }

        this is NoClassDefFoundError || this is ClassNotFoundException -> {
            "Не хватает runtime-зависимости для Nabu: ${text.ifBlank { javaClass.simpleName }}"
        }

        text.contains("timeout", ignoreCase = true) -> {
            "Таймаут при обращении к ноде"
        }

        text.contains("resolve", ignoreCase = true) -> {
            "Не удалось найти или разрешить адрес ноды"
        }

        text.contains("connect", ignoreCase = true) -> {
            "Не удалось подключиться к ноде"
        }

        text.contains("network", ignoreCase = true) -> {
            "Сетевая ошибка"
        }

        else -> {
            "Ошибка: ${text.ifBlank { javaClass.simpleName }}"
        }
    }
}
