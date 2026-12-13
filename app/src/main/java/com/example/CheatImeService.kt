package com.example

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

data class CheatDispatchResult(
  val code: String,
  val success: Boolean,
  val message: String,
  val modeLabel: String = "KEY",
  val isTextBoxTarget: Boolean = false,
  val timestampMs: Long = System.currentTimeMillis(),
)

object ImeBridge {

  private val dispatchMutex = Mutex()

  private val _isImeActive = MutableStateFlow(false)
  val isImeActive: StateFlow<Boolean> = _isImeActive.asStateFlow()

  private val _isInjectingInGame = MutableStateFlow(false)
  val isInjectingInGame: StateFlow<Boolean> = _isInjectingInGame.asStateFlow()

  private val _isStealthWarmup = MutableStateFlow(false)
  val isStealthWarmup: StateFlow<Boolean> = _isStealthWarmup.asStateFlow()

  val isStealthActive: Boolean
    get() = _isInjectingInGame.value || _isStealthWarmup.value

  private val _lastDispatchResult = MutableStateFlow<CheatDispatchResult?>(null)
  val lastDispatchResult: StateFlow<CheatDispatchResult?> = _lastDispatchResult.asStateFlow()

  @Volatile
  private var activeServiceRef: WeakReference<CheatImeService>? = null

  internal fun setActiveService(service: CheatImeService?) {
    activeServiceRef = service?.let { WeakReference(it) }
    _isImeActive.value = service != null
  }

  internal fun getActiveService(): CheatImeService? = activeServiceRef?.get()

  fun isServiceBound(): Boolean = getActiveService() != null

  internal fun markImeConnected(connected: Boolean) {
    _isImeActive.value = connected
  }

  internal fun setInjectingInGame(active: Boolean) {
    _isInjectingInGame.value = active
  }

  fun setStealthWarmup(active: Boolean) {
    _isStealthWarmup.value = active
  }

  fun hasGameConnection(ownPackage: String): Boolean {
    val service = getActiveService() ?: return false
    val ic = service.currentInputConnection ?: return false
    val pkg = service.currentInputEditorInfo?.packageName
    return pkg != null && pkg != ownPackage
  }

  fun hasRealTextBoxConnection(ownPackage: String): Boolean {
    val service = getActiveService() ?: return false
    if (service.currentInputConnection == null) return false
    val info = service.currentInputEditorInfo ?: return false
    return info.packageName != ownPackage && CheatImeService.isRealEditableField(info)
  }

  fun currentTargetPackage(): String? =
    getActiveService()?.currentInputEditorInfo?.packageName

  fun showInteractiveKeyboard(): Boolean {
    val service = getActiveService() ?: return false
    _isInjectingInGame.value = false
    _isStealthWarmup.value = false
    service.showInteractiveKeyboardNow()
    return true
  }

  suspend fun fireCheatSequence(
    code: String,
    delayMs: Long = 35L,
    fromOverlay: Boolean = false,
    profile: KeyDispatchProfile = KeyDispatchProfile.AUTO_HARDWARE,
  ): Boolean {
    val clean = CheatRepository.sanitizeCheatCode(code)
    if (clean.isEmpty()) return false

    return dispatchMutex.withLock {
      val service = getActiveService()
      if (service == null) {
        _lastDispatchResult.value =
          CheatDispatchResult(
            code = clean,
            success = false,
            message = "Keyboard engine sleeping — tap 'WAKE' in menu or open GTA Cheats-YV once",
            modeLabel = profile.shortLabel,
          )
        return@withLock false
      }

      val result =
        service.dispatchCheatCode(
          code = clean,
          delayMs = delayMs.coerceIn(15L, 60L),
          fromOverlay = fromOverlay,
          profile = profile,
        )
      _lastDispatchResult.value = result
      result.success
    }
  }

