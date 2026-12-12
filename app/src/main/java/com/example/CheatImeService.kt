package com.example

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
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

  private val _isHandshakeInProgress = MutableStateFlow(false)
  val isHandshakeInProgress: StateFlow<Boolean> = _isHandshakeInProgress.asStateFlow()

  private val _lastDispatchResult = MutableStateFlow<CheatDispatchResult?>(null)
  val lastDispatchResult: StateFlow<CheatDispatchResult?> = _lastDispatchResult.asStateFlow()

  @Volatile
  internal var activeService: CheatImeService? = null

  @Volatile
  var requestFocusHandshake: (suspend () -> Unit)? = null

  internal fun markImeConnected(connected: Boolean) {
    _isImeActive.value = connected
  }

  suspend fun fireCheatSequence(code: String, delayMs: Long = 18L): Boolean {
    val clean = CheatRepository.sanitizeCheatCode(code)
    if (clean.isEmpty()) return false

    return dispatchMutex.withLock {
      val service = activeService
      if (service == null) {
        _lastDispatchResult.value =
          CheatDispatchResult(
            code = clean,
            success = false,
            message = "Select GTA Cheats-YV Keyboard first",
          )
        return@withLock false
      }

      val ok = service.dispatchCheatCode(clean, delayMs.coerceIn(10L, 50L))
      _lastDispatchResult.value =
        CheatDispatchResult(
          code = clean,
          success = ok,
          message =
            if (ok) "Injected: $clean"
            else "No active input target — tap game screen or sandbox",
        )
      ok
    }
  }

  suspend fun fireMacroSequence(
    codes: List<String>,
    keyDelayMs: Long = 18L,
    macroGapMs: Long = 150L,
  ): Boolean {
    val cleanList = codes.map { CheatRepository.sanitizeCheatCode(it) }.filter { it.isNotEmpty() }
    if (cleanList.isEmpty()) return false

    return dispatchMutex.withLock {
      val service = activeService
      if (service == null) {
        _lastDispatchResult.value =
          CheatDispatchResult(
            code = cleanList.joinToString("+"),
            success = false,
            message = "Select GTA Cheats-YV Keyboard first",
          )
        return@withLock false
      }

      var allSucceeded = true
      for ((index, singleCode) in cleanList.withIndex()) {
        val ok = service.dispatchCheatCode(singleCode, keyDelayMs.coerceIn(10L, 50L))
        if (!ok) allSucceeded = false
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
            else "Macro sent with fallback — verify game focus",
        )
      allSucceeded
    }
  }

  internal fun setHandshakeInProgress(active: Boolean) {
    _isHandshakeInProgress.value = active
  }
}

class CheatImeService : InputMethodService() {

  private var showDigitsRow = false
  private var keyboardContainer: LinearLayout? = null
  @Volatile private var handshakeSuppressUntilMs: Long = 0L

  override fun onCreate() {
    super.onCreate()
    ImeBridge.activeService = this
    ImeBridge.markImeConnected(true)
  }

  override fun onDestroy() {
    if (ImeBridge.activeService === this) {
      ImeBridge.activeService = null
    }
    ImeBridge.markImeConnected(false)
    super.onDestroy()
  }

  override fun onBindInput() {
    super.onBindInput()
    ImeBridge.activeService = this
    ImeBridge.markImeConnected(true)
  }

  override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
    super.onStartInput(attribute, restarting)
    ImeBridge.activeService = this
    ImeBridge.markImeConnected(true)
  }

  override fun onEvaluateFullscreenMode(): Boolean = false

  override fun onEvaluateInputViewShown(): Boolean {
    // Keep soft QWERTY hidden while floating overlay runs its focus handshake
    if (ImeBridge.isHandshakeInProgress.value || SystemClock.uptimeMillis() < handshakeSuppressUntilMs) {
      return false
    }
    return super.onEvaluateInputViewShown()
  }

  override fun onCreateInputView(): View {
    val root =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.parseColor("#0D1117"))
        setPadding(dp(6), dp(8), dp(6), dp(10))
      }
    keyboardContainer = root
    rebuildKeyboardRows(root)
    return root
  }

  suspend fun dispatchCheatCode(code: String, delayMs: Long): Boolean {
    var ic: InputConnection? = withContext(Dispatchers.Main.immediate) { currentInputConnection }

    // Focus Handshake Fix: when modern GTA mobile ports hide standard EditTexts,
    // temporarily request a 40ms focusable handshake from FloatingOverlayService
    if (ic == null) {
      val handshake = ImeBridge.requestFocusHandshake
      if (handshake != null) {
        ImeBridge.setHandshakeInProgress(true)
        handshakeSuppressUntilMs = SystemClock.uptimeMillis() + 350L
        try {
          handshake.invoke()
          repeat(6) {
            delay(20L)
            ic = withContext(Dispatchers.Main.immediate) { currentInputConnection }
            if (ic != null) return@repeat
          }
        } finally {
          ImeBridge.setHandshakeInProgress(false)
        }
      }
    }

    val safeDelay = delayMs.coerceIn(10L, 50L)
    var dispatchedAny = false

    for (ch in code) {
      val keyCode = charToKeyCode(ch) ?: continue
      val sent =
        withContext(Dispatchers.Main.immediate) {
          val activeIc = currentInputConnection ?: ic
          if (activeIc != null) {
            sendHardwareKeyPress(activeIc, keyCode)
          } else {
            // Fallback dispatch through InputMethodService
            sendDownUpKeyEvents(keyCode)
            false
          }
        }
      if (sent) dispatchedAny = true
      delay(safeDelay)
    }

    return dispatchedAny || (ic != null)
  }

  private fun sendHardwareKeyPress(ic: InputConnection, keyCode: Int): Boolean {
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
      )
    val upEvent =
      KeyEvent(
        downTime,
        downTime + 2L,
        KeyEvent.ACTION_UP,
        keyCode,
        0,
        0,
        KeyCharacterMap.VIRTUAL_KEYBOARD,
        0,
        KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
      )
    val downOk = ic.sendKeyEvent(downEvent)
    val upOk = ic.sendKeyEvent(upEvent)
    return downOk && upOk
  }

  private fun rebuildKeyboardRows(root: LinearLayout) {
    root.removeAllViews()

    // Compact top utility strip with quick IME switcher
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
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
      }

    val hideBtn =
      createUtilityButton("Hide") {
        requestHideSelf(0)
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
              else sendDownUpKeyEvents(keyCode)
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
              else sendDownUpKeyEvents(keyCode)
            }
          }
        )
      }

      addView(
        createKeyButton("⌫", weight = 1.5f, isSpecial = true) {
          val ic = currentInputConnection
          if (ic != null) sendHardwareKeyPress(ic, KeyEvent.KEYCODE_DEL)
          else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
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
          val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
          imm?.showInputMethodPicker()
        }
      )
      addView(
        createKeyButton("SPACE", weight = 2.4f) {
          val ic = currentInputConnection
          if (ic != null) sendHardwareKeyPress(ic, KeyEvent.KEYCODE_SPACE)
          else sendDownUpKeyEvents(KeyEvent.KEYCODE_SPACE)
        }
      )
      addView(
        createKeyButton("ENTER", weight = 1.3f, isAccent = true) {
          val ic = currentInputConnection
          if (ic != null) sendHardwareKeyPress(ic, KeyEvent.KEYCODE_ENTER)
          else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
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
  }
}
