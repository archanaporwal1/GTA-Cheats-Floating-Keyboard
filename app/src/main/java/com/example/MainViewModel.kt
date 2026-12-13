package com.example

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class AppTab(val label: String) {
  SETUP("Setup"),
  CHEATS("Cheats"),
  HELP("Help"),
  LEGAL("Privacy & Terms"),
}

data class SetupStatus(
  val isImeEnabled: Boolean = false,
  val isImeSelected: Boolean = false,
  val isImeBound: Boolean = false,
  val hasOverlayPermission: Boolean = false,
  val hasNotificationPermission: Boolean = true,
  val isOverlayRunning: Boolean = false,
) {
  val isReadyToPlay: Boolean
    get() = isImeEnabled && isImeSelected && hasOverlayPermission
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

  val repository = CheatRepository.getInstance(application)

  private val _showWelcome = MutableStateFlow(true)
  val showWelcome: StateFlow<Boolean> = _showWelcome.asStateFlow()

  private val _activeTab = MutableStateFlow(AppTab.SETUP)
  val activeTab: StateFlow<AppTab> = _activeTab.asStateFlow()

  private val _selectedGame = MutableStateFlow(GameTitle.SAN_ANDREAS)
  val selectedGame: StateFlow<GameTitle> = _selectedGame.asStateFlow()

  private val _selectedCategory = MutableStateFlow(CheatCategory.ALL)
  val selectedCategory: StateFlow<CheatCategory> = _selectedCategory.asStateFlow()

  private val _sandboxText = MutableStateFlow("")
  val sandboxText: StateFlow<String> = _sandboxText.asStateFlow()

  private val _systemCheckState = MutableStateFlow(readSystemSetupStatus())

  val settings: StateFlow<UserSettings> = repository.settingsFlow
  val customCheats: StateFlow<List<CheatEntry>> = repository.customCheatsFlow
  val lastDispatchResult: StateFlow<CheatDispatchResult?> = ImeBridge.lastDispatchResult

  val setupStatus: StateFlow<SetupStatus> =
    combine(_systemCheckState, OverlayBridge.isRunning, ImeBridge.isImeActive) { sys, running, imeBound ->
      sys.copy(isOverlayRunning = running, isImeBound = imeBound)
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = readSystemSetupStatus(),
    )

  init {
    refreshSetupStatus()
    viewModelScope.launch {
      delay(1800L)
      _showWelcome.value = false
    }
  }

  fun dismissWelcome() {
    _showWelcome.value = false
  }

  fun selectTab(tab: AppTab) {
    _activeTab.value = tab
  }

  fun selectGame(game: GameTitle) {
    _selectedGame.value = game
  }

  fun selectCategory(category: CheatCategory) {
    _selectedCategory.value = category
  }

  fun updateSandboxText(text: String) {
    _sandboxText.value = text
  }

  fun clearSandbox() {
    _sandboxText.value = ""
  }

  fun refreshSetupStatus() {
    _systemCheckState.value = readSystemSetupStatus()
    viewModelScope.launch {
      delay(150L)
      _systemCheckState.value = readSystemSetupStatus()
    }
  }

  fun schedulePickerRefreshPoll() {
    viewModelScope.launch {
      repeat(10) {
        delay(300L)
        refreshSetupStatus()
      }
    }
  }

  fun toggleDarkTheme() {
    repository.updateSettings { it.copy(isDarkTheme = !it.isDarkTheme) }
  }

  fun setKeystrokeDelay(delayMs: Long) {
    repository.updateSettings { it.copy(keystrokeDelayMs = delayMs) }
  }

  fun setBubbleOpacity(opacity: Float) {
    repository.updateSettings { it.copy(bubbleOpacity = opacity) }
  }

  fun setAutoMinimize(enabled: Boolean) {
    repository.updateSettings { it.copy(autoMinimizeAfterTap = enabled) }
  }

  fun setKeyDispatchProfile(profile: KeyDispatchProfile) {
    repository.updateSettings { it.copy(keyDispatchProfile = profile) }
  }

  fun addCustomCheat(label: String, description: String, code: String, category: CheatCategory) {
    repository.addCustomCheat(label, description, code, category)
  }

  fun addCustomMacro(label: String, description: String, codes: List<String>, gapMs: Long) {
    repository.addCustomMacro(label, description, codes, gapMs)
  }

  fun deleteCustomCheat(id: String) {
    repository.deleteCustomCheat(id)
  }

  fun testCheatInApp(entry: CheatEntry) {
    viewModelScope.launch {
      val currentSettings = settings.value
      val delayMs = currentSettings.keystrokeDelayMs
      val profile = currentSettings.keyDispatchProfile
      if (entry.isMacro) {
        ImeBridge.fireMacroSequence(entry.macroCodes, delayMs, entry.macroGapMs, fromOverlay = false, profile = profile)
      } else {
        ImeBridge.fireCheatSequence(entry.code, delayMs, fromOverlay = false, profile = profile)
      }
    }
  }

  private fun readSystemSetupStatus(): SetupStatus {
    val ctx = getApplication<Application>()
    val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    val enabledList = runCatching { imm?.enabledInputMethodList.orEmpty() }.getOrDefault(emptyList())
    val pkg = ctx.packageName
    val imeClassName = CheatImeService::class.java.name

    val isEnabled =
      enabledList.any { info ->
        info.packageName == pkg || info.serviceName == imeClassName
      }

    val defaultIme =
      runCatching {
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
      }.getOrDefault("")
    val isSelected =
      defaultIme.startsWith("$pkg/") || defaultIme.contains(imeClassName)

    val hasOverlay = Settings.canDrawOverlays(ctx)
    val hasNotif =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      } else {
        true
      }

    return SetupStatus(
      isImeEnabled = isEnabled,
      isImeSelected = isSelected,
      isImeBound = ImeBridge.isServiceBound(),
      hasOverlayPermission = hasOverlay,
      hasNotificationPermission = hasNotif,
      isOverlayRunning = OverlayBridge.isRunning.value,
    )
  }
}