  suspend fun fireMacroSequence(
    codes: List<String>,
    keyDelayMs: Long = 35L,
    macroGapMs: Long = 150L,
    fromOverlay: Boolean = false,
    profile: KeyDispatchProfile = KeyDispatchProfile.AUTO_HARDWARE,
  ): Boolean {
    val cleanList = codes.map { CheatRepository.sanitizeCheatCode(it) }.filter { it.isNotEmpty() }
    if (cleanList.isEmpty()) return false

    return dispatchMutex.withLock {
      val service = getActiveService()
      if (service == null) {
        _lastDispatchResult.value =
          CheatDispatchResult(
            code = cleanList.joinToString("+"),
            success = false,
            message = "Keyboard engine sleeping — tap 'WAKE' in menu or open GTA Cheats-YV once",
            modeLabel = profile.shortLabel,
          )
        return@withLock false
      }

      var allSucceeded = true
      var lastMessage = ""
      var lastMode = profile.shortLabel
      var lastTextBox = false
      for ((index, singleCode) in cleanList.withIndex()) {
        val result =
          service.dispatchCheatCode(
            code = singleCode,
            delayMs = keyDelayMs.coerceIn(15L, 60L),
            fromOverlay = fromOverlay,
            profile = profile,
          )
        if (!result.success) allSucceeded = false
        lastMessage = result.message
        lastMode = result.modeLabel
        lastTextBox = result.isTextBoxTarget
        if (index < cleanList.lastIndex) {
          delay(macroGapMs.coerceIn(50L, 500L))
        }
      }

      _lastDispatchResult.value =
        CheatDispatchResult(
          code = cleanList.joinToString(" + "),
          success = allSucceeded,
          message =
            if (allSucceeded) "Macro sent ($lastMode, ${cleanList.size} cheats)"
            else lastMessage,
          modeLabel = lastMode,
          isTextBoxTarget = lastTextBox,
        )
      allSucceeded
    }
  }
}

class CheatImeService : InputMethodService() {

  private var showDigitsRow = false
  private var keyboardContainer: LinearLayout? = null

  override fun onCreate() {
    super.onCreate()
    ImeBridge.setActiveService(this)
    ImeBridge.markImeConnected(true)
  }

  override fun onDestroy() {
    if (ImeBridge.getActiveService() === this) {
      ImeBridge.setActiveService(null)
    }
    ImeBridge.setInjectingInGame(false)
    ImeBridge.setStealthWarmup(false)
    ImeBridge.markImeConnected(false)
    keyboardContainer = null
    super.onDestroy()
  }

  override fun onBindInput() {
    super.onBindInput()
    ImeBridge.setActiveService(this)
    ImeBridge.markImeConnected(true)
  }

