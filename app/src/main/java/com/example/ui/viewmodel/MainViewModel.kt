package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.OfflineCacheStore
import com.example.data.local.SessionStore
import com.example.data.model.AccountStatus
import com.example.data.model.AccountingEntry
import com.example.data.model.AppNotificationItem
import com.example.data.model.CreateAccountingRequest
import com.example.data.model.CreateFuelRequest
import com.example.data.model.CreateLandMeasurementRequest
import com.example.data.model.DeveloperProfile
import com.example.data.model.FuelEntry
import com.example.data.model.GpsCoordinate
import com.example.data.model.LandMeasurement
import com.example.data.model.LandUnit
import com.example.data.model.PortalRole
import com.example.data.model.TractorLocation
import com.example.data.model.UpdateAccountingEntryRequest
import com.example.data.model.UserProfile
import com.example.data.repository.RepoResult
import com.example.data.repository.TractorRepository
import com.example.ui.components.BengaliFormatters
import com.example.utils.SubscriptionCalculator
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

enum class AppPhase {
    SPLASH,
    AUTH,
    ADMIN_AUTH,
    ACCOUNT_GATE,
    BLOCKED,
    EXPIRED,
    MAIN_APP,
    ADMIN_PANEL
}

data class MainUiState(
    val appPhase: AppPhase = AppPhase.SPLASH,
    val selectedAuthPortal: PortalRole = PortalRole.DRIVER,
    val isSignUpMode: Boolean = false,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val isBackendConfigured: Boolean = false,
    val isOnlineNetwork: Boolean = true,
    val pendingSyncCount: Int = 0,
    val currentUser: UserProfile? = null,
    val accountingEntries: List<AccountingEntry> = emptyList(),
    val fuelEntries: List<FuelEntry> = emptyList(),
    val tractorLocations: List<TractorLocation> = emptyList(),
    val landMeasurements: List<LandMeasurement> = emptyList(),
    val linkedMeasurementIds: Set<String> = emptySet(),
    val developerProfile: DeveloperProfile = DeveloperProfile(),
    val adminAccounts: List<UserProfile> = emptyList(),
    val allVerificationEnabled: Boolean = false,
    val adminAccountExists: Boolean? = null,
    val isCheckingAdminSetup: Boolean = false,
    val ratePerBigha: Double = 500.0,
    val todayDate: String = BengaliFormatters.todayDateDdMmYyyy(),
    val selectedDashboardDate: String = BengaliFormatters.todayDateDdMmYyyy(),
    val isCustomDashboardDate: Boolean = false,
    val subscriptionClockMillis: Long = System.currentTimeMillis()
) {
    val isViewingToday: Boolean
        get() = BengaliFormatters.isSameDate(selectedDashboardDate, todayDate)

    val todayAccountingEntries: List<AccountingEntry>
        get() = accountingEntries.filter { BengaliFormatters.isSameDate(it.effectiveDate, selectedDashboardDate) }

    val unlinkedTodayMeasurements: List<LandMeasurement>
        get() = landMeasurements.filter {
            BengaliFormatters.isSameDate(it.effectiveDate, selectedDashboardDate) && !linkedMeasurementIds.contains(it.id)
        }

    val unlinkedAllMeasurements: List<LandMeasurement>
        get() = landMeasurements.filter { !linkedMeasurementIds.contains(it.id) }

    val todayTotalKatha: Double
        get() = todayAccountingEntries.sumOf { it.kathaEquivalent } +
            unlinkedTodayMeasurements.sumOf { it.kathaEquivalent }

    val todayTotalBigha: Double
        get() = todayTotalKatha / 20.0

    val todayTotalAmount: Double
        get() = todayAccountingEntries.sumOf { it.totalAmount }

    val todayCashAmount: Double
        get() = todayAccountingEntries.sumOf { it.paidAmount }

    val todayDueAmount: Double
        get() = todayAccountingEntries.sumOf { it.dueAmount }

    val todayFuelLiters: Double
        get() = fuelEntries.filter { BengaliFormatters.isSameDate(it.effectiveDate, selectedDashboardDate) }.sumOf { it.liters }

    val totalAllKatha: Double
        get() = accountingEntries.sumOf { it.kathaEquivalent } +
            unlinkedAllMeasurements.sumOf { it.kathaEquivalent }

    val totalAllBigha: Double
        get() = totalAllKatha / 20.0

    val totalAllAmount: Double
        get() = accountingEntries.sumOf { it.totalAmount }

    val totalAllCash: Double
        get() = accountingEntries.sumOf { it.paidAmount }

    val totalAllDue: Double
        get() = accountingEntries.sumOf { it.dueAmount }

    val totalAllFuelLiters: Double
        get() = fuelEntries.sumOf { it.liters }

    val totalAllFuelCost: Double
        get() = fuelEntries.sumOf { it.costAmount }

    val notifications: List<AppNotificationItem>
        get() {
            val items = mutableListOf<AppNotificationItem>()
            accountingEntries.take(4).forEach { entry ->
                items.add(
                    AppNotificationItem(
                        id = "acc_${entry.id}",
                        title = "নতুন চাষের হিসাব • ${entry.ownerName}",
                        message = "${BengaliFormatters.formatBighaKatha(entry.kathaEquivalent)} • মোট ${BengaliFormatters.formatTaka(entry.totalAmount)} (${entry.paymentStatus})",
                        timeLabel = entry.effectiveDate
                    )
                )
            }
            fuelEntries.take(2).forEach { fuel ->
                val timePart = BengaliFormatters.extractTimeLabel(fuel.entryTime, fuel.createdAt)
                items.add(
                    AppNotificationItem(
                        id = "fuel_${fuel.id}",
                        title = "তেলের হিসাব যুক্ত হয়েছে",
                        message = "${BengaliFormatters.formatDecimal(fuel.liters)} লিটার • ${BengaliFormatters.formatTaka(fuel.costAmount)}",
                        timeLabel = if (timePart.isNotBlank()) "${fuel.effectiveDate} • $timePart" else fuel.effectiveDate
                    )
                )
            }
            tractorLocations.firstOrNull()?.let { loc ->
                items.add(
                    AppNotificationItem(
                        id = "loc_${loc.id}",
                        title = "ট্রাক্টরের অবস্থান আপডেট",
                        message = "${loc.driverName} (${loc.driverCode ?: "TR-01"}) অবস্থান আপডেট করেছেন",
                        timeLabel = BengaliFormatters.formatIsoTimeShort(loc.updatedAt)
                    )
                )
            }
            return items
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionStore = SessionStore(application.applicationContext)
    private val offlineCache = OfflineCacheStore(application.applicationContext)
    private val repository = TractorRepository(sessionStore, offlineCache)

    private val _uiState = MutableStateFlow(
        MainUiState(
            isBackendConfigured = repository.isBackendConfigured(),
            pendingSyncCount = 0,
            developerProfile = repository.getCachedDeveloperProfile(),
            allVerificationEnabled = repository.getCachedAllVerification()
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var realtimeSyncJob: Job? = null
    private var statusPollJob: Job? = null
    private val connectivityManager =
        application.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    init {
        registerNetworkMonitor()
        initializeApp()
    }

    private fun isCurrentlyConnected(): Boolean {
        val cm = connectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun registerNetworkMonitor() {
        val cm = connectivityManager ?: return
        _uiState.update { it.copy(isOnlineNetwork = isCurrentlyConnected()) }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                _uiState.update { it.copy(isOnlineNetwork = true) }
                when (_uiState.value.appPhase) {
                    AppPhase.MAIN_APP -> syncPendingAndRefresh(silent = true)
                    AppPhase.BLOCKED, AppPhase.ACCOUNT_GATE, AppPhase.EXPIRED -> checkAccountStatusSilent()
                    else -> Unit
                }
            }

            override fun onLost(network: Network) {
                _uiState.update { it.copy(isOnlineNetwork = isCurrentlyConnected()) }
            }
        }
        networkCallback = callback
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    override fun onCleared() {
        super.onCleared()
        realtimeSyncJob?.cancel()
        statusPollJob?.cancel()
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
    }

    private fun refreshClockDates(state: MainUiState): MainUiState {
        val currentDeviceDate = BengaliFormatters.todayDateDdMmYyyy()
        val nowMillis = System.currentTimeMillis()
        val updatedSelected = if (!state.isCustomDashboardDate) {
            currentDeviceDate
        } else {
            state.selectedDashboardDate
        }
        return state.copy(
            todayDate = currentDeviceDate,
            selectedDashboardDate = updatedSelected,
            subscriptionClockMillis = nowMillis
        )
    }

    fun selectDashboardDate(dateInput: String) {
        val normalized = BengaliFormatters.normalizeDateDdMmYyyy(dateInput)
        if (normalized.isBlank()) return
        val currentDeviceDate = BengaliFormatters.todayDateDdMmYyyy()
        val isCustom = !BengaliFormatters.isSameDate(normalized, currentDeviceDate)
        _uiState.update {
            it.copy(
                todayDate = currentDeviceDate,
                selectedDashboardDate = normalized,
                isCustomDashboardDate = isCustom
            )
        }
    }

    fun resetDashboardDateToToday() {
        val currentDeviceDate = BengaliFormatters.todayDateDdMmYyyy()
        _uiState.update {
            it.copy(
                todayDate = currentDeviceDate,
                selectedDashboardDate = currentDeviceDate,
                isCustomDashboardDate = false
            )
        }
    }

    fun onAppResumed() {
        _uiState.update { refreshClockDates(it) }
        val user = _uiState.value.currentUser
        if (_uiState.value.appPhase == AppPhase.MAIN_APP &&
            user != null &&
            user.portalRole != PortalRole.ADMIN &&
            SubscriptionCalculator.evaluate(user).isExpired
        ) {
            routeByProfile(user)
            return
        }
        if (!isCurrentlyConnected()) return
        when (_uiState.value.appPhase) {
            AppPhase.MAIN_APP -> syncPendingAndRefresh(silent = true)
            AppPhase.BLOCKED, AppPhase.ACCOUNT_GATE, AppPhase.EXPIRED -> checkAccountStatusSilent()
            else -> Unit
        }
    }

    private fun startRealtimeSyncLoop() {
        realtimeSyncJob?.cancel()
        realtimeSyncJob = viewModelScope.launch {
            while (isActive && _uiState.value.appPhase == AppPhase.MAIN_APP) {
                delay(12_000L)
                _uiState.update { refreshClockDates(it) }
                val currentUser = _uiState.value.currentUser
                if (currentUser != null &&
                    currentUser.portalRole != PortalRole.ADMIN &&
                    SubscriptionCalculator.evaluate(currentUser).isExpired
                ) {
                    routeByProfile(currentUser)
                    break
                }
                if (_uiState.value.appPhase == AppPhase.MAIN_APP && isCurrentlyConnected()) {
                    syncPendingAndRefresh(silent = true)
                }
            }
        }
    }

    private fun startStatusPollLoop() {
        statusPollJob?.cancel()
        statusPollJob = viewModelScope.launch {
            while (
                isActive &&
                (
                    _uiState.value.appPhase == AppPhase.BLOCKED ||
                        _uiState.value.appPhase == AppPhase.ACCOUNT_GATE ||
                        _uiState.value.appPhase == AppPhase.EXPIRED
                    )
            ) {
                delay(12_000L)
                if (isCurrentlyConnected()) {
                    checkAccountStatusSilent()
                }
            }
        }
    }

    private fun checkAccountStatusSilent() {
        val phase = _uiState.value.appPhase
        if (phase != AppPhase.BLOCKED && phase != AppPhase.ACCOUNT_GATE && phase != AppPhase.EXPIRED) return
        viewModelScope.launch {
            when (val res = repository.refreshCurrentProfile()) {
                is RepoResult.Success -> {
                    val latest = res.data
                    val existing = _uiState.value.currentUser
                    val currentStatus = existing?.statusEnum
                    val wasExpired = existing?.let { SubscriptionCalculator.evaluate(it).isExpired } ?: false
                    val isNowExpired = SubscriptionCalculator.evaluate(latest).isExpired
                    if (latest.statusEnum != currentStatus ||
                        latest.subscription?.expiryDate != existing?.subscription?.expiryDate ||
                        isNowExpired != wasExpired ||
                        (latest.statusEnum == AccountStatus.APPROVED && !isNowExpired && phase != AppPhase.MAIN_APP && phase != AppPhase.ADMIN_PANEL)
                    ) {
                        routeByProfile(latest)
                    }
                }
                is RepoResult.Error -> Unit
            }
        }
    }

    private fun initializeApp() {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isBackendConfigured = repository.isBackendConfigured(),
                    developerProfile = repository.getCachedDeveloperProfile()
                )
            }
            delay(1000L)
            when (val restored = repository.restoreSession()) {
                is RepoResult.Success -> {
                    val profile = restored.data
                    if (profile == null) {
                        _uiState.update { it.copy(appPhase = AppPhase.AUTH) }
                    } else {
                        routeByProfile(profile)
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update {
                        it.copy(
                            appPhase = AppPhase.AUTH,
                            errorMessage = restored.message
                        )
                    }
                }
            }
        }
    }

    private fun routeByProfile(profile: UserProfile) {
        if (profile.statusEnum == AccountStatus.BLOCKED) {
            realtimeSyncJob?.cancel()
            _uiState.update { state ->
                MainUiState(
                    appPhase = AppPhase.BLOCKED,
                    selectedAuthPortal = state.selectedAuthPortal,
                    isBackendConfigured = state.isBackendConfigured,
                    isOnlineNetwork = state.isOnlineNetwork,
                    currentUser = profile,
                    developerProfile = state.developerProfile,
                    allVerificationEnabled = state.allVerificationEnabled
                )
            }
            startStatusPollLoop()
            return
        }

        when (profile.portalRole) {
            PortalRole.ADMIN -> {
                realtimeSyncJob?.cancel()
                if (profile.statusEnum == AccountStatus.APPROVED) {
                    statusPollJob?.cancel()
                    _uiState.update {
                        it.copy(
                            currentUser = profile,
                            appPhase = AppPhase.ADMIN_PANEL,
                            accountingEntries = emptyList(),
                            fuelEntries = emptyList(),
                            tractorLocations = emptyList(),
                            landMeasurements = emptyList(),
                            linkedMeasurementIds = emptySet(),
                            pendingSyncCount = 0,
                            errorMessage = null
                        )
                    }
                    loadAdminAccounts()
                    loadDeveloperProfile()
                } else {
                    _uiState.update {
                        it.copy(
                            currentUser = profile,
                            appPhase = AppPhase.ACCOUNT_GATE,
                            accountingEntries = emptyList(),
                            fuelEntries = emptyList(),
                            tractorLocations = emptyList(),
                            landMeasurements = emptyList(),
                            linkedMeasurementIds = emptySet(),
                            pendingSyncCount = 0
                        )
                    }
                    startStatusPollLoop()
                }
            }
            PortalRole.DRIVER, PortalRole.OWNER -> {
                if (profile.statusEnum == AccountStatus.APPROVED) {
                    val now = System.currentTimeMillis()
                    val subSnapshot = SubscriptionCalculator.evaluate(profile, now)
                    if (subSnapshot.isExpired) {
                        realtimeSyncJob?.cancel()
                        _uiState.update { state ->
                            state.copy(
                                currentUser = profile,
                                appPhase = AppPhase.EXPIRED,
                                subscriptionClockMillis = now,
                                accountingEntries = emptyList(),
                                fuelEntries = emptyList(),
                                tractorLocations = emptyList(),
                                landMeasurements = emptyList(),
                                linkedMeasurementIds = emptySet(),
                                pendingSyncCount = 0,
                                errorMessage = null
                            )
                        }
                        startStatusPollLoop()
                        return
                    }
                    statusPollJob?.cancel()
                    val userId = profile.id
                    viewModelScope.launch {
                        val savedRate = repository.getSavedRatePerBigha(userId)
                        _uiState.update { state ->
                            refreshClockDates(state).copy(
                                currentUser = profile,
                                appPhase = AppPhase.MAIN_APP,
                                ratePerBigha = savedRate,
                                accountingEntries = repository.getCachedAccountingEntries(userId),
                                fuelEntries = repository.getCachedFuelEntries(userId),
                                tractorLocations = repository.getCachedLocations(userId),
                                landMeasurements = repository.getCachedLandMeasurements(userId),
                                linkedMeasurementIds = repository.getLinkedMeasurementIds(userId),
                                developerProfile = repository.getCachedDeveloperProfile(),
                                pendingSyncCount = repository.getPendingSyncCount(userId),
                                errorMessage = null
                            )
                        }
                        syncPendingAndRefresh(silent = true)
                        startRealtimeSyncLoop()
                    }
                } else {
                    realtimeSyncJob?.cancel()
                    _uiState.update {
                        it.copy(
                            currentUser = profile,
                            appPhase = AppPhase.ACCOUNT_GATE,
                            accountingEntries = emptyList(),
                            fuelEntries = emptyList(),
                            tractorLocations = emptyList(),
                            landMeasurements = emptyList(),
                            linkedMeasurementIds = emptySet(),
                            pendingSyncCount = 0
                        )
                    }
                    startStatusPollLoop()
                }
            }
        }
    }

    fun openAdminLogin() {
        _uiState.update {
            it.copy(
                appPhase = AppPhase.ADMIN_AUTH,
                selectedAuthPortal = PortalRole.ADMIN,
                isSignUpMode = false,
                errorMessage = null,
                successMessage = null
            )
        }
        checkAdminSetupStatus()
    }

    fun backToUserLogin() {
        _uiState.update {
            it.copy(
                appPhase = AppPhase.AUTH,
                selectedAuthPortal = PortalRole.DRIVER,
                errorMessage = null,
                successMessage = null
            )
        }
    }

    fun selectAuthPortal(portal: PortalRole) {
        val safePortal = if (portal == PortalRole.ADMIN) PortalRole.ADMIN else PortalRole.DRIVER
        _uiState.update {
            it.copy(
                selectedAuthPortal = safePortal,
                isSignUpMode = if (safePortal == PortalRole.ADMIN) false else it.isSignUpMode,
                errorMessage = null,
                successMessage = null
            )
        }
        if (safePortal == PortalRole.ADMIN) {
            checkAdminSetupStatus()
        }
    }

    fun checkAdminSetupStatus() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingAdminSetup = true) }
            val exists = repository.hasAdminAccount()
            _uiState.update {
                it.copy(
                    isCheckingAdminSetup = false,
                    adminAccountExists = exists
                )
            }
        }
    }

    fun toggleAuthMode(isSignUp: Boolean) {
        _uiState.update {
            it.copy(
                isSignUpMode = isSignUp,
                errorMessage = null,
                successMessage = null
            )
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, successMessage = null) }
    }

    fun signUp(fullName: String, phone: String, password: String) {
        val trimmedName = fullName.trim()
        val trimmedPhone = phone.trim()
        if (trimmedName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "অনুগ্রহ করে আপনার নাম লিখুন।") }
            return
        }
        if (trimmedPhone.length < 10) {
            _uiState.update { it.copy(errorMessage = "সঠিক ১১ সংখ্যার ফোন নম্বর লিখুন।") }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(errorMessage = "পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে।") }
            return
        }

        val role = PortalRole.DRIVER

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.signUpDriverOrOwner(trimmedName, trimmedPhone, password, role)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            successMessage = "অ্যাকাউন্ট সফলভাবে তৈরি হয়েছে।"
                        )
                    }
                    routeByProfile(res.data)
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun signInDriverOrOwner(phone: String, password: String) {
        val trimmedPhone = phone.trim()
        if (trimmedPhone.length < 10) {
            _uiState.update { it.copy(errorMessage = "সঠিক ফোন নম্বর লিখুন।") }
            return
        }
        if (password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "পাসওয়ার্ড লিখুন।") }
            return
        }
        val expectedRole = PortalRole.DRIVER
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.signInDriverOrOwner(trimmedPhone, password, expectedRole)) {
                is RepoResult.Success -> {
                    _uiState.update { it.copy(isLoading = false) }
                    routeByProfile(res.data)
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun setupInitialAdmin(
        fullName: String,
        adminId: String,
        password: String,
        confirmPassword: String
    ) {
        val trimmedId = adminId.trim()
        val resolvedEmail = TractorRepository.normalizeAdminIdToEmail(trimmedId)
        if (trimmedId.length < 3 || resolvedEmail.isBlank()) {
            _uiState.update { it.copy(errorMessage = "সঠিক অ্যাডমিন আইডি (কমপক্ষে ৩ অক্ষর) অথবা ইমেইল লিখুন।") }
            return
        }
        if (password.length < 6) {
            _uiState.update { it.copy(errorMessage = "পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে।") }
            return
        }
        if (password != confirmPassword) {
            _uiState.update { it.copy(errorMessage = "পাসওয়ার্ড দুটি মিলছে না।") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.setupInitialAdmin(trimmedId, password, fullName)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            adminAccountExists = true,
                            successMessage = "অ্যাডমিন অ্যাকাউন্ট সফলভাবে সেট হয়েছে।"
                        )
                    }
                    routeByProfile(res.data)
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun signInAdmin(adminId: String, password: String) {
        val trimmedId = adminId.trim()
        val resolvedEmail = TractorRepository.normalizeAdminIdToEmail(trimmedId)
        if (trimmedId.length < 3 || resolvedEmail.isBlank()) {
            _uiState.update { it.copy(errorMessage = "সঠিক অ্যাডমিন আইডি লিখুন।") }
            return
        }
        if (password.isBlank()) {
            _uiState.update { it.copy(errorMessage = "অ্যাডমিন পাসওয়ার্ড লিখুন।") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.signInAdmin(trimmedId, password)) {
                is RepoResult.Success -> {
                    _uiState.update { it.copy(isLoading = false) }
                    routeByProfile(res.data)
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun refreshAccountStatus() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.refreshCurrentProfile()) {
                is RepoResult.Success -> {
                    _uiState.update { it.copy(isLoading = false) }
                    routeByProfile(res.data)
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun loadDashboardData() {
        syncPendingAndRefresh(silent = false)
    }

    fun syncPendingAndRefresh(silent: Boolean) {
        val activeUserId = _uiState.value.currentUser?.id ?: return
        if (_uiState.value.appPhase != AppPhase.MAIN_APP) return

        viewModelScope.launch {
            if (!silent) {
                _uiState.update {
                    refreshClockDates(it).copy(isRefreshing = true)
                }
            } else {
                _uiState.update { refreshClockDates(it) }
            }

            // Verify live account status and subscription expiry so admin blocks or expiry take effect immediately
            var latestProfileForState = _uiState.value.currentUser
            val profileRes = repository.refreshCurrentProfile()
            if (profileRes is RepoResult.Success) {
                val latestProfile = profileRes.data
                if (latestProfile.id != activeUserId) return@launch
                if (latestProfile.statusEnum != AccountStatus.APPROVED ||
                    SubscriptionCalculator.evaluate(latestProfile).isExpired
                ) {
                    routeByProfile(latestProfile)
                    return@launch
                }
                latestProfileForState = latestProfile
            } else if (latestProfileForState != null && SubscriptionCalculator.evaluate(latestProfileForState).isExpired) {
                routeByProfile(latestProfileForState)
                return@launch
            }

            repository.syncPendingQueue()
            val accDeferred = async { repository.getAccountingEntries() }
            val fuelDeferred = async { repository.getFuelEntries() }
            val locDeferred = async { repository.getTractorLocations() }
            val measDeferred = async { repository.getLandMeasurements() }
            val devDeferred = async { repository.getDeveloperProfile() }

            val accRes = accDeferred.await()
            val fuelRes = fuelDeferred.await()
            val locRes = locDeferred.await()
            val measRes = measDeferred.await()
            val devProfile = devDeferred.await()

            if (_uiState.value.currentUser?.id != activeUserId || _uiState.value.appPhase != AppPhase.MAIN_APP) {
                return@launch
            }

            _uiState.update { state ->
                var error: String? = null
                val accList = if (accRes is RepoResult.Success) accRes.data else {
                    if (!silent) error = (accRes as RepoResult.Error).message
                    state.accountingEntries
                }
                val fuelList = if (fuelRes is RepoResult.Success) fuelRes.data else {
                    if (!silent && error == null) error = (fuelRes as RepoResult.Error).message
                    state.fuelEntries
                }
                val locList = if (locRes is RepoResult.Success) locRes.data else state.tractorLocations
                val measList = if (measRes is RepoResult.Success) measRes.data else state.landMeasurements

                state.copy(
                    isRefreshing = false,
                    currentUser = latestProfileForState ?: state.currentUser,
                    subscriptionClockMillis = System.currentTimeMillis(),
                    accountingEntries = accList,
                    fuelEntries = fuelList,
                    tractorLocations = locList,
                    landMeasurements = measList,
                    linkedMeasurementIds = repository.getLinkedMeasurementIds(activeUserId),
                    developerProfile = devProfile,
                    pendingSyncCount = repository.getPendingSyncCount(activeUserId),
                    errorMessage = error
                )
            }
        }
    }

    fun createAccountingEntry(
        ownerName: String,
        bighaCount: Double,
        kathaCount: Double,
        ratePerBigha: Double,
        totalAmount: Double,
        paidAmount: Double,
        paymentDate: String,
        note: String,
        linkedMeasurementId: String? = null,
        onSuccess: () -> Unit
    ) {
        val user = _uiState.value.currentUser ?: return
        if (ownerName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "মালিকের নাম লিখুন।") }
            return
        }
        val totalKatha = (bighaCount.coerceAtLeast(0.0) * 20.0) + kathaCount.coerceAtLeast(0.0)
        if (totalKatha <= 0.0 || totalAmount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "সঠিক বিঘা/কাঠা ও টাকার অঙ্ক লিখুন।") }
            return
        }

        val bighaEquivalent = ((totalKatha / 20.0) * 10000.0).roundToLong() / 10000.0
        val clampedPaid = paidAmount.coerceIn(0.0, totalAmount)
        val dueAmount = (totalAmount - clampedPaid).coerceAtLeast(0.0)
        val paymentStatus = if (dueAmount <= 0.0) "পরিশোধ" else "বাকি"
        val currentTime = BengaliFormatters.nowTimeFormatted()
        val normalizedDate = BengaliFormatters.normalizeDateDdMmYyyy(paymentDate)

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveRatePerBigha(user.id, ratePerBigha)
            val request = CreateAccountingRequest(
                driverId = user.id,
                driverName = user.fullName,
                driverCode = user.driverCode ?: "TR-01",
                ownerName = ownerName.trim(),
                landAmount = bighaEquivalent,
                landUnit = LandUnit.BIGHA.label,
                legacyLandColumn = (totalKatha * 100.0).roundToLong() / 100.0,
                bighaEquivalent = bighaEquivalent,
                ratePerBigha = ratePerBigha,
                totalAmount = totalAmount,
                paidAmount = clampedPaid,
                dueAmount = dueAmount,
                paymentStatus = paymentStatus,
                paymentDate = normalizedDate,
                entryTime = currentTime,
                note = note.trim()
            )
            when (val res = repository.createAccountingEntry(request)) {
                is RepoResult.Success -> {
                    if (!linkedMeasurementId.isNullOrBlank()) {
                        repository.markMeasurementLinked(user.id, linkedMeasurementId)
                    }
                    _uiState.update { state ->
                        refreshClockDates(state).copy(
                            isLoading = false,
                            ratePerBigha = ratePerBigha,
                            accountingEntries = listOf(res.data) + state.accountingEntries.filterNot { existing -> existing.id == res.data.id },
                            linkedMeasurementIds = repository.getLinkedMeasurementIds(user.id),
                            pendingSyncCount = repository.getPendingSyncCount(user.id),
                            successMessage = "হিসাব সফলভাবে সংরক্ষণ করা হয়েছে।"
                        )
                    }
                    onSuccess()
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun updateAccountingEntry(
        entry: AccountingEntry,
        ownerName: String,
        bighaCount: Double,
        kathaCount: Double,
        ratePerBigha: Double,
        totalAmount: Double,
        paidAmount: Double,
        paymentDate: String,
        note: String,
        onSuccess: () -> Unit
    ) {
        val user = _uiState.value.currentUser ?: return
        if (ownerName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "মালিকের নাম লিখুন।") }
            return
        }
        val totalKatha = (bighaCount.coerceAtLeast(0.0) * 20.0) + kathaCount.coerceAtLeast(0.0)
        if (totalKatha <= 0.0 || totalAmount <= 0.0) {
            _uiState.update { it.copy(errorMessage = "সঠিক বিঘা/কাঠা ও টাকার অঙ্ক লিখুন।") }
            return
        }

        val bighaEquivalent = ((totalKatha / 20.0) * 10000.0).roundToLong() / 10000.0
        val clampedPaid = paidAmount.coerceIn(0.0, totalAmount)
        val dueAmount = (totalAmount - clampedPaid).coerceAtLeast(0.0)
        val paymentStatus = if (dueAmount <= 0.0) "পরিশোধ" else "বাকি"
        val normalizedDate = BengaliFormatters.normalizeDateDdMmYyyy(paymentDate)

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            repository.saveRatePerBigha(user.id, ratePerBigha)
            val request = UpdateAccountingEntryRequest(
                ownerName = ownerName.trim(),
                landAmount = bighaEquivalent,
                landUnit = LandUnit.BIGHA.label,
                legacyLandColumn = (totalKatha * 100.0).roundToLong() / 100.0,
                bighaEquivalent = bighaEquivalent,
                ratePerBigha = ratePerBigha,
                totalAmount = totalAmount,
                paidAmount = clampedPaid,
                dueAmount = dueAmount,
                paymentStatus = paymentStatus,
                paymentDate = normalizedDate,
                note = note.trim()
            )
            when (val res = repository.updateAccountingEntry(entry, request)) {
                is RepoResult.Success -> {
                    _uiState.update { state ->
                        refreshClockDates(state).copy(
                            isLoading = false,
                            ratePerBigha = ratePerBigha,
                            accountingEntries = state.accountingEntries.map {
                                if (it.id == entry.id) res.data else it
                            },
                            pendingSyncCount = repository.getPendingSyncCount(user.id),
                            successMessage = "হিসাব সফলভাবে আপডেট হয়েছে।"
                        )
                    }
                    onSuccess()
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun deleteAccountingEntry(entry: AccountingEntry) {
        val userId = _uiState.value.currentUser?.id ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                refreshClockDates(state).copy(
                    isLoading = true,
                    errorMessage = null,
                    accountingEntries = state.accountingEntries.filterNot { it.id == entry.id }
                )
            }
            when (val res = repository.deleteAccountingEntry(entry)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            pendingSyncCount = repository.getPendingSyncCount(userId),
                            successMessage = "হিসাব মুছে ফেলা হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            accountingEntries = repository.getCachedAccountingEntries(userId),
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun deleteFuelEntry(fuel: FuelEntry) {
        val userId = _uiState.value.currentUser?.id ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                refreshClockDates(state).copy(
                    isLoading = true,
                    errorMessage = null,
                    fuelEntries = state.fuelEntries.filterNot { it.id == fuel.id }
                )
            }
            when (val res = repository.deleteFuelEntry(fuel)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            pendingSyncCount = repository.getPendingSyncCount(userId),
                            successMessage = "তেলের হিসাব মুছে ফেলা হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            fuelEntries = repository.getCachedFuelEntries(userId),
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun deleteLandMeasurement(measurement: LandMeasurement) {
        val userId = _uiState.value.currentUser?.id ?: return
        viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    isLoading = true,
                    errorMessage = null,
                    landMeasurements = state.landMeasurements.filterNot { it.id == measurement.id }
                )
            }
            when (val res = repository.deleteLandMeasurement(measurement)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            pendingSyncCount = repository.getPendingSyncCount(userId),
                            successMessage = "জমির পরিমাপ মুছে ফেলা হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            landMeasurements = repository.getCachedLandMeasurements(userId),
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun settleDuePayment(entry: AccountingEntry, additionalPayment: Double) {
        val userId = _uiState.value.currentUser?.id ?: return
        if (additionalPayment <= 0.0) {
            _uiState.update { it.copy(errorMessage = "সঠিক জমার পরিমাণ লিখুন।") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.settleDuePayment(entry, additionalPayment)) {
                is RepoResult.Success -> {
                    _uiState.update { state ->
                        refreshClockDates(state).copy(
                            isLoading = false,
                            accountingEntries = state.accountingEntries.map {
                                if (it.id == entry.id) res.data else it
                            },
                            pendingSyncCount = repository.getPendingSyncCount(userId),
                            successMessage = "বাকি টাকা সফলভাবে আপডেট হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun createFuelEntry(
        liters: Double,
        costAmount: Double,
        entryDate: String,
        entryTime: String,
        note: String,
        onSuccess: () -> Unit
    ) {
        val user = _uiState.value.currentUser ?: return
        if (liters <= 0.0) {
            _uiState.update { it.copy(errorMessage = "তেলের পরিমাণ (লিটার) লিখুন।") }
            return
        }
        val safeTime = entryTime.trim().ifBlank { BengaliFormatters.nowTimeFormatted() }
        val normalizedDate = BengaliFormatters.normalizeDateDdMmYyyy(entryDate)
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val request = CreateFuelRequest(
                driverId = user.id,
                driverName = user.fullName,
                liters = liters,
                costAmount = costAmount.coerceAtLeast(0.0),
                entryDate = normalizedDate,
                entryTime = safeTime,
                note = note.trim()
            )
            when (val res = repository.createFuelEntry(request)) {
                is RepoResult.Success -> {
                    _uiState.update { state ->
                        refreshClockDates(state).copy(
                            isLoading = false,
                            fuelEntries = listOf(res.data) + state.fuelEntries.filterNot { existing -> existing.id == res.data.id },
                            pendingSyncCount = repository.getPendingSyncCount(user.id),
                            successMessage = "তেলের হিসাব সংরক্ষণ করা হয়েছে।"
                        )
                    }
                    onSuccess()
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun saveLandMeasurement(
        points: List<GpsCoordinate>,
        areaKatha: Double,
        areaSqMeters: Double,
        perimeterMeters: Double,
        startedAt: String,
        endedAt: String,
        note: String,
        onSuccess: (LandMeasurement) -> Unit
    ) {
        val user = _uiState.value.currentUser ?: return
        if (points.size < 3 || areaKatha <= 0.0) {
            _uiState.update { it.copy(errorMessage = "সঠিক পরিমাপের জন্য কমপক্ষে ৩টি জিপিএস সীমানা বিন্দু প্রয়োজন।") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val request = CreateLandMeasurementRequest(
                driverId = user.id,
                driverName = user.fullName,
                driverCode = user.driverCode ?: "TR-01",
                rawMeasuredAmount = areaKatha,
                areaSqMeters = areaSqMeters,
                perimeterMeters = perimeterMeters,
                pointCount = points.size,
                boundaryPoints = points,
                startedAt = startedAt,
                endedAt = endedAt,
                measuredDate = BengaliFormatters.todayDateDdMmYyyy(),
                note = note.trim()
            )
            when (val res = repository.createLandMeasurement(request)) {
                is RepoResult.Success -> {
                    _uiState.update { state ->
                        refreshClockDates(state).copy(
                            isLoading = false,
                            landMeasurements = listOf(res.data) + state.landMeasurements.filterNot { existing -> existing.id == res.data.id },
                            pendingSyncCount = repository.getPendingSyncCount(user.id),
                            successMessage = "জমির পরিমাপ (${BengaliFormatters.formatBighaKatha(res.data.kathaEquivalent)}) সংরক্ষণ করা হয়েছে।"
                        )
                    }
                    onSuccess(res.data)
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun loadDeveloperProfile() {
        viewModelScope.launch {
            val profile = repository.getDeveloperProfile()
            _uiState.update { it.copy(developerProfile = profile) }
        }
    }

    fun uploadDeveloperPhoto(uri: Uri) {
        val currentRole = _uiState.value.currentUser?.portalRole
        if (currentRole != PortalRole.ADMIN) {
            _uiState.update { it.copy(errorMessage = "শুধুমাত্র অ্যাডমিন ডেভেলপারের ছবি পরিবর্তন করতে পারবেন।") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.uploadDeveloperPhoto(getApplication(), uri)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            developerProfile = res.data,
                            successMessage = "ডেভেলপারের ছবি সফলভাবে আপডেট হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun updateMyLocation(latitude: Double, longitude: Double, placeLabel: String) {
        val user = _uiState.value.currentUser ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.updateMyTractorLocation(user, latitude, longitude, placeLabel)) {
                is RepoResult.Success -> {
                    _uiState.update { state ->
                        val others = state.tractorLocations.filterNot { it.driverId == user.id }
                        state.copy(
                            isLoading = false,
                            tractorLocations = listOf(res.data) + others,
                            pendingSyncCount = repository.getPendingSyncCount(user.id),
                            successMessage = "ট্রাক্টরের বর্তমান অবস্থান আপডেট হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun updateMyLocationSilent(latitude: Double, longitude: Double, placeLabel: String) {
        val user = _uiState.value.currentUser ?: return
        viewModelScope.launch {
            when (val res = repository.updateMyTractorLocation(user, latitude, longitude, placeLabel)) {
                is RepoResult.Success -> {
                    _uiState.update { state ->
                        val others = state.tractorLocations.filterNot { it.driverId == user.id }
                        state.copy(
                            tractorLocations = listOf(res.data) + others,
                            pendingSyncCount = repository.getPendingSyncCount(user.id)
                        )
                    }
                }
                is RepoResult.Error -> {
                    // Silent background GPS update: keep UI undisturbed
                }
            }
        }
    }

    fun updateProfileDriverCode(newCode: String) {
        val user = _uiState.value.currentUser ?: return
        val cleaned = newCode.trim()
        if (cleaned.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            when (val res = repository.updateProfilePreferences(user.id, driverCode = cleaned)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            currentUser = res.data,
                            successMessage = "ড্রাইভার নম্বর আপডেট হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun toggleOnlineStatus(isOnline: Boolean) {
        val user = _uiState.value.currentUser ?: return
        viewModelScope.launch {
            when (val res = repository.updateProfilePreferences(user.id, isOnline = isOnline)) {
                is RepoResult.Success -> {
                    _uiState.update { it.copy(currentUser = res.data) }
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(errorMessage = res.message) }
                }
            }
        }
    }

    // --- Admin Panel ---

    fun loadAdminAccounts() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true, errorMessage = null) }
            val accountsDeferred = async { repository.getManageableAccounts() }
            val verificationDeferred = async { repository.getAllVerificationEnabled() }
            val res = accountsDeferred.await()
            val allVerify = verificationDeferred.await()
            when (res) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isRefreshing = false,
                            subscriptionClockMillis = System.currentTimeMillis(),
                            adminAccounts = res.data,
                            allVerificationEnabled = allVerify
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isRefreshing = false,
                            allVerificationEnabled = allVerify,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun toggleAllVerification(enabled: Boolean) {
        viewModelScope.launch {
            val previous = _uiState.value.allVerificationEnabled
            _uiState.update { it.copy(isLoading = true, allVerificationEnabled = enabled, errorMessage = null) }
            when (val res = repository.setAllVerificationEnabled(enabled)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            allVerificationEnabled = res.data,
                            successMessage = if (res.data) {
                                "অল ভেরিফিকেশন চালু হয়েছে — নতুন ড্রাইভার স্বয়ংক্রিয়ভাবে অনুমোদিত হবে।"
                            } else {
                                "অল ভেরিফিকেশন বন্ধ হয়েছে — নতুন অ্যাকাউন্ট অনুমোদনের অপেক্ষায় থাকবে।"
                            }
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            allVerificationEnabled = previous,
                            errorMessage = res.message
                        )
                    }
                }
            }
        }
    }

    fun updateAccountStatus(userId: String, newStatus: AccountStatus) {
        val wasPending = _uiState.value.adminAccounts
            .firstOrNull { it.id == userId }
            ?.statusEnum == AccountStatus.PENDING
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.updateAccountStatus(userId, newStatus, startFreshIfPending = wasPending)) {
                is RepoResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            adminAccounts = state.adminAccounts.map { existing ->
                                if (existing.id == userId) {
                                    res.data.copy(subscription = res.data.subscription ?: existing.subscription)
                                } else {
                                    existing
                                }
                            },
                            successMessage = "স্ট্যাটাস '${newStatus.bengaliLabel}' করা হয়েছে।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun renewUserAccount(account: UserProfile) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.renewUserSubscription(account)) {
                is RepoResult.Success -> {
                    val now = System.currentTimeMillis()
                    val snapshot = SubscriptionCalculator.evaluate(res.data, now)
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            subscriptionClockMillis = now,
                            adminAccounts = state.adminAccounts.map { existing ->
                                if (existing.id == account.id) res.data else existing
                            },
                            successMessage = "${account.fullName}-এর অ্যাকাউন্ট ১ বছরের জন্য রিনিউ হয়েছে (${snapshot.expiryDateDisplay})।"
                        )
                    }
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun updateAdminCredentials(
        newEmail: String,
        newPassword: String,
        confirmPassword: String,
        onSuccess: () -> Unit
    ) {
        val trimmedEmail = newEmail.trim()
        if (trimmedEmail.isBlank() && newPassword.isBlank()) {
            _uiState.update { it.copy(errorMessage = "নতুন অ্যাডমিন আইডি অথবা নতুন পাসওয়ার্ড লিখুন।") }
            return
        }
        if (trimmedEmail.isNotBlank() && (trimmedEmail.length < 3 || TractorRepository.normalizeAdminIdToEmail(trimmedEmail).isBlank())) {
            _uiState.update { it.copy(errorMessage = "সঠিক অ্যাডমিন আইডি (কমপক্ষে ৩ অক্ষর) অথবা ইমেইল লিখুন।") }
            return
        }
        if (newPassword.isNotBlank()) {
            if (newPassword.length < 6) {
                _uiState.update { it.copy(errorMessage = "পাসওয়ার্ড কমপক্ষে ৬ অক্ষরের হতে হবে।") }
                return
            }
            if (newPassword != confirmPassword) {
                _uiState.update { it.copy(errorMessage = "পাসওয়ার্ড দুটি মিলছে না।") }
                return
            }
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            when (val res = repository.updateAdminCredentials(trimmedEmail, newPassword)) {
                is RepoResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            currentUser = res.data,
                            successMessage = "অ্যাডমিন আইডি ও পাসওয়ার্ড সফলভাবে আপডেট হয়েছে।"
                        )
                    }
                    onSuccess()
                }
                is RepoResult.Error -> {
                    _uiState.update { it.copy(isLoading = false, errorMessage = res.message) }
                }
            }
        }
    }

    fun logout() {
        realtimeSyncJob?.cancel()
        statusPollJob?.cancel()
        viewModelScope.launch {
            repository.signOut()
            _uiState.update { state ->
                MainUiState(
                    appPhase = AppPhase.AUTH,
                    selectedAuthPortal = PortalRole.DRIVER,
                    isSignUpMode = false,
                    isBackendConfigured = repository.isBackendConfigured(),
                    isOnlineNetwork = state.isOnlineNetwork,
                    developerProfile = repository.getCachedDeveloperProfile(),
                    allVerificationEnabled = state.allVerificationEnabled,
                    ratePerBigha = 500.0
                )
            }
        }
    }
}
