package com.example

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

object OverlayBridge {
  private val _isRunning = MutableStateFlow(false)
  val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

  private val _isBubbleVisible = MutableStateFlow(true)
  val isBubbleVisible: StateFlow<Boolean> = _isBubbleVisible.asStateFlow()

  internal fun setRunning(running: Boolean) {
    _isRunning.value = running
  }

  internal fun setBubbleVisible(visible: Boolean) {
    _isBubbleVisible.value = visible
  }
}

class FloatingOverlayService : Service() {

  private lateinit var windowManager: WindowManager
  private lateinit var repository: CheatRepository
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private var bubbleView: View? = null
  private var bubbleParams: WindowManager.LayoutParams? = null
  private var drawerView: View? = null
  private var drawerParams: WindowManager.LayoutParams? = null

  private var isExpanded = false
  private var isHiddenByNotification = false
  private var selectedGame = GameTitle.SAN_ANDREAS
  private var selectedCategory = CheatCategory.ALL

  private var drawerListContainer: LinearLayout? = null
  private var drawerGameTabContainer: LinearLayout? = null
  private var drawerCategoryContainer: LinearLayout? = null
  private var drawerStatusLabel: TextView? = null
  private var drawerAutoMinChip: TextView? = null
  private var settingsJob: Job? = null
  private var imeStatusJob: Job? = null
  private var edgeAnimator: ValueAnimator? = null

  override fun onCreate() {
    super.onCreate()
    windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    repository = CheatRepository.getInstance(this)

    createNotificationChannel()
    val notification = buildNotification()
    val foregroundStarted =
      runCatching {
        ServiceCompat.startForeground(
          this,
          NOTIFICATION_ID,
          notification,
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
          } else {
            0
          },
        )
      }.isSuccess

    if (!foregroundStarted || !Settings.canDrawOverlays(this)) {
      stopSelf()
      return
    }

    OverlayBridge.setRunning(true)
    OverlayBridge.setBubbleVisible(true)
    ImeBridge.requestFocusHandshake = { performFocusHandshake() }

