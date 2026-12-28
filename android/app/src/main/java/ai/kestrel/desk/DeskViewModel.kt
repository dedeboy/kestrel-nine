package ai.kestrel.desk

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ai.kestrel.desk.data.ApiException
import ai.kestrel.desk.data.ConnectRequest
import ai.kestrel.desk.data.DeskConnection
import ai.kestrel.desk.data.DeskRepository
import ai.kestrel.desk.data.Snapshot
import ai.kestrel.desk.data.TradeDto
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

data class UiState(
    val booting: Boolean = true,
    val paired: Boolean = false,
    val baseUrl: String = "",
    val snapshot: Snapshot? = null,
    val trades: List<TradeDto> = emptyList(),
    val tradeDetail: TradeDto? = null,
    val busy: Boolean = false,
    val busyLabel: String? = null,
    val error: String? = null,
    val notice: String? = null,
    val noticeNonce: Long = 0,
    val offline: Boolean = false,
)

class DeskViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = DeskRepository(application)
    private val _ui = MutableStateFlow(UiState(baseUrl = repo.savedUrl().ifBlank { BuildConfig.DESK_URL }))
    val ui: StateFlow<UiState> = _ui.asStateFlow()
    private var liveJob: Job? = null

    init {
        viewModelScope.launch {
            val connection = repo.ensureConnection()
            _ui.update { it.copy(booting = true, baseUrl = connection.baseUrl, paired = true) }
            try {
                val snapshot = repo.snapshot(connection)
                _ui.update { it.copy(booting = false, paired = true, snapshot = snapshot, offline = false) }
                startLive(connection)
            } catch (t: Throwable) {
                _ui.update {
                    it.copy(
                        booting = false,
                        paired = true,
                        error = humanError(t),
                        offline = true,
                    )
                }
                startLive(connection)
            }
        }
    }

    fun resetLocalDesk() {
        liveJob?.cancel()
        val connection = repo.resetToLocal()
        _ui.update {
            it.copy(
                baseUrl = connection.baseUrl,
                paired = true,
                snapshot = null,
                offline = false,
                error = null,
                booting = true,
            )
        }
        viewModelScope.launch {
            try {
                val snapshot = repo.snapshot(connection)
                _ui.update { it.copy(booting = false, snapshot = snapshot, offline = false, error = null) }
                startLive(connection)
            } catch (t: Throwable) {
                _ui.update { it.copy(booting = false, offline = true, error = humanError(t)) }
                startLive(connection)
            }
        }
    }

    private fun startLive(connection: DeskConnection) {
        liveJob?.cancel()
        liveJob = viewModelScope.launch {
            while (isActive) {
                try {
                    repo.liveFlow(connection).collect { snapshot ->
                        _ui.update { it.copy(snapshot = snapshot, offline = false) }
                    }
                } catch (t: Throwable) {
                    if (t is ApiException && t.statusCode == 401) {
                        _ui.update {
                            it.copy(
                                offline = true,
                                error = t.message,
                                notice = t.message,
                                noticeNonce = System.currentTimeMillis(),
                            )
                        }
                        return@launch
                    }
                    _ui.update { it.copy(offline = true) }
                }
                delay(1500)
            }
        }
    }

    fun refresh() {
        val connection = repo.connection() ?: return
        viewModelScope.launch {
            try {
                val snapshot = repo.snapshot(connection)
                _ui.update { it.copy(snapshot = snapshot, offline = false, error = null) }
            } catch (t: Throwable) {
                _ui.update { it.copy(offline = true, error = humanError(t)) }
            }
        }
    }

    fun loadTrades() {
        val connection = repo.connection() ?: return
        viewModelScope.launch {
            runCatching { repo.trades(connection) }
                .onSuccess { response ->
                    _ui.update {
                        val current = it.snapshot
                        it.copy(
                            trades = response.items,
                            snapshot = current?.copy(stats = response.stats) ?: it.snapshot,
                        )
                    }
                }
        }
    }

    fun openTrade(tradeId: Int) {
        val connection = repo.connection() ?: return
        _ui.update { it.copy(tradeDetail = null) }
        viewModelScope.launch {
            runCatching { repo.tradeDetail(connection, tradeId) }
                .onSuccess { detail -> _ui.update { it.copy(tradeDetail = detail) } }
                .onFailure { t -> _ui.update { it.copy(notice = humanError(t), noticeNonce = System.currentTimeMillis()) } }
        }
    }

    fun closeTradeDetail() {
        _ui.update { it.copy(tradeDetail = null) }
    }

    fun connectBroker(request: ConnectRequest, patch: JsonObject? = null) {
        if (_ui.value.busy) return
        val connection = repo.connection() ?: return
        _ui.update { it.copy(busy = true, busyLabel = "Linking live MT5 account...", error = null) }
        viewModelScope.launch {
            try {
                if (patch != null) {
                    val updated = repo.patchSettings(connection, patch)
                    _ui.update { it.copy(snapshot = updated) }
                }
                val snapshot = repo.connect(connection, request)
                val account = snapshot.account
                val err = if (account.status == "error") account.statusDetail else null
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        snapshot = snapshot,
                        error = err,
                        notice = when (account.status) {
                            "connected" -> "Live account connected. ${snapshot.desk.activeSymbols.size} symbols streaming."
                            "error" -> null
                            else -> "Connecting in progress. The desk will keep trying and this screen updates live."
                        },
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
                if (snapshot.account.connected) loadTrades()
            } catch (t: Throwable) {
                _ui.update { it.copy(busy = false, busyLabel = null, error = humanError(t)) }
            }
        }
    }

    fun arm(armed: Boolean, flatten: Boolean = false) {
        if (_ui.value.busy) return
        val connection = repo.connection() ?: return
        _ui.update { it.copy(busy = true, busyLabel = if (armed) "Arming live execution..." else "Disarming...", error = null) }
        viewModelScope.launch {
            try {
                val snapshot = repo.arm(connection, armed, flatten)
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        snapshot = snapshot,
                        notice = if (armed) "Desk armed. Agents can route live orders." else if (flatten) "Desk disarmed and all positions flattened." else "Desk disarmed. Open positions keep broker-side protection.",
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
            } catch (t: Throwable) {
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        notice = humanError(t),
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    fun flatten() {
        if (_ui.value.busy) return
        val connection = repo.connection() ?: return
        _ui.update { it.copy(busy = true, busyLabel = "Flattening all positions...", error = null) }
        viewModelScope.launch {
            try {
                val snapshot = repo.flatten(connection)
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        snapshot = snapshot,
                        notice = "Flatten request sent. Check the book for broker confirmations.",
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
                loadTrades()
            } catch (t: Throwable) {
                _ui.update { it.copy(busy = false, busyLabel = null, notice = humanError(t), noticeNonce = System.currentTimeMillis()) }
            }
        }
    }

    fun closePosition(positionId: String) {
        if (_ui.value.busy) return
        val connection = repo.connection() ?: return
        _ui.update { it.copy(busy = true, busyLabel = "Closing position...", error = null) }
        viewModelScope.launch {
            try {
                val snapshot = repo.closePosition(connection, positionId)
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        snapshot = snapshot,
                        notice = "Close request sent. Broker confirmation will update the book.",
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
                loadTrades()
            } catch (t: Throwable) {
                _ui.update { it.copy(busy = false, busyLabel = null, notice = humanError(t), noticeNonce = System.currentTimeMillis()) }
            }
        }
    }

    fun updateSettings(patch: JsonObject) {
        if (_ui.value.busy) return
        val connection = repo.connection() ?: return
        _ui.update { it.copy(busy = true, busyLabel = "Saving desk controls...", error = null) }
        viewModelScope.launch {
            try {
                val snapshot = repo.patchSettings(connection, patch)
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        snapshot = snapshot,
                        notice = "Desk controls updated and audited.",
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
            } catch (t: Throwable) {
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        notice = humanError(t),
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
            }
        }
    }

    fun disconnectBroker() {
        if (_ui.value.busy) return
        val connection = repo.connection() ?: return
        _ui.update { it.copy(busy = true, busyLabel = "Disconnecting broker...", error = null) }
        viewModelScope.launch {
            try {
                val snapshot = repo.disconnect(connection)
                _ui.update {
                    it.copy(
                        busy = false,
                        busyLabel = null,
                        snapshot = snapshot,
                        notice = "Broker disconnected. Trade memory was preserved.",
                        noticeNonce = System.currentTimeMillis(),
                    )
                }
            } catch (t: Throwable) {
                _ui.update { it.copy(busy = false, busyLabel = null, notice = humanError(t), noticeNonce = System.currentTimeMillis()) }
            }
        }
    }

    fun forgetPairing() {
        liveJob?.cancel()
        repo.forget()
        _ui.value = UiState(booting = false, baseUrl = repo.savedUrl().ifBlank { BuildConfig.DESK_URL })
    }

    fun clearNotice() {
        _ui.update { it.copy(notice = null) }
    }

    fun clearError() {
        _ui.update { it.copy(error = null) }
    }

    private fun humanError(t: Throwable): String = when (t) {
        is ApiException -> t.message
        is UnknownHostException -> "Cannot resolve the desk host. Check the URL and your connection."
        is ConnectException -> "The desk refused the connection. Is the execution server running and reachable?"
        is SocketTimeoutException -> "The desk timed out. Check the server and try again."
        is IllegalArgumentException -> t.message ?: "Invalid input"
        is IOException -> t.message ?: "Network error"
        else -> t.message ?: "Unexpected error"
    }
}
