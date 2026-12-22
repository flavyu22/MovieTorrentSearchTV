package io.github.flavyu22.movietorrentsearchtv.viewmodel

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.flavyu22.movietorrentsearchtv.model.DiscoveredServer
import io.github.flavyu22.movietorrentsearchtv.model.TorrserverConfig
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverCredentials
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverEndpoint
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverReleaseRepository
import io.github.flavyu22.movietorrentsearchtv.repository.TorrserverRepository
import io.github.flavyu22.movietorrentsearchtv.util.TorrServerVersion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

class TorrserverViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TorrserverRepository(application)
    // This is the same preference contract consumed by MovieViewModel playback.
    private val preferences =
        application.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(TorrserverConfig())
    val config: StateFlow<TorrserverConfig> = _config

    private val _discoveredServers = MutableStateFlow<List<DiscoveredServer>>(emptyList())
    val discoveredServers: StateFlow<List<DiscoveredServer>> = _discoveredServers

    private val _connectionState =
        MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning

    private val _manualAddress = MutableStateFlow("")
    val manualAddress: StateFlow<String> = _manualAddress

    /** Login shown in the manual form; stored only by [saveManualAddress]. */
    private val _manualLogin = MutableStateFlow(TorrserverCredentials.Login())
    val manualLogin: StateFlow<TorrserverCredentials.Login> = _manualLogin

    private val _issue = MutableStateFlow<TorrserverIssue?>(null)
    val issue: StateFlow<TorrserverIssue?> = _issue

    /** `/echo` version of the connected server; null until a probe confirms one. */
    private val _serverVersion = MutableStateFlow<String?>(null)
    val serverVersion: StateFlow<String?> = _serverVersion

    /** Informational comparison against the canonical upstream release feed. */
    private val _serverUpdate =
        MutableStateFlow<ServerUpdateState>(ServerUpdateState.Unknown)
    val serverUpdate: StateFlow<ServerUpdateState> = _serverUpdate

    private var loginEdited = false
    private var scanJob: Job? = null
    private var connectionJob: Job? = null
    private val scanGeneration = AtomicLong(0L)
    private val connectionGeneration = AtomicLong(0L)
    private val updateGeneration = AtomicLong(0L)

    enum class TorrserverIssue {
        INVALID_ADDRESS,
        NO_SERVER_FOUND,
        SCAN_FAILED,
        SERVER_UNREACHABLE,
        AUTH_REQUIRED,
    }

    sealed interface ConnectionState {
        data object Disconnected : ConnectionState
        data class Connected(val address: String, val latency: Long) : ConnectionState
        data class Error(val address: String, val issue: TorrserverIssue) : ConnectionState
    }

    /** Never offers a download or install — the notice only names the newer upstream tag. */
    sealed interface ServerUpdateState {
        data object Unknown : ServerUpdateState
        data class UpToDate(val current: String, val latest: String) : ServerUpdateState
        data class UpdateAvailable(val current: String, val latest: String) : ServerUpdateState
        data class CheckFailed(val current: String) : ServerUpdateState
    }

    // MovieViewModel's start-up auto-discovery writes the same preference. Without this
    // listener a dialog opened before discovery finished kept showing "no server" while
    // playback was already using the discovered one. Held in a field because
    // SharedPreferences only keeps weak references to its listeners.
    private val addressListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == ADDRESS_KEY) {
            val stored = repository.normalizeAddress(
                preferences.getString(ADDRESS_KEY, "").orEmpty(),
            ).orEmpty()
            if (stored != _config.value.primaryAddress) {
                _config.value = _config.value.copy(primaryAddress = stored, lastError = null)
                showInManualForm(stored)
            }
        }
    }

    init {
        preferences.registerOnSharedPreferenceChangeListener(addressListener)
        val saved = preferences.getString(ADDRESS_KEY, "").orEmpty()
        val normalized = repository.normalizeAddress(saved).orEmpty()
        if (saved.isNotBlank() && normalized.isBlank()) {
            preferences.edit {
                remove(ADDRESS_KEY)
                putLong(
                    SELECTION_REVISION_KEY,
                    preferences.getLong(SELECTION_REVISION_KEY, 0L) + 1L,
                )
            }
        }
        _config.value = TorrserverConfig(primaryAddress = normalized)
        showInManualForm(normalized)
        viewModelScope.launch {
            repository.discoveredServers.collect { servers ->
                _discoveredServers.value = servers
            }
        }
        if (normalized.isBlank()) {
            scanNetwork(reuseRecent = true)
        }
    }

    fun updateManualAddress(address: String) {
        val typed = address.take(MAX_ADDRESS_LENGTH)
        // Unless it was typed here, the login follows the address, not the previous server.
        if (loginEdited) _manualAddress.value = typed else showInManualForm(typed)
    }

    fun updateManualLogin(login: TorrserverCredentials.Login) {
        loginEdited = true
        _manualLogin.value = TorrserverCredentials.Login(
            username = login.username.take(MAX_LOGIN_LENGTH),
            password = login.password.take(MAX_LOGIN_LENGTH),
        )
    }

    /** Shows [address] together with the login stored for it, never one of another server. */
    private fun showInManualForm(address: String) {
        loginEdited = false
        _manualAddress.value = address
        _manualLogin.value = TorrserverCredentials.load(getApplication(), address)
    }

    fun savePrimaryAddress(address: String): Boolean {
        val normalized = repository.normalizeAddress(address)
        if (normalized == null) {
            _issue.value = TorrserverIssue.INVALID_ADDRESS
            _config.value = _config.value.copy(lastError = null)
            return false
        }

        connectionGeneration.incrementAndGet()
        connectionJob?.cancel()
        connectionJob = null
        _connectionState.value = ConnectionState.Disconnected
        updateGeneration.incrementAndGet()
        _serverVersion.value = null
        _serverUpdate.value = ServerUpdateState.Unknown
        preferences.edit {
            putString(ADDRESS_KEY, normalized)
            putLong(
                SELECTION_REVISION_KEY,
                preferences.getLong(SELECTION_REVISION_KEY, 0L) + 1L,
            )
        }
        showInManualForm(normalized)
        _config.value = _config.value.copy(primaryAddress = normalized, lastError = null)
        _issue.value = null
        return true
    }

    fun disableTorrserver() {
        connectionGeneration.incrementAndGet()
        connectionJob?.cancel()
        connectionJob = null
        updateGeneration.incrementAndGet()
        _serverVersion.value = null
        _serverUpdate.value = ServerUpdateState.Unknown
        preferences.edit {
            remove(ADDRESS_KEY)
            putLong(
                SELECTION_REVISION_KEY,
                preferences.getLong(SELECTION_REVISION_KEY, 0L) + 1L,
            )
        }
        showInManualForm("")
        _config.value = TorrserverConfig()
        _connectionState.value = ConnectionState.Disconnected
        _issue.value = null
    }

    fun scanNetwork(reuseRecent: Boolean = false) {
        val generation = scanGeneration.incrementAndGet()
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _isScanning.value = true
            _config.value = _config.value.copy(scanProgress = 0f, lastError = null)
            _issue.value = null
            try {
                val servers = repository.scanNetwork(reuseRecent)
                if (generation != scanGeneration.get()) return@launch
                _discoveredServers.value = servers
                _config.value = if (servers.isEmpty()) {
                    _issue.value = TorrserverIssue.NO_SERVER_FOUND
                    _config.value.copy(scanProgress = 1f, lastError = null)
                } else {
                    // Discovery never changes the active server. The user explicitly selects one.
                    _config.value.copy(scanProgress = 1f, lastError = null)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                if (generation == scanGeneration.get()) {
                    _issue.value = TorrserverIssue.SCAN_FAILED
                    _config.value = _config.value.copy(scanProgress = 0f, lastError = null)
                }
            } finally {
                if (generation == scanGeneration.get()) _isScanning.value = false
            }
        }
    }

    fun selectServer(address: String) {
        savePrimaryAddress(address)
    }

    fun saveManualAddress(address: String): Boolean {
        val normalized = repository.normalizeAddress(address)
        // Stored first: savePrimaryAddress reloads the form from the stored login.
        if (normalized != null) {
            TorrserverCredentials.save(getApplication(), normalized, _manualLogin.value)
        }
        if (!savePrimaryAddress(address) || normalized == null) return false
        val (host, port) = TorrserverEndpoint.hostAndPort(normalized) ?: return false
        if (_discoveredServers.value.none { it.ip == host && it.port == port }) {
            _discoveredServers.value = _discoveredServers.value + DiscoveredServer(
                ip = host,
                port = port,
                name = "TorrServer",
                isOnline = false,
                address = normalized,
            )
        }
        testConnection(normalized)
        return true
    }

    fun removeManualServer(address: String) {
        val normalized = repository.normalizeAddress(address) ?: return
        val endpoint = TorrserverEndpoint.hostAndPort(normalized) ?: return
        _discoveredServers.value = _discoveredServers.value.filterNot {
            it.address == normalized || (it.ip == endpoint.first && it.port == endpoint.second)
        }
    }

    fun selectDiscoveredServer(server: DiscoveredServer) {
        savePrimaryAddress(server.address ?: "http://${server.ip}:${server.port}")
        // Discovery already probed /echo; reuse that version instead of probing twice.
        server.version?.takeIf { it.isNotBlank() }?.let { version ->
            _serverVersion.value = version
            evaluateServerUpdate(version)
        }
    }

    /** Tests with the login stored for [address] unless another [login] is given. */
    fun testConnection(address: String, login: TorrserverCredentials.Login? = null) {
        val generation = connectionGeneration.incrementAndGet()
        connectionJob?.cancel()
        connectionJob = viewModelScope.launch {
            val normalized = repository.normalizeAddress(address)
            if (normalized == null) {
                if (generation != connectionGeneration.get()) return@launch
                _issue.value = TorrserverIssue.INVALID_ADDRESS
                _config.value = _config.value.copy(lastError = null)
                _connectionState.value =
                    ConnectionState.Error(address, TorrserverIssue.INVALID_ADDRESS)
                return@launch
            }

            _config.value = _config.value.copy(lastError = null)
            _issue.value = null
            _connectionState.value = ConnectionState.Disconnected
            val startedAt = System.nanoTime()
            val status = repository.checkServerStatus(
                normalized,
                (login ?: TorrserverCredentials.load(getApplication(), normalized)).authorization(),
            )
            if (generation != connectionGeneration.get()) return@launch
            if (status == null) {
                _issue.value = TorrserverIssue.SERVER_UNREACHABLE
                _config.value = _config.value.copy(lastError = null)
                _connectionState.value =
                    ConnectionState.Error(normalized, TorrserverIssue.SERVER_UNREACHABLE)
            } else if (status.authRequired) {
                _issue.value = TorrserverIssue.AUTH_REQUIRED
                _connectionState.value =
                    ConnectionState.Error(normalized, TorrserverIssue.AUTH_REQUIRED)
            } else {
                val latency = (System.nanoTime() - startedAt) / 1_000_000L
                _config.value = _config.value.copy(lastError = null)
                _connectionState.value = ConnectionState.Connected(normalized, latency)
                status.version.takeIf { it.isNotBlank() }?.let { version ->
                    _serverVersion.value = version
                    evaluateServerUpdate(version)
                }
            }
        }
    }

    /**
     * Compares the connected server's `/echo` version with the canonical upstream release.
     * Purely informational: the notice names the newer tag and nothing else — no download,
     * no install, no deep link. The feed answer is memoized, so repeated connections do not
     * re-query GitHub within the cache window.
     */
    private fun evaluateServerUpdate(current: String) {
        val generation = updateGeneration.incrementAndGet()
        viewModelScope.launch {
            val latest = TorrserverReleaseRepository.fetchLatest()
            if (generation != updateGeneration.get()) return@launch
            val comparison = latest?.let { TorrServerVersion.compare(current, it.tagName) }
            _serverUpdate.value = when {
                latest == null || comparison == null ->
                    ServerUpdateState.CheckFailed(current)
                comparison < 0 ->
                    ServerUpdateState.UpdateAvailable(current, latest.tagName)
                else -> ServerUpdateState.UpToDate(current, latest.tagName)
            }
        }
    }

    fun clearError() {
        _config.value = _config.value.copy(lastError = null)
        _issue.value = null
        if (_connectionState.value is ConnectionState.Error) {
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    override fun onCleared() {
        preferences.unregisterOnSharedPreferenceChangeListener(addressListener)
        scanJob?.cancel()
        connectionJob?.cancel()
        repository.destroy()
        // No super.onCleared(): ViewModel.onCleared() is an empty no-op, and calling it
        // only produced an "EmptySuperCall" compiler warning.
    }

    private companion object {
        const val SETTINGS_PREFS = "settings"
        const val ADDRESS_KEY = "torrserver_address"
        const val SELECTION_REVISION_KEY = "torrserver_selection_revision"
        const val MAX_ADDRESS_LENGTH = 512
        const val MAX_LOGIN_LENGTH = 256
    }
}