    setupBubbleView()
    observeStateUpdates()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP_OVERLAY -> {
        stopSelf()
        return START_NOT_STICKY
      }
      ACTION_TOGGLE_BUBBLE -> {
        toggleBubbleVisibility()
      }
      ACTION_EXPAND_DRAWER -> {
        if (isHiddenByNotification) toggleBubbleVisibility()
        if (!isExpanded) expandDrawer()
      }
    }
    return START_STICKY
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onDestroy() {
    edgeAnimator?.cancel()
    edgeAnimator = null
    settingsJob?.cancel()
    imeStatusJob?.cancel()
    serviceScope.cancel()
    ImeBridge.requestFocusHandshake = null
    removeViewSafely(bubbleView)
    removeViewSafely(drawerView)
    bubbleView = null
    drawerView = null
    OverlayBridge.setRunning(false)
    super.onDestroy()
  }

  private fun observeStateUpdates() {
    settingsJob =
      serviceScope.launch {
        repository.settingsFlow.collectLatest { settings ->
          bubbleView?.alpha = settings.bubbleOpacity
          drawerAutoMinChip?.let { updateAutoMinChipStyle(it, settings.autoMinimizeAfterTap) }
          updateDrawerImeStatus()
        }
      }

    serviceScope.launch {
      repository.customCheatsFlow.collectLatest {
        if (isExpanded && selectedGame == GameTitle.CUSTOM) {
          renderCheatCards()
        }
      }
    }

    imeStatusJob =
      serviceScope.launch {
        ImeBridge.isImeActive.collectLatest {
          updateDrawerImeStatus()
        }
      }
  }

  /**
   * Game Focus Handshake Fix:
   * Briefly displays a 1x1px transparent non-editable View WITHOUT FLAG_NOT_FOCUSABLE for 35ms
   * and immediately removes it. Removing the focusable window causes the underlying GTA game
   * Activity to receive onWindowFocusChanged(true), prompting Android's InputMethodManager to
   * bind CheatImeService directly to the game window (instead of stealing IME onto an EditText).
   */
  private suspend fun performFocusHandshake() = withContext(Dispatchers.Main.immediate) {
    if (!Settings.canDrawOverlays(this@FloatingOverlayService)) return@withContext

    val bounceView =
      View(this@FloatingOverlayService).apply {
        setBackgroundColor(Color.TRANSPARENT)
        isFocusable = false
        isFocusableInTouchMode = false
      }

    val params =
      WindowManager.LayoutParams(
        1,
        1,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
          WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = 0
      }

    val added = runCatching { windowManager.addView(bounceView, params) }.isSuccess
    if (!added) return@withContext

    try {
      delay(35L)
    } finally {
      removeViewSafely(bounceView)
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun setupBubbleView() {
    val settings = repository.settingsFlow.value
    val sizePx = dp(48)

    val container =
      FrameLayout(this).apply {
        alpha = settings.bubbleOpacity
        background =
          GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#E60D0D0D"))
            setStroke(dp(2), Color.parseColor("#00E676"))
          }
        elevation = dp(8).toFloat()
      }

    val iconView =
      ImageView(this).apply {
        setImageResource(R.drawable.ic_yv_bubble)
        setColorFilter(Color.parseColor("#00E676"))
        val pad = dp(11)
        setPadding(pad, pad, pad, pad)
        layoutParams =
          FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
          )
      }
    container.addView(iconView)

    val displayMetrics = resources.displayMetrics
    val params =
      WindowManager.LayoutParams(
        sizePx,
        sizePx,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = settings.bubbleX.coerceIn(0, (displayMetrics.widthPixels - sizePx).coerceAtLeast(0))
        y = settings.bubbleY.coerceIn(dp(48), (displayMetrics.heightPixels - sizePx - dp(48)).coerceAtLeast(dp(48)))
      }

    val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
    var initialX = 0
    var initialY = 0
    var initialTouchX = 0f
    var initialTouchY = 0f
    var isDragging = false

    container.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          edgeAnimator?.cancel()
          initialX = params.x
          initialY = params.y
          initialTouchX = event.rawX
          initialTouchY = event.rawY
          isDragging = false
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val dx = (event.rawX - initialTouchX).toInt()
          val dy = (event.rawY - initialTouchY).toInt()
          if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
            isDragging = true
          }
          if (isDragging) {
            val metrics = resources.displayMetrics
            params.x = (initialX + dx).coerceIn(0, (metrics.widthPixels - sizePx).coerceAtLeast(0))
            params.y =
              (initialY + dy).coerceIn(
                dp(36),
                (metrics.heightPixels - sizePx - dp(36)).coerceAtLeast(dp(36)),
              )
            if (container.isAttachedToWindow) {
              runCatching { windowManager.updateViewLayout(container, params) }
            }
          }
          true
        }
        MotionEvent.ACTION_UP -> {
          if (!isDragging) {
            expandDrawer()
          } else {
            snapBubbleToEdge(container, params, sizePx)
          }
          true
        }
        else -> false
      }
    }

    bubbleView = container
    bubbleParams = params
    runCatching { windowManager.addView(container, params) }
  }

  private fun snapBubbleToEdge(view: View, params: WindowManager.LayoutParams, sizePx: Int) {
    val screenWidth = resources.displayMetrics.widthPixels
    val targetX = if (params.x + sizePx / 2 < screenWidth / 2) dp(10) else (screenWidth - sizePx - dp(10)).coerceAtLeast(0)
    val startX = params.x
    edgeAnimator?.cancel()
    edgeAnimator =
      ValueAnimator.ofInt(startX, targetX).apply {
        duration = 180L
        interpolator = DecelerateInterpolator()
        addUpdateListener { animator ->
          params.x = animator.animatedValue as Int
          if (view.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(view, params) }
          }
        }
        start()
      }
    repository.saveBubblePosition(targetX, params.y)
  }

  private fun expandDrawer() {
    if (isExpanded) return
    edgeAnimator?.cancel()
    isExpanded = true
    bubbleView?.visibility = View.GONE

    val drawerWidth = dp(310).coerceAtMost((resources.displayMetrics.widthPixels * 0.90f).toInt())
    val drawerHeight = dp(400).coerceAtMost((resources.displayMetrics.heightPixels * 0.80f).toInt())

    val root =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background =
          GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.parseColor("#E60D0D0D"))
            setStroke(dp(1) + 1, Color.parseColor("#00E676"))
          }
        setPadding(dp(12), dp(10), dp(12), dp(10))
        elevation = dp(12).toFloat()
      }

    // Header Row
    val header =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(6))
      }

    val titleBlock =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
      }

    val titleText =
      TextView(this).apply {
        text = "GTA Cheats-YV"
        setTextColor(Color.parseColor("#FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.DEFAULT_BOLD
      }

    val statusText =
      TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
      }
    drawerStatusLabel = statusText
    updateDrawerImeStatus()

    titleBlock.addView(titleText)
    titleBlock.addView(statusText)

    val autoMinChip =
      TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(8), dp(5), dp(8), dp(5))
        layoutParams =
          LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
          ).apply {
            marginEnd = dp(6)
          }
        setOnClickListener {
          val next = !repository.settingsFlow.value.autoMinimizeAfterTap
          repository.updateSettings { it.copy(autoMinimizeAfterTap = next) }
          updateAutoMinChipStyle(this, next)
        }
      }
    drawerAutoMinChip = autoMinChip
    updateAutoMinChipStyle(autoMinChip, repository.settingsFlow.value.autoMinimizeAfterTap)

    val imeBtn =
      TextView(this).apply {
        text = "IME"
        setTextColor(Color.parseColor("#38BDF8"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = Typeface.DEFAULT_BOLD
        background =
          GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor("#0B2C3E"))
            setStroke(dp(1), Color.parseColor("#38BDF8"))
          }
        setPadding(dp(8), dp(5), dp(8), dp(5))
        layoutParams =
          LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
          ).apply {
            marginEnd = dp(6)
          }
        setOnClickListener {
          runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
          }
        }
      }

    val minimizeBtn =
      TextView(this).apply {
        text = "✕"
        setTextColor(Color.parseColor("#E2E8F0"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background =
          GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor("#1D2530"))
          }
        layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
        setOnClickListener { collapseDrawer() }
      }

    header.addView(titleBlock)
    header.addView(autoMinChip)
    header.addView(imeBtn)
    header.addView(minimizeBtn)
    root.addView(header)

    // Game Tabs Horizontal Scroll
    val gameTabScroll =
      HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        setPadding(0, dp(2), 0, dp(6))
      }
    val gameTabs =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
      }
    drawerGameTabContainer = gameTabs
    gameTabScroll.addView(gameTabs)
    root.addView(gameTabScroll)
    renderGameTabs()

    // Category Chips Horizontal Scroll
    val categoryScroll =
      HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        setPadding(0, 0, 0, dp(6))
      }
    val categoryRow =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
      }
    drawerCategoryContainer = categoryRow
    categoryScroll.addView(categoryRow)
    root.addView(categoryScroll)
    renderCategoryChips()

    // Cheat Cards ScrollView
    val cardsScroll =
      ScrollView(this).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        isVerticalScrollBarEnabled = true
      }
    val cardsContainer =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(2), 0, dp(4))
      }
    drawerListContainer = cardsContainer
    cardsScroll.addView(cardsContainer)
    root.addView(cardsScroll)
    renderCheatCards()

    val params =
      WindowManager.LayoutParams(
        drawerWidth,
        drawerHeight,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.CENTER
      }

    val added = runCatching { windowManager.addView(root, params) }.isSuccess
    if (added) {
      drawerView = root
      drawerParams = params
    } else {
      isExpanded = false
      drawerView = null
      drawerParams = null
      drawerListContainer = null
      drawerGameTabContainer = null
      drawerCategoryContainer = null
      drawerStatusLabel = null
      drawerAutoMinChip = null
      if (!isHiddenByNotification) {
        bubbleView?.visibility = View.VISIBLE
      }
    }
  }

  private fun collapseDrawer() {
    if (!isExpanded) return
    isExpanded = false
    removeViewSafely(drawerView)
    drawerView = null
    drawerListContainer = null
    drawerGameTabContainer = null
    drawerCategoryContainer = null
    drawerStatusLabel = null
    drawerAutoMinChip = null
    if (!isHiddenByNotification) {
      bubbleView?.visibility = View.VISIBLE
    }
  }

  private fun toggleBubbleVisibility() {
    isHiddenByNotification = !isHiddenByNotification
    OverlayBridge.setBubbleVisible(!isHiddenByNotification)
    if (isHiddenByNotification) {
      collapseDrawer()
      bubbleView?.visibility = View.GONE
    } else {
      bubbleView?.visibility = View.VISIBLE
    }
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    runCatching { nm.notify(NOTIFICATION_ID, buildNotification()) }
  }

  private fun updateAutoMinChipStyle(chip: TextView, enabled: Boolean) {
    chip.text = if (enabled) "Auto-Close: ON" else "Auto-Close: OFF"
    chip.setTextColor(if (enabled) Color.parseColor("#00E676") else Color.parseColor("#94A3B8"))
    chip.background =
      GradientDrawable().apply {
        cornerRadius = dp(8).toFloat()
        setColor(if (enabled) Color.parseColor("#0A331F") else Color.parseColor("#18202B"))
        setStroke(dp(1), if (enabled) Color.parseColor("#00E676") else Color.parseColor("#334155"))
      }
  }

  private fun updateDrawerImeStatus() {
    val label = drawerStatusLabel ?: return
    val isDefaultIme = isOurImeDefaultSelected()
    if (isDefaultIme) {
      label.text = "● Keyboard Ready (${repository.settingsFlow.value.keystrokeDelayMs}ms)"
      label.setTextColor(Color.parseColor("#00E676"))
    } else {
      label.text = "▲ Tap 'IME' to select GTA Cheats-YV Keyboard"
      label.setTextColor(Color.parseColor("#FFB300"))
    }
  }

  private fun isOurImeDefaultSelected(): Boolean {
    val defaultIme =
      Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD).orEmpty()
    return defaultIme.startsWith("$packageName/") || defaultIme.contains(CheatImeService::class.java.name)
  }

  private fun renderGameTabs() {
    val container = drawerGameTabContainer ?: return
    container.removeAllViews()
    GameTitle.entries.forEach { game ->
      val active = game == selectedGame
      val tab =
        TextView(this).apply {
          text = game.shortLabel
          gravity = Gravity.CENTER
          maxLines = 1
          setTextColor(if (active) Color.parseColor("#042111") else Color.parseColor("#CBD5E1"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
          typeface = Typeface.DEFAULT_BOLD
          background =
            GradientDrawable().apply {
              cornerRadius = dp(8).toFloat()
              setColor(if (active) Color.parseColor("#00E676") else Color.parseColor("#18212C"))
            }
          setPadding(dp(10), dp(6), dp(10), dp(6))
          layoutParams =
            LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.WRAP_CONTENT,
              LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
              marginEnd = dp(6)
            }
          setOnClickListener {
            selectedGame = game
            renderGameTabs()
            renderCheatCards()
          }
        }
      container.addView(tab)
    }
  }

  private fun renderCategoryChips() {
    val container = drawerCategoryContainer ?: return
    container.removeAllViews()
    CheatCategory.entries.forEach { category ->
      val active = category == selectedCategory
      val chip =
        TextView(this).apply {
          text = category.label
          setTextColor(if (active) Color.parseColor("#FFB300") else Color.parseColor("#94A3B8"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
          typeface = Typeface.DEFAULT_BOLD
          background =
            GradientDrawable().apply {
              cornerRadius = dp(12).toFloat()
              setColor(if (active) Color.parseColor("#332200") else Color.parseColor("#151C26"))
              setStroke(dp(1), if (active) Color.parseColor("#FFB300") else Color.parseColor("#283546"))
            }
          setPadding(dp(10), dp(5), dp(10), dp(5))
          layoutParams =
            LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.WRAP_CONTENT,
              LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
              marginEnd = dp(6)
            }
          setOnClickListener {
            selectedCategory = category
            renderCategoryChips()
            renderCheatCards()
          }
        }
      container.addView(chip)
    }
  }

  private fun renderCheatCards() {
    val container = drawerListContainer ?: return
    container.removeAllViews()
    val cheats = repository.getCheatsForGame(selectedGame, selectedCategory)

    if (cheats.isEmpty()) {
      val emptyText =
        TextView(this).apply {
          text =
            if (selectedGame == GameTitle.CUSTOM) {
              "No custom cheats in this filter.\nAdd custom codes or macros inside GTA Cheats-YV app."
            } else {
              "No cheats in ${selectedCategory.label} category."
            }
          setTextColor(Color.parseColor("#94A3B8"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
          gravity = Gravity.CENTER
          setPadding(dp(16), dp(28), dp(16), dp(28))
        }
      container.addView(emptyText)
      return
    }

    cheats.forEach { cheat ->
      container.addView(createCheatCardView(cheat))
    }
  }

  private fun createCheatCardView(cheat: CheatEntry): View {
    val normalBg =
      GradientDrawable().apply {
        cornerRadius = dp(12).toFloat()
        setColor(Color.parseColor("#161E29"))
        setStroke(dp(1), if (cheat.isMacro) Color.parseColor("#66FFB300") else Color.parseColor("#2A3647"))
      }

    val card =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = normalBg
        setPadding(dp(10), dp(9), dp(10), dp(9))
        layoutParams =
          LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
          ).apply {
            bottomMargin = dp(6)
          }
      }

    val badgeText =
      TextView(this).apply {
        text = iconGlyph(cheat.iconType)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        gravity = Gravity.CENTER
        background =
          GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(if (cheat.isMacro) Color.parseColor("#332400") else Color.parseColor("#0C3120"))
          }
        layoutParams =
          LinearLayout.LayoutParams(dp(36), dp(36)).apply {
            marginEnd = dp(10)
          }
      }

    val textCol =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
      }

    val titleView =
      TextView(this).apply {
        text = cheat.label
        setTextColor(Color.parseColor("#F8FAFC"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }

    val codeSummary =
      if (cheat.isMacro) {
        "MACRO (${cheat.macroCodes.size}): ${cheat.macroCodes.joinToString(" + ")}"
      } else {
        "${cheat.code} • ${cheat.variation}"
      }

    val codeView =
      TextView(this).apply {
        text = codeSummary
        setTextColor(if (cheat.isMacro) Color.parseColor("#FFB300") else Color.parseColor("#00E676"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.MONOSPACE
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }

    textCol.addView(titleView)
    textCol.addView(codeView)

    val actionPill =
      TextView(this).apply {
        text = "TAP"
        setTextColor(Color.parseColor("#00E676"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(8), dp(4), dp(8), dp(4))
        background =
          GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor("#0A2E1D"))
          }
      }

    card.addView(badgeText)
    card.addView(textCol)
    card.addView(actionPill)

    card.setOnClickListener {
      serviceScope.launch {
        val settings = repository.settingsFlow.value
        // Subtle green confirmation pulse
        val flashBg =
          GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.parseColor("#3300E676"))
            setStroke(dp(1) + 1, Color.parseColor("#00E676"))
          }
        card.background = flashBg
        actionPill.text = "SENT"

        if (settings.autoMinimizeAfterTap) {
          delay(85L)
          collapseDrawer()
          // Wait briefly for WindowManager to restore full game window visibility
          delay(45L)
        }

        val ok =
          if (cheat.isMacro) {
            ImeBridge.fireMacroSequence(
              codes = cheat.macroCodes,
              keyDelayMs = settings.keystrokeDelayMs,
              macroGapMs = cheat.macroGapMs,
              fromOverlay = true,
            )
          } else {
            ImeBridge.fireCheatSequence(
              code = cheat.code,
              delayMs = settings.keystrokeDelayMs,
              fromOverlay = true,
            )
          }

        if (!ok) {
          if (!settings.autoMinimizeAfterTap && card.isAttachedToWindow) {
            actionPill.text = "IME!"
            actionPill.setTextColor(Color.parseColor("#FFB300"))
            updateDrawerImeStatus()
          }
          val msg =
            ImeBridge.lastDispatchResult.value?.message
              ?: "Select GTA Cheats-YV Keyboard via 'IME' button"
          Toast.makeText(this@FloatingOverlayService, msg, Toast.LENGTH_SHORT).show()
        }

        if (!settings.autoMinimizeAfterTap && card.isAttachedToWindow) {
          delay(200L)
          if (card.isAttachedToWindow) {
            card.background = normalBg
            actionPill.text = "TAP"
            actionPill.setTextColor(Color.parseColor("#00E676"))
          }
        }
      }
    }

    return card
  }

  private fun iconGlyph(type: CheatIconType): String =
    when (type) {
      CheatIconType.HEALTH -> "♥"
      CheatIconType.ARMOR -> "🛡"
      CheatIconType.WEAPONS -> "⚔"
      CheatIconType.MONEY -> "$"
      CheatIconType.POLICE_DOWN -> "★-"
      CheatIconType.POLICE_UP -> "★+"
      CheatIconType.TANK -> "⛨"
      CheatIconType.JET -> "✈"
      CheatIconType.JETPACK -> "🚀"
      CheatIconType.FLYING_CAR -> "🪽"
      CheatIconType.WATER_CAR -> "≈"
      CheatIconType.EXPLOSION -> "💥"
      CheatIconType.HANDLING -> "🛞"
      CheatIconType.WEATHER_SUN -> "☀"
      CheatIconType.WEATHER_RAIN -> "🌧"
      CheatIconType.TIME_SLOW -> "⏳"
      CheatIconType.TIME_FAST -> "⚡"
      CheatIconType.POWER -> "★"
      CheatIconType.MACRO -> "⚡+"
    }

  private fun createNotificationChannel() {
    val channel =
      NotificationChannel(
        CHANNEL_ID,
        getString(R.string.notification_channel_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = getString(R.string.notification_channel_desc)
        setShowBadge(false)
      }
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    nm.createNotificationChannel(channel)
  }

  private fun buildNotification(): Notification {
    val openAppIntent =
      PendingIntent.getActivity(
        this,
        10,
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val toggleIntent =
      PendingIntent.getService(
        this,
        11,
        Intent(this, FloatingOverlayService::class.java).apply { action = ACTION_TOGGLE_BUBBLE },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent =
      PendingIntent.getService(
        this,
        12,
        Intent(this, FloatingOverlayService::class.java).apply { action = ACTION_STOP_OVERLAY },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val toggleTitle = if (isHiddenByNotification) "Show Bubble" else "Hide Bubble"

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_yv_bubble)
      .setContentTitle(getString(R.string.overlay_fgs_title))
      .setContentText(getString(R.string.overlay_fgs_subtitle))
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openAppIntent)
      .addAction(0, toggleTitle, toggleIntent)
      .addAction(0, "Stop", stopIntent)
      .build()
  }

  private fun removeViewSafely(view: View?) {
    if (view == null) return
    runCatching {
      if (view.isAttachedToWindow) {
        windowManager.removeViewImmediate(view)
      }
    }.onFailure {
      runCatching { windowManager.removeView(view) }
    }
  }

  private fun dp(value: Int): Int =
    TypedValue.applyDimension(
      TypedValue.COMPLEX_UNIT_DIP,
      value.toFloat(),
      resources.displayMetrics,
    ).toInt()

  companion object {
    private const val CHANNEL_ID = "gta_cheats_overlay_channel"
    private const val NOTIFICATION_ID = 4077
    const val ACTION_TOGGLE_BUBBLE = "in.gtacheats.yourview.ACTION_TOGGLE_BUBBLE"
    const val ACTION_STOP_OVERLAY = "in.gtacheats.yourview.ACTION_STOP_OVERLAY"
    const val ACTION_EXPAND_DRAWER = "in.gtacheats.yourview.ACTION_EXPAND_DRAWER"
  }
}
