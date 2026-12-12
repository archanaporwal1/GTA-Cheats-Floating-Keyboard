package com.example

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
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

  private val _lastDispatchResult = MutableStateFlow<CheatDispatchResult?>(null)
  val lastDispatchResult: StateFlow<CheatDispatchResult?> = _lastDispatchResult.asStateFlow()

  @Volatile
  private var activeServiceRef: WeakReference<CheatImeService>? = null

  internal fun setActiveService(service: CheatImeService?) {
    activeServiceRef = service?.let { WeakReference(it) }
  }

  internal fun getActiveService(): CheatImeService? = activeServiceRef?.get()

  @Volatile
  var requestFocusHandshake: (suspend () -> Unit)? = null

  internal fun markImeConnected(connected: Boolean) {
    _isImeActive.value = connected
  }

  internal fun setInjectingInGame(active: Boolean) {
    _isInjectingInGame.value = active
  }

  private suspend fun ensureServiceBound(): CheatImeService? {
    getActiveService()?.let { return it }
    val handshake = requestFocusHandshake ?: return null
    _isInjectingInGame.value = true
    try {
      handshake.invoke()
      repeat(15) {
        delay(30L)
        getActiveService()?.let { return it }
      }
    } finally {
      _isInjectingInGame.value = false
    }
    return getActiveService()
  }

  suspend fun fireCheatSequence(code: String, delayMs: Long = 20L): Boolean {
    val clean = CheatRepository.sanitizeCheatCode(code)
    if (clean.isEmpty()) return false

    return dispatchMutex.withLock {
      val service = ensureServiceBound()
      if (service == null) {
        _lastDispatchResult.value =
          CheatDispatchResult(
            code = clean,
            success = false,
            message = "Select GTA Cheats-YV Keyboard as active IME first",
          )
        return@withLock false
      }

      val result = service.dispatchCheatCode(clean, delayMs.coerceIn(10L, 50L))
      _lastDispatchResult.value = result
      result.success
    }
  }

  suspend fun fireMacroSequence(
    codes: List<String>,
    keyDelayMs: Long = 20L,
    macroGapMs: Long = 150L,
  ): Boolean {
    val cleanList = codes.map { CheatRepository.sanitizeCheatCode(it) }.filter { it.isNotEmpty() }
    if (cleanList.isEmpty()) return false

    return dispatchMutex.withLock {
      val service = ensureServiceBound()
      if (service == null) {
        _lastDispatchResult.value =
          CheatDispatchResult(
            code = cleanList.joinToString("+"),
            success = false,
            message = "Select GTA Cheats-YV Keyboard as active IME first",
          )
        return@withLock false
      }

      var allSucceeded = true
      var lastMessage = ""
      for ((index, singleCode) in cleanList.withIndex()) {
        val result = service.dispatchCheatCode(singleCode, keyDelayMs.coerceIn(10L, 50L))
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
    ImeBridge.markImeConnected(false)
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
    val isGameSession =
      ImeBridge.isInjectingInGame.value ||
        info == null ||
        info.inputType == InputType.TYPE_NULL
    if (isGameSession && ImeBridge.isInjectingInGame.value) {
      // Keep IME view ultra-tiny (1px) during floating cheat injection so QWERTY never blocks the game
      renderStealthGameView(root)
    } else {
      rebuildKeyboardRows(root)
    }
  }

  override fun onEvaluateFullscreenMode(): Boolean = false

  override fun onEvaluateInputViewShown(): Boolean {
    // Allow IME binding when injecting cheats into game windows that don't expose EditTexts
    if (ImeBridge.isInjectingInGame.value) {
      return true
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
    if (ImeBridge.isInjectingInGame.value) {
      renderStealthGameView(root)
    } else {
      rebuildKeyboardRows(root)
    }
    return root
  }

  suspend fun dispatchCheatCode(code: String, delayMs: Long): CheatDispatchResult {
    ImeBridge.setInjectingInGame(true)
    var triggeredShowSelf = false
    try {
      var ic: InputConnection? = withContext(Dispatchers.Main.immediate) { currentInputConnection }

      // Step 1: If game has no active InputConnection yet, request soft input directly on the game window
      if (ic == null) {
        triggeredShowSelf = true
        withContext(Dispatchers.Main.immediate) {
          forceShowImeForGame()
        }
        repeat(8) {
          delay(25L)
          ic = withContext(Dispatchers.Main.immediate) { currentInputConnection }
          if (ic != null) return@repeat
        }
      }

      // Step 2: If still null, perform 45ms overlay focus handshake to wake WindowManager focus,
      // then immediately force-show IME on the underlying game window once focus snaps back
      if (ic == null) {
        val handshake = ImeBridge.requestFocusHandshake
        if (handshake != null) {
          handshake.invoke()
          triggeredShowSelf = true
          withContext(Dispatchers.Main.immediate) {
            forceShowImeForGame()
          }
          repeat(10) {
            delay(25L)
            ic = withContext(Dispatchers.Main.immediate) { currentInputConnection }
            if (ic != null) return@repeat
          }
        }
      }

      val targetPkg =
        withContext(Dispatchers.Main.immediate) { currentInputEditorInfo?.packageName }.orEmpty()

      if (ic == null) {
        return CheatDispatchResult(
          code = code,
          success = false,
          message =
            "Game blocked direct keyboard input — tap the game screen or open game's 'Enter Cheat Code' box",
        )
      }

      // Let newly bound InputConnection settle briefly
      delay(30L)

      val safeDelay = delayMs.coerceIn(10L, 50L)
      for (ch in code) {
        val keyCode = charToKeyCode(ch) ?: continue
        val downTime = SystemClock.uptimeMillis()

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
            )
          activeIc?.sendKeyEvent(downEvent)
        }

        // Hold key pressed for 10ms so 30fps/60fps game loops reliably sample the key down state
        delay(10L)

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
            )
          activeIc?.sendKeyEvent(upEvent)
        }

        delay(safeDelay)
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
          requestHideSelf(0)
        }
      }
      ImeBridge.setInjectingInGame(false)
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
      )
    val upEvent =
      KeyEvent(
        downTime,
        downTime + 10L,
        KeyEvent.ACTION_UP,
        keyCode,
        0,
        0,
        KeyCharacterMap.VIRTUAL_KEYBOARD,
        0,
        KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE,
      )
    ic.sendKeyEvent(downEvent)
    ic.sendKeyEvent(upEvent)
  }

  private fun forceShowImeForGame() {
    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
      @Suppress("DEPRECATION")
      requestShowSelf(InputMethodManager.SHOW_FORCED)
    } else {
      val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
      @Suppress("DEPRECATION")
      imm?.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
    }
  }

  private fun renderStealthGameView(root: LinearLayout) {
    root.removeAllViews()
    root.setBackgroundColor(Color.TRANSPARENT)
    root.setPadding(0, 0, 0, 0)
    root.layoutParams = ViewGroup.LayoutParams(1, 1)
    root.addView(
      View(this).apply {
        layoutParams = ViewGroup.LayoutParams(1, 1)
      }
    )
  }

  private fun rebuildKeyboardRows(root: LinearLayout) {
    root.removeAllViews()
    root.setBackgroundColor(Color.parseColor("#0D1117"))
    root.setPadding(dp(6), dp(8), dp(6), dp(10))
    root.layoutParams =
      ViewGroup.LayoutParams(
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