  override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
    super.onStartInput(attribute, restarting)
    ImeBridge.setActiveService(this)
    ImeBridge.markImeConnected(true)
  }

  override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
    super.onStartInputView(info, restarting)
    val root = keyboardContainer ?: return
    if (ImeBridge.isStealthActive) {
      renderStealthGameView(root)
    } else {
      rebuildKeyboardRows(root)
    }
  }

  override fun onEvaluateFullscreenMode(): Boolean = false

  override fun onEvaluateInputViewShown(): Boolean {
    if (ImeBridge.isStealthActive) {
      return true
    }
    return super.onEvaluateInputViewShown()
  }

  override fun onComputeInsets(outInsets: Insets) {
    super.onComputeInsets(outInsets)
    if (ImeBridge.isStealthActive) {
      outInsets.contentTopInsets = outInsets.visibleTopInsets
      outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
      outInsets.touchableRegion.setEmpty()
    }
  }

  override fun onCreateInputView(): View {
    val root =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.parseColor("#0D1117"))
        setPadding(dp(6), dp(8), dp(6), dp(10))
        layoutParams =
          FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
          )
      }
    keyboardContainer = root
    if (ImeBridge.isStealthActive) {
      renderStealthGameView(root)
    } else {
      rebuildKeyboardRows(root)
    }
    return root
  }

  suspend fun dispatchCheatCode(
    code: String,
    delayMs: Long,
    fromOverlay: Boolean = false,
    profile: KeyDispatchProfile = KeyDispatchProfile.AUTO_HARDWARE,
  ): CheatDispatchResult {
    ImeBridge.setInjectingInGame(true)
    var triggeredShowSelf = false
    try {
      var ic: InputConnection? = withContext(Dispatchers.Main.immediate) { currentInputConnection }
      var editorInfo: EditorInfo? = withContext(Dispatchers.Main.immediate) { currentInputEditorInfo }
      val attachedToOwnApp = fromOverlay && editorInfo?.packageName == packageName

      // Only request an invisible 1x1 IME wake when we don't already hold a live InputConnection
      // to the foreground game. When ic is already bound to the game, dispatching straight over ic
      // avoids Android 12+ SoftInputWindow / WindowInsets churn over immersive gameplay.
      if (ic == null || attachedToOwnApp) {
        triggeredShowSelf = true
        withContext(Dispatchers.Main.immediate) {
          forceShowImeForGame()
        }
        repeat(14) {
          delay(25L)
          ic = withContext(Dispatchers.Main.immediate) { currentInputConnection }
          editorInfo = withContext(Dispatchers.Main.immediate) { currentInputEditorInfo }
          if (ic != null && (!fromOverlay || editorInfo?.packageName != packageName)) {
            return@repeat
          }
        }
        delay(40L)
      }

      val targetPkg = editorInfo?.packageName.orEmpty()

      if (ic == null) {
        return CheatDispatchResult(
          code = code,
          success = false,
          message =
            "No game keyboard hook yet — tap game screen once (or open 'Enter Cheat Code' box in Definitive Edition) and retry",
          modeLabel = profile.shortLabel,
        )
      }

      if (fromOverlay && targetPkg == packageName) {
        return CheatDispatchResult(
          code = code,
          success = false,
          message = "Switch into the GTA game window first, then tap cheat",
          modeLabel = profile.shortLabel,
        )
      }

      val isTextFieldTarget = isRealEditableField(editorInfo)
      val useTextCommit =
        when (profile) {
          KeyDispatchProfile.TEXT_BOX -> true
          KeyDispatchProfile.UPPERCASE_SHIFT -> false
          KeyDispatchProfile.LEGACY_IME_KEYS -> false
          KeyDispatchProfile.AUTO_HARDWARE -> isTextFieldTarget
        }
      val useLegacyImeKeys = profile == KeyDispatchProfile.LEGACY_IME_KEYS
      val metaState =
        if (profile == KeyDispatchProfile.UPPERCASE_SHIFT) {
          KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        } else {
          0
        }
      val resolvedMode =
        when {
          useTextCommit -> "TXT"
          useLegacyImeKeys -> "IME"
          metaState != 0 -> "CAPS"
          else -> "KEY"
        }

      val safeDelay = delayMs.coerceIn(15L, 60L)
      var acceptedChars = 0
      var attemptedChars = 0

      for (ch in code) {
        val activeIc = withContext(Dispatchers.Main.immediate) { currentInputConnection ?: ic }
        if (activeIc == null) break

        if (useTextCommit) {
          attemptedChars++
          val committed =
            withContext(Dispatchers.Main.immediate) {
              runCatching { activeIc.commitText(ch.toString(), 1) }.getOrDefault(false)
            }
          if (committed) {
            acceptedChars++
          } else {
            val keyCode = charToKeyCode(ch)
            if (keyCode != null && sendHeldHardwareKey(activeIc, keyCode, metaState)) {
              acceptedChars++
            }
          }
          delay(safeDelay)
        } else if (useLegacyImeKeys) {
          val keyCode = charToKeyCode(ch) ?: continue
          attemptedChars++
          val dispatched =
            withContext(Dispatchers.Main.immediate) {
              runCatching { sendDownUpKeyEvents(keyCode) }.isSuccess
            }
          if (dispatched) acceptedChars++
          delay(safeDelay)
        } else {
          val keyCode = charToKeyCode(ch) ?: continue
          attemptedChars++
          if (sendHeldHardwareKey(activeIc, keyCode, metaState)) {
            acceptedChars++
          }
          delay(safeDelay)
        }
      }

      val targetHint = if (targetPkg.isNotEmpty()) " -> $targetPkg" else ""
      if (attemptedChars > 0 && acceptedChars == 0) {
        val targetName = targetPkg.substringAfterLast('.').ifEmpty { "Game" }
        return CheatDispatchResult(
          code = code,
          success = false,
          message =
            "$targetName rejected software IME keys ($resolvedMode). Switch mode (KEY/CAPS/IME) or use Definitive Edition 'Enter Cheat Code' box / physical keyboard.",
          modeLabel = resolvedMode,
          isTextBoxTarget = isTextFieldTarget,
        )
      }

      return CheatDispatchResult(
        code = code,
        success = true,
        message =
          if (isTextFieldTarget) "Typed [$resolvedMode]: $code$targetHint"
          else "Sent [$resolvedMode]: $code$targetHint",
        modeLabel = resolvedMode,
        isTextBoxTarget = isTextFieldTarget,
      )
    } finally {
      if (triggeredShowSelf) {
        withContext(Dispatchers.Main.immediate) {
          runCatching { requestHideSelf(0) }
        }
      }
      ImeBridge.setInjectingInGame(false)
    }
  }

  private suspend fun sendHeldHardwareKey(
    ic: InputConnection,
    keyCode: Int,
    metaState: Int = 0,
  ): Boolean {
    val downTime = SystemClock.uptimeMillis()

    val sentDown =
      withContext(Dispatchers.Main.immediate) {
        val activeIc = currentInputConnection ?: ic
        val downEvent =
          buildHardwareKeyEvent(
            downTime = downTime,
            eventTime = downTime,
            action = KeyEvent.ACTION_DOWN,
            keyCode = keyCode,
            metaState = metaState,
          )
        runCatching { activeIc.sendKeyEvent(downEvent) }.getOrDefault(false)
      }

    // Hold key pressed for 42ms so 30fps (33.3ms) GTA mobile game loops reliably sample key down
    delay(42L)

    val sentUp =
      withContext(Dispatchers.Main.immediate) {
        val activeIc = currentInputConnection ?: ic
        val upTime = SystemClock.uptimeMillis()
        val upEvent =
          buildHardwareKeyEvent(
            downTime = downTime,
            eventTime = upTime,
            action = KeyEvent.ACTION_UP,
            keyCode = keyCode,
            metaState = metaState,
          )
        runCatching { activeIc.sendKeyEvent(upEvent) }.getOrDefault(false)
      }

    if (!sentDown && !sentUp) {
      runCatching {
        withContext(Dispatchers.Main.immediate) {
          sendDownUpKeyEvents(keyCode)
        }
      }
      return false
    }
    return true
  }

  private fun sendHardwareKeyPress(ic: InputConnection, keyCode: Int) {
    val profile = CheatRepository.getInstance(this).settingsFlow.value.keyDispatchProfile
    val metaState =
      if (profile == KeyDispatchProfile.UPPERCASE_SHIFT) {
        KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
      } else {
        0
      }
    val downTime = SystemClock.uptimeMillis()
    val downEvent =
      buildHardwareKeyEvent(
        downTime = downTime,
        eventTime = downTime,
        action = KeyEvent.ACTION_DOWN,
        keyCode = keyCode,
        metaState = metaState,
      )
    val upEvent =
      buildHardwareKeyEvent(
        downTime = downTime,
        eventTime = downTime + 12L,
        action = KeyEvent.ACTION_UP,
        keyCode = keyCode,
        metaState = metaState,
      )
    runCatching {
      ic.sendKeyEvent(downEvent)
      ic.sendKeyEvent(upEvent)
    }.onFailure {
      runCatching { sendDownUpKeyEvents(keyCode) }
    }
  }

  fun showInteractiveKeyboardNow() {
    keyboardContainer?.let { rebuildKeyboardRows(it) }
    forceShowImeForGame()
  }

  private fun forceShowImeForGame() {
    runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        @Suppress("DEPRECATION")
        requestShowSelf(InputMethodManager.SHOW_FORCED)
      } else {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        @Suppress("DEPRECATION")
        imm?.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
      }
    }
  }

  /**
   * Preserves InputMethodService's FrameLayout.LayoutParams instance instead of replacing it
   * with ViewGroup.LayoutParams (which throws ClassCastException inside FrameLayout).
   */
  private fun updateRootLayoutSize(root: LinearLayout, width: Int, height: Int) {
    val existing = root.layoutParams
    if (existing != null) {
      existing.width = width
      existing.height = height
      root.layoutParams = existing
    } else {
      root.layoutParams = FrameLayout.LayoutParams(width, height)
    }
  }

  private fun renderStealthGameView(root: LinearLayout) {
    root.removeAllViews()
    root.setBackgroundColor(Color.TRANSPARENT)
    root.setPadding(0, 0, 0, 0)
    updateRootLayoutSize(root, 1, 1)
    root.addView(
      View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, 1)
      }
    )
  }

  private fun rebuildKeyboardRows(root: LinearLayout) {
    root.removeAllViews()
    root.setBackgroundColor(Color.parseColor("#0D1117"))
    root.setPadding(dp(6), dp(8), dp(6), dp(10))
    updateRootLayoutSize(
      root,
      ViewGroup.LayoutParams.MATCH_PARENT,
      ViewGroup.LayoutParams.WRAP_CONTENT,
    )

    val topBar =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), dp(6))
      }

    val brandBadge =
      TextView(this).apply {
        text = "GTA CHEATS-YV IME"
        setTextColor(Color.parseColor("#00E676"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = Typeface.DEFAULT_BOLD
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
      }

    val modeToggleBtn =
      createUtilityButton(if (showDigitsRow) "ABC" else "123") {
        showDigitsRow = !showDigitsRow
        rebuildKeyboardRows(root)
      }

    val switchKeyboardBtn =
      createUtilityButton("Switch Keyboard", accent = true) {
        runCatching {
          val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
          imm?.showInputMethodPicker()
        }
      }

    val hideBtn =
      createUtilityButton("Hide") {
        runCatching { requestHideSelf(0) }
      }

    topBar.addView(brandBadge)
    topBar.addView(modeToggleBtn)
    topBar.addView(switchKeyboardBtn)
    topBar.addView(hideBtn)
    root.addView(topBar)

    if (showDigitsRow) {
      root.addView(buildKeyRow(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")))
    }
    root.addView(buildKeyRow(listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P")))
    root.addView(buildKeyRow(listOf("A", "S", "D", "F", "G", "H", "J", "K", "L"), horizontalPadDp = 14))
    root.addView(buildBottomAlphaRow())
    root.addView(buildSpaceEnterRow())
  }

  private fun buildKeyRow(keys: List<String>, horizontalPadDp: Int = 0): LinearLayout {
    return LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER
      setPadding(dp(horizontalPadDp), dp(2), dp(horizontalPadDp), dp(2))
      keys.forEach { label ->
        addView(
          createKeyButton(label, weight = 1f) {
            val ch = label.firstOrNull() ?: return@createKeyButton
            charToKeyCode(ch)?.let { keyCode ->
              val ic = currentInputConnection
              if (ic != null) sendHardwareKeyPress(ic, keyCode)
              else runCatching { sendDownUpKeyEvents(keyCode) }
            }
          }
        )
      }
    }
  }

  private fun buildBottomAlphaRow(): LinearLayout {
    return LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER
      setPadding(dp(2), dp(2), dp(2), dp(2))

      listOf("Z", "X", "C", "V", "B", "N", "M").forEach { label ->
        addView(
          createKeyButton(label, weight = 1f) {
            val ch = label.first()
            charToKeyCode(ch)?.let { keyCode ->
              val ic = currentInputConnection
              if (ic != null) sendHardwareKeyPress(ic, keyCode)
              else runCatching { sendDownUpKeyEvents(keyCode) }
            }
          }
        )
      }

      addView(
        createKeyButton("⌫", weight = 1.5f, isSpecial = true) {
          val ic = currentInputConnection
          if (ic != null) sendHardwareKeyPress(ic, KeyEvent.KEYCODE_DEL)
          else runCatching { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }
        }
      )
    }
  }

  private fun buildSpaceEnterRow(): LinearLayout {
    return LinearLayout(this).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER
      setPadding(dp(2), dp(3), dp(2), 0)

      addView(
        createKeyButton("SWITCH TO GBOARD / SYSTEM", weight = 2.2f, isSpecial = true) {
          runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
          }
        }
      )
      addView(
        createKeyButton("SPACE", weight = 2.4f) {
          val ic = currentInputConnection
          if (ic != null) sendHardwareKeyPress(ic, KeyEvent.KEYCODE_SPACE)
          else runCatching { sendDownUpKeyEvents(KeyEvent.KEYCODE_SPACE) }
        }
      )
      addView(
        createKeyButton("ENTER", weight = 1.3f, isAccent = true) {
          val ic = currentInputConnection
          if (ic != null) sendHardwareKeyPress(ic, KeyEvent.KEYCODE_ENTER)
          else runCatching { sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER) }
        }
      )
    }
  }

  private fun createKeyButton(
    label: String,
    weight: Float,
    isSpecial: Boolean = false,
    isAccent: Boolean = false,
    onClick: () -> Unit,
  ): Button {
    val bgColor =
      when {
        isAccent -> Color.parseColor("#00E676")
        isSpecial -> Color.parseColor("#1D2633")
        else -> Color.parseColor("#161D27")
      }
    val textColor = if (isAccent) Color.parseColor("#042111") else Color.parseColor("#F0F4F8")
    val shape =
      GradientDrawable().apply {
        cornerRadius = dp(7).toFloat()
        setColor(bgColor)
        setStroke(dp(1), Color.parseColor("#2A3648"))
      }

    return Button(this).apply {
      text = label
      isAllCaps = false
      setTextColor(textColor)
      setTextSize(TypedValue.COMPLEX_UNIT_SP, if (label.length > 5) 10.5f else 14f)
      typeface = Typeface.DEFAULT_BOLD
      background = shape
      minHeight = 0
      minimumHeight = 0
      minWidth = 0
      minimumWidth = 0
      setPadding(dp(4), dp(10), dp(4), dp(10))
      layoutParams =
        LinearLayout.LayoutParams(0, dp(42), weight).apply {
          setMargins(dp(2), dp(2), dp(2), dp(2))
        }
      setOnClickListener { onClick() }
    }
  }

  private fun createUtilityButton(
    label: String,
    accent: Boolean = false,
    onClick: () -> Unit,
  ): TextView {
    val bg =
      GradientDrawable().apply {
        cornerRadius = dp(8).toFloat()
        setColor(
          if (accent) Color.parseColor("#0B3B24") else Color.parseColor("#1A2330")
        )
        setStroke(
          dp(1),
          if (accent) Color.parseColor("#00E676") else Color.parseColor("#2D3B4E"),
        )
      }
    return TextView(this).apply {
      text = label
      setTextColor(
        if (accent) Color.parseColor("#79FFB3") else Color.parseColor("#D2DCE8")
      )
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
      typeface = Typeface.DEFAULT_BOLD
      background = bg
      setPadding(dp(10), dp(6), dp(10), dp(6))
      layoutParams =
        LinearLayout.LayoutParams(
          LinearLayout.LayoutParams.WRAP_CONTENT,
          LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
          marginStart = dp(6)
        }
      setOnClickListener { onClick() }
    }
  }

  private fun dp(value: Int): Int =
    TypedValue.applyDimension(
      TypedValue.COMPLEX_UNIT_DIP,
      value.toFloat(),
      resources.displayMetrics,
    ).toInt()

  companion object {
    private val CLASSIC_GAME_PACKAGES =
      setOf(
        "com.rockstar.gta3",
        "com.rockstar.gtavc",
        "com.rockstargames.gtavc",
        "com.rockstar.gtasa",
        "com.rockstargames.gtasa",
        "com.rockstar.gtactw",
        "com.rockstargames.gtactw",
        "com.rockstargames.gtalcs",
      )

    fun isClassicGamePackage(packageName: String?): Boolean {
      val pkg = packageName?.lowercase().orEmpty()
      if (pkg.isEmpty()) return false
      if (pkg.endsWith(".de") || pkg.startsWith("com.netflix.")) return false
      return pkg in CLASSIC_GAME_PACKAGES || pkg.startsWith("com.wardrumstudios.")
    }

    fun buildHardwareKeyEvent(
      downTime: Long,
      eventTime: Long,
      action: Int,
      keyCode: Int,
      metaState: Int = 0,
    ): KeyEvent {
      // Omit FLAG_SOFT_KEYBOARD so native game loops / NvEventQueueActivity treat this as a
      // physical keyboard event rather than filtering it out as soft-keyboard text.
      return KeyEvent(
        downTime,
        eventTime,
        action,
        keyCode,
        0,
        metaState,
        KeyCharacterMap.VIRTUAL_KEYBOARD,
        linuxScanCodeFor(keyCode),
        0,
        InputDevice.SOURCE_KEYBOARD,
      )
    }

    fun linuxScanCodeFor(keyCode: Int): Int =
      when (keyCode) {
        KeyEvent.KEYCODE_A -> 30
        KeyEvent.KEYCODE_B -> 48
        KeyEvent.KEYCODE_C -> 46
        KeyEvent.KEYCODE_D -> 32
        KeyEvent.KEYCODE_E -> 18
        KeyEvent.KEYCODE_F -> 33
        KeyEvent.KEYCODE_G -> 34
        KeyEvent.KEYCODE_H -> 35
        KeyEvent.KEYCODE_I -> 23
        KeyEvent.KEYCODE_J -> 36
        KeyEvent.KEYCODE_K -> 37
        KeyEvent.KEYCODE_L -> 38
        KeyEvent.KEYCODE_M -> 50
        KeyEvent.KEYCODE_N -> 49
        KeyEvent.KEYCODE_O -> 24
        KeyEvent.KEYCODE_P -> 25
        KeyEvent.KEYCODE_Q -> 16
        KeyEvent.KEYCODE_R -> 19
        KeyEvent.KEYCODE_S -> 31
        KeyEvent.KEYCODE_T -> 20
        KeyEvent.KEYCODE_U -> 22
        KeyEvent.KEYCODE_V -> 47
        KeyEvent.KEYCODE_W -> 17
        KeyEvent.KEYCODE_X -> 45
        KeyEvent.KEYCODE_Y -> 21
        KeyEvent.KEYCODE_Z -> 44
        KeyEvent.KEYCODE_0 -> 11
        KeyEvent.KEYCODE_1 -> 2
        KeyEvent.KEYCODE_2 -> 3
        KeyEvent.KEYCODE_3 -> 4
        KeyEvent.KEYCODE_4 -> 5
        KeyEvent.KEYCODE_5 -> 6
        KeyEvent.KEYCODE_6 -> 7
        KeyEvent.KEYCODE_7 -> 8
        KeyEvent.KEYCODE_8 -> 9
        KeyEvent.KEYCODE_9 -> 10
        KeyEvent.KEYCODE_SPACE -> 57
        KeyEvent.KEYCODE_ENTER -> 28
        KeyEvent.KEYCODE_DEL -> 14
        else -> 0
      }

    fun charToKeyCode(ch: Char): Int? {
      val upper = ch.uppercaseChar()
      return when (upper) {
        in 'A'..'Z' -> KeyEvent.KEYCODE_A + (upper - 'A')
        in '0'..'9' -> KeyEvent.KEYCODE_0 + (upper - '0')
        else -> null
      }
    }

    /**
     * Real editable text boxes (Compose TextField, Android EditText, Definitive Edition cheat dialog)
     * expose non-null inputType AND valid cursor selection bounds (>= 0), whereas classic native
     * mobile GTA ports (NvEventQueueActivity / SurfaceView) must always receive raw KeyEvents.
     */
    fun isRealEditableField(editorInfo: EditorInfo?): Boolean {
      if (editorInfo == null) return false
      if (isClassicGamePackage(editorInfo.packageName)) return false
      val hasInputClass = (editorInfo.inputType and InputType.TYPE_MASK_CLASS) != 0
      return editorInfo.inputType != InputType.TYPE_NULL &&
        hasInputClass &&
        editorInfo.initialSelStart >= 0 &&
        editorInfo.initialSelEnd >= 0
    }
  }
}
