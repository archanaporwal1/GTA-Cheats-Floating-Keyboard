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
    return ic != null && pkg != ownPackage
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
          )
        return@withLock false
      }

      val result = service.dispatchCheatCode(clean, delayMs.coerceIn(15L, 60L), fromOverlay)
      _lastDispatchResult.value = result
      result.success
    }
  }

  suspend fun fireMacroSequence(
    codes: List<String>,
    keyDelayMs: Long = 28L,
    macroGapMs: Long = 150L,
    fromOverlay: Boolean = false,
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
          )
        return@withLock false
      }

      var allSucceeded = true
      var lastMessage = ""
      for ((index, singleCode) in cleanList.withIndex()) {
        val result = service.dispatchCheatCode(singleCode, keyDelayMs.coerceIn(15L, 60L), fromOverlay)
        if (!result.success) allSucceeded = false
        lastMessage = result.message
        if (index < cleanList.lastIndex) {
          delay(macroGapMs.coerceIn(50L, 500L))
        }
      }

      _lastDispatchResult.value =
        CheatDispatchResult(
          code = cleanList.joinToString(" + "),
          success = allSucceeded,
          message =
            if (allSucceeded) "Macro injected (${cleanList.size} cheats)"
            else lastMessage,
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
  ): CheatDispatchResult {
    ImeBridge.setInjectingInGame(true)
    var triggeredShowSelf = false
    try {
      var ic: InputConnection? = withContext(Dispatchers.Main.immediate) { currentInputConnection }
      var editorInfo: EditorInfo? = withContext(Dispatchers.Main.immediate) { currentInputEditorInfo }
      val wasShown = withContext(Dispatchers.Main.immediate) { isInputViewShown }

      // Never add focusable overlay windows over the game (doing so triggers onWindowFocusChanged(false)
      // and pauses GTA Mobile). Instead, activate the stealth 1x1 FLAG_NOT_FOCUSABLE IME window via
      // requestShowSelf(SHOW_FORCED) when injecting from the overlay so Android attaches/refreshes
      // the live game InputConnection just like Hacker's Keyboard does.
      if (ic == null || !wasShown || (fromOverlay && editorInfo?.packageName == packageName)) {
        triggeredShowSelf = true
        withContext(Dispatchers.Main.immediate) {
          forceShowImeForGame()
        }
        repeat(14) {
          delay(25L)
          ic = withContext(Dispatchers.Main.immediate) { currentInputConnection }
          editorInfo = withContext(Dispatchers.Main.immediate) { currentInputEditorInfo }
          val shownNow = withContext(Dispatchers.Main.immediate) { isInputViewShown }
          if (ic != null && shownNow && (!fromOverlay || editorInfo?.packageName != packageName)) {
            return@repeat
          }
        }
      }

      val targetPkg = editorInfo?.packageName.orEmpty()

      if (ic == null) {
        return CheatDispatchResult(
          code = code,
          success = false,
          message =
            "No game keyboard hook yet — tap game screen once (or open 'Enter Cheat Code' box in Definitive Edition) and retry",
        )
      }

      if (fromOverlay && targetPkg == packageName) {
        return CheatDispatchResult(
          code = code,
          success = false,
          message = "Switch into the GTA game window first, then tap cheat",
        )
      }

      // Let newly activated IME session & InputConnection settle before first key event
      delay(40L)

      val useTextCommit = isRealEditableField(editorInfo)
      val safeDelay = delayMs.coerceIn(15L, 60L)

      for (ch in code) {
        val activeIc = withContext(Dispatchers.Main.immediate) { currentInputConnection ?: ic }
        if (activeIc == null) break

        if (useTextCommit) {
          val committed =
            withContext(Dispatchers.Main.immediate) {
              runCatching { activeIc.commitText(ch.toString(), 1) }.getOrDefault(false)
            }
          if (!committed) {
            charToKeyCode(ch)?.let { keyCode ->
              sendHeldHardwareKey(activeIc, keyCode)
            }
          }
          delay(safeDelay)
        } else {
          val keyCode = charToKeyCode(ch) ?: continue
          sendHeldHardwareKey(activeIc, keyCode)
          delay(safeDelay)
        }
      }

      val targetHint = if (targetPkg.isNotEmpty()) " -> $targetPkg" else ""
      return CheatDispatchResult(
        code = code,
        success = true,
        message = "Injected: $code$targetHint",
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
  ) {
    val downTime = SystemClock.uptimeMillis()

    val sentDown =
      withContext(Dispatchers.Main.immediate) {
        val activeIc = currentInputConnection ?: ic
        val downEvent =
          KeyEvent(
            downTime,
            downTime,
            KeyEvent.ACTION_DOWN,
            keyCode,
            0,
            0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,
            0,
            KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
            InputDevice.SOURCE_KEYBOARD,
          )
        runCatching { activeIc.sendKeyEvent(downEvent) }.isSuccess
      }

    // Hold key pressed for 42ms so 30fps (33.3ms) GTA mobile game loops reliably sample key down
    delay(42L)

    withContext(Dispatchers.Main.immediate) {
      val activeIc = currentInputConnection ?: ic
      val upTime = SystemClock.uptimeMillis()
      val upEvent =
        KeyEvent(
          downTime,
          upTime,
          KeyEvent.ACTION_UP,
          keyCode,
          0,
          0,
          KeyCharacterMap.VIRTUAL_KEYBOARD,
          0,
          KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
          InputDevice.SOURCE_KEYBOARD,
        )
      val sentUp = runCatching { activeIc.sendKeyEvent(upEvent) }.isSuccess
      if (!sentDown && !sentUp) {
        runCatching { sendDownUpKeyEvents(keyCode) }
      }
    }
  }

  private fun sendHardwareKeyPress(ic: InputConnection, keyCode: Int) {
    val downTime = SystemClock.uptimeMillis()
    val downEvent =
      KeyEvent(
        downTime,
        downTime,
        KeyEvent.ACTION_DOWN,
        keyCode,
        0,
        0,
        KeyCharacterMap.VIRTUAL_KEYBOARD,
        0,
        KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
        InputDevice.SOURCE_KEYBOARD,
      )
    val upEvent =
      KeyEvent(
        downTime,
        downTime + 12L,
        KeyEvent.ACTION_UP,
        keyCode,
        0,
        0,
        KeyCharacterMap.VIRTUAL_KEYBOARD,
        0,
        KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
        InputDevice.SOURCE_KEYBOARD,
      )
    runCatching {
      ic.sendKeyEvent(downEvent)
      ic.sendKeyEvent(upEvent)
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
     * expose non-null inputType AND valid cursor selection bounds (>= 0), whereas native game loops
     * (SurfaceView / NVEventQueueActivity / SDLActivity) either report TYPE_NULL or -1 selection.
     */
    fun isRealEditableField(editorInfo: EditorInfo?): Boolean {
      if (editorInfo == null) return false
      val hasInputClass = (editorInfo.inputType and InputType.TYPE_MASK_CLASS) != 0
      return editorInfo.inputType != InputType.TYPE_NULL &&
        hasInputClass &&
        editorInfo.initialSelStart >= 0 &&
        editorInfo.initialSelEnd >= 0
    }
  }
}
