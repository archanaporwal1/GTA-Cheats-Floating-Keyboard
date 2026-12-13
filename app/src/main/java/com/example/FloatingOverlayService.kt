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
import android.content.res.Configuration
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
  private var selectedVariation = "All"

  private var bubbleContainer: FrameLayout? = null
  private var bubbleIconView: ImageView? = null
  private var drawerListContainer: LinearLayout? = null
  private var drawerGameTabContainer: LinearLayout? = null
  private var drawerCategoryContainer: LinearLayout? = null
  private var drawerStatusLabel: TextView? = null
  private var drawerAutoMinChip: TextView? = null
  private var drawerKeyModeChip: TextView? = null
  private var drawerImeBtn: TextView? = null
  private var hudBannerView: View? = null
  private var settingsJob: Job? = null
  private var imeStatusJob: Job? = null
  private var bubblePulseJob: Job? = null
  private var hudBannerJob: Job? = null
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

  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    val metrics = resources.displayMetrics
    val bView = bubbleView
    val bParams = bubbleParams
    if (bView != null && bParams != null) {
      val sizePx = dp(48)
      val clampedY =
        bParams.y.coerceIn(dp(24), (metrics.heightPixels - sizePx - dp(24)).coerceAtLeast(dp(24)))
      val onLeft = bParams.x + sizePx / 2 < metrics.widthPixels / 2
      val snappedX =
        if (onLeft) dp(10) else (metrics.widthPixels - sizePx - dp(10)).coerceAtLeast(0)
      bParams.x = snappedX
      bParams.y = clampedY
      if (bView.isAttachedToWindow) {
        runCatching { windowManager.updateViewLayout(bView, bParams) }
      }
      repository.saveBubblePosition(snappedX, clampedY)
    }

    if (isExpanded) {
      collapseDrawer()
      expandDrawer()
    }
  }

  override fun onDestroy() {
    edgeAnimator?.cancel()
    edgeAnimator = null
    bubblePulseJob?.cancel()
    hudBannerJob?.cancel()
    settingsJob?.cancel()
    imeStatusJob?.cancel()
    serviceScope.cancel()
    removeViewSafely(bubbleView)
    removeViewSafely(drawerView)
    removeViewSafely(hudBannerView)
    bubbleView = null
    bubbleContainer = null
    bubbleIconView = null
    drawerView = null
    hudBannerView = null
    OverlayBridge.setRunning(false)
    super.onDestroy()
  }

  private fun observeStateUpdates() {
    settingsJob =
      serviceScope.launch {
        repository.settingsFlow.collectLatest { settings ->
          bubbleView?.alpha = settings.bubbleOpacity
          drawerAutoMinChip?.let { updateAutoMinChipStyle(it, settings.autoMinimizeAfterTap) }
          drawerKeyModeChip?.let { updateKeyModeChipStyle(it, settings.keyDispatchProfile) }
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

    bubbleContainer = container
    bubbleIconView = iconView
    bubbleView = container
    bubbleParams = params
    runCatching { windowManager.addView(container, params) }
  }

  private fun pulseBubbleFeedback(success: Boolean) {
    val container = bubbleContainer ?: return
    val icon = bubbleIconView ?: return
    val accent = if (success) Color.parseColor("#00E676") else Color.parseColor("#FFB300")
    val bgTint = if (success) Color.parseColor("#E60B3520") else Color.parseColor("#E6332200")
    bubblePulseJob?.cancel()
    bubblePulseJob =
      serviceScope.launch {
        container.background =
          GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgTint)
            setStroke(dp(3), accent)
          }
        icon.setColorFilter(accent)
        container.animate().scaleX(1.16f).scaleY(1.16f).setDuration(90L).start()
        delay(600L)
        container.background =
          GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#E60D0D0D"))
            setStroke(dp(2), Color.parseColor("#00E676"))
          }
        icon.setColorFilter(Color.parseColor("#00E676"))
        container.animate().scaleX(1.0f).scaleY(1.0f).setDuration(120L).start()
      }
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

  @SuppressLint("ClickableViewAccessibility")
  private fun expandDrawer() {
    if (isExpanded) return
    edgeAnimator?.cancel()
    isExpanded = true
    bubbleView?.visibility = View.GONE
    detectRunningGtaGame()?.let { detected ->
      if (selectedGame != GameTitle.CUSTOM && selectedGame != detected) {
        selectedGame = detected
        selectedVariation = "All"
      }
    }

    val metrics = resources.displayMetrics
    val isLandscape = metrics.widthPixels > metrics.heightPixels
    val drawerWidth =
      if (isLandscape) {
        dp(480).coerceAtMost((metrics.widthPixels * 0.74f).toInt())
      } else {
        dp(330).coerceAtMost((metrics.widthPixels * 0.92f).toInt())
      }
    val drawerHeight =
      if (isLandscape) {
        dp(330).coerceAtMost((metrics.heightPixels * 0.86f).toInt())
      } else {
        dp(430).coerceAtMost((metrics.heightPixels * 0.76f).toInt())
      }

    val root =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        alpha = 0f
        scaleX = 0.94f
        scaleY = 0.94f
        background =
          GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.parseColor("#EB0A0E14"))
            setStroke(dp(1) + 1, Color.parseColor("#00E676"))
          }
        setPadding(dp(12), dp(10), dp(12), dp(10))
        elevation = dp(12).toFloat()
      }

    // Header Row 1 (drag handle + status + keyboard + close)
    val header =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(4))
      }

    val titleBlock =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
      }

    val titleText =
      TextView(this).apply {
        text = "GTA Cheats-YV  ⋮⋮"
        setTextColor(Color.parseColor("#FFFFFF"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }

    val statusText =
      TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }
    drawerStatusLabel = statusText
    updateDrawerImeStatus()

    titleBlock.addView(titleText)
    titleBlock.addView(statusText)

    val autoMinChip =
      TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(9), dp(5), dp(9), dp(5))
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

    val keyModeChip =
      TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(9), dp(5), dp(9), dp(5))
        layoutParams =
          LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
          ).apply {
            marginEnd = dp(6)
          }
        setOnClickListener {
          val profiles = KeyDispatchProfile.entries
          val current = repository.settingsFlow.value.keyDispatchProfile
          val next = profiles[(profiles.indexOf(current) + 1) % profiles.size]
          repository.updateSettings { it.copy(keyDispatchProfile = next) }
          updateKeyModeChipStyle(this, next)
          showOverlayHudBanner("Mode: ${next.displayName}", isSuccess = true)
        }
      }
    drawerKeyModeChip = keyModeChip
    updateKeyModeChipStyle(keyModeChip, repository.settingsFlow.value.keyDispatchProfile)

    val imeBtn =
      TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(9), dp(5), dp(9), dp(5))
        layoutParams =
          LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
          )
        setOnClickListener {
          if (isOurImeDefaultSelected() && !ImeBridge.isServiceBound()) {
            launchQuickImeWarmup()
          } else {
            runCatching {
              val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
              imm?.showInputMethodPicker()
            }
          }
        }
      }
    drawerImeBtn = imeBtn
    updateDrawerImeStatus()

    val keysBtn =
      TextView(this).apply {
        text = "⌨"
        setTextColor(Color.parseColor("#CBD5E1"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background =
          GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor("#18212C"))
            setStroke(dp(1), Color.parseColor("#334155"))
          }
        layoutParams =
          LinearLayout.LayoutParams(dp(34), dp(32)).apply {
            marginEnd = dp(6)
          }
        setOnClickListener {
          if (!isOurImeDefaultSelected()) {
            showOverlayHudBanner("Select GTA Cheats-YV Keyboard first", isSuccess = false)
            return@setOnClickListener
          }
          if (!ImeBridge.isServiceBound()) {
            launchQuickImeWarmup()
            return@setOnClickListener
          }
          collapseDrawer()
          ImeBridge.showInteractiveKeyboard()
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
        layoutParams = LinearLayout.LayoutParams(dp(34), dp(32))
        setOnClickListener { collapseDrawer() }
      }

    header.addView(titleBlock)
    header.addView(keysBtn)
    header.addView(minimizeBtn)
    root.addView(header)

    val controlsRow =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(6))
      }
    controlsRow.addView(autoMinChip)
    controlsRow.addView(keyModeChip)
    controlsRow.addView(imeBtn)
    root.addView(controlsRow)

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
        gravity = Gravity.TOP or Gravity.START
        x = ((metrics.widthPixels - drawerWidth) / 2).coerceAtLeast(0)
        y = ((metrics.heightPixels - drawerHeight) / 2).coerceAtLeast(dp(16))
      }

    // Allow dragging the menu by its title bar like an internal game mod menu
    var dragStartX = 0
    var dragStartY = 0
    var touchStartX = 0f
    var touchStartY = 0f
    titleBlock.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          dragStartX = params.x
          dragStartY = params.y
          touchStartX = event.rawX
          touchStartY = event.rawY
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val m = resources.displayMetrics
          params.x =
            (dragStartX + (event.rawX - touchStartX).toInt())
              .coerceIn(0, (m.widthPixels - drawerWidth).coerceAtLeast(0))
          params.y =
            (dragStartY + (event.rawY - touchStartY).toInt())
              .coerceIn(dp(12), (m.heightPixels - drawerHeight - dp(12)).coerceAtLeast(dp(12)))
          if (root.isAttachedToWindow) {
            runCatching { windowManager.updateViewLayout(root, params) }
          }
          true
        }
        else -> true
      }
    }

    val added = runCatching { windowManager.addView(root, params) }.isSuccess
    if (added) {
      drawerView = root
      drawerParams = params
      root.animate()
        .alpha(1f)
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(110L)
        .setInterpolator(DecelerateInterpolator())
        .start()
    } else {
      isExpanded = false
      drawerView = null
      drawerParams = null
      drawerListContainer = null
      drawerGameTabContainer = null
      drawerCategoryContainer = null
      drawerStatusLabel = null
      drawerAutoMinChip = null
      drawerKeyModeChip = null
      drawerImeBtn = null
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
    drawerKeyModeChip = null
    drawerImeBtn = null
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
    chip.text = if (enabled) "Auto: ON" else "Auto: OFF"
    chip.setTextColor(if (enabled) Color.parseColor("#00E676") else Color.parseColor("#94A3B8"))
    chip.background =
      GradientDrawable().apply {
        cornerRadius = dp(8).toFloat()
        setColor(if (enabled) Color.parseColor("#0A331F") else Color.parseColor("#18202B"))
        setStroke(dp(1), if (enabled) Color.parseColor("#00E676") else Color.parseColor("#334155"))
      }
  }

  private fun updateKeyModeChipStyle(chip: TextView, profile: KeyDispatchProfile) {
    chip.text = profile.shortLabel
    val accent =
      when (profile) {
        KeyDispatchProfile.AUTO_HARDWARE -> Color.parseColor("#38BDF8")
        KeyDispatchProfile.UPPERCASE_SHIFT -> Color.parseColor("#FFB300")
        KeyDispatchProfile.LEGACY_IME_KEYS -> Color.parseColor("#2DD4BF")
        KeyDispatchProfile.TEXT_BOX -> Color.parseColor("#C084FC")
      }
    val bg =
      when (profile) {
        KeyDispatchProfile.AUTO_HARDWARE -> Color.parseColor("#0B2C3E")
        KeyDispatchProfile.UPPERCASE_SHIFT -> Color.parseColor("#332200")
        KeyDispatchProfile.LEGACY_IME_KEYS -> Color.parseColor("#0D3330")
        KeyDispatchProfile.TEXT_BOX -> Color.parseColor("#2A153F")
      }
    chip.setTextColor(accent)
    chip.background =
      GradientDrawable().apply {
        cornerRadius = dp(8).toFloat()
        setColor(bg)
        setStroke(dp(1), accent)
      }
  }

  private fun updateDrawerImeStatus() {
    val label = drawerStatusLabel ?: return
    val imeBtn = drawerImeBtn
    val isDefaultIme = isOurImeDefaultSelected()
    val isBound = ImeBridge.isServiceBound()
    val delayMs = repository.settingsFlow.value.keystrokeDelayMs
    when {
      !isDefaultIme -> {
        label.text = "▲ Tap 'IME' to select GTA Cheats-YV Keyboard"
        label.setTextColor(Color.parseColor("#FFB300"))
        imeBtn?.apply {
          text = "IME"
          setTextColor(Color.parseColor("#FFB300"))
          background =
            GradientDrawable().apply {
              cornerRadius = dp(8).toFloat()
              setColor(Color.parseColor("#332200"))
              setStroke(dp(1), Color.parseColor("#FFB300"))
            }
        }
      }
      !isBound -> {
        label.text = "▲ Keyboard sleeping — tap 'WAKE' once"
        label.setTextColor(Color.parseColor("#FFB300"))
        imeBtn?.apply {
          text = "WAKE"
          setTextColor(Color.parseColor("#042111"))
          background =
            GradientDrawable().apply {
              cornerRadius = dp(8).toFloat()
              setColor(Color.parseColor("#FFB300"))
              setStroke(dp(1), Color.parseColor("#FFD54F"))
            }
        }
      }
      ImeBridge.hasRealTextBoxConnection(packageName) -> {
        val targetShort = friendlyTargetName(ImeBridge.currentTargetPackage().orEmpty())
        label.text = "● Text Box Linked ($targetShort) • ${delayMs}ms"
        label.setTextColor(Color.parseColor("#00E676"))
        imeBtn?.apply {
          text = "IME"
          setTextColor(Color.parseColor("#38BDF8"))
          background =
            GradientDrawable().apply {
              cornerRadius = dp(8).toFloat()
              setColor(Color.parseColor("#0B2C3E"))
              setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
        }
      }
      ImeBridge.hasGameConnection(packageName) -> {
        val targetShort = friendlyTargetName(ImeBridge.currentTargetPackage().orEmpty())
        label.text = "● Game Window ($targetShort • No TextBox)"
        label.setTextColor(Color.parseColor("#38BDF8"))
        imeBtn?.apply {
          text = "IME"
          setTextColor(Color.parseColor("#38BDF8"))
          background =
            GradientDrawable().apply {
              cornerRadius = dp(8).toFloat()
              setColor(Color.parseColor("#0B2C3E"))
              setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
        }
      }
      else -> {
        label.text = "● Keyboard Ready (${delayMs}ms)"
        label.setTextColor(Color.parseColor("#00E676"))
        imeBtn?.apply {
          text = "IME"
          setTextColor(Color.parseColor("#38BDF8"))
          background =
            GradientDrawable().apply {
              cornerRadius = dp(8).toFloat()
              setColor(Color.parseColor("#0B2C3E"))
              setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
        }
      }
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
            selectedVariation = "All"
            renderGameTabs()
            renderCategoryChips()
            renderCheatCards()
          }
        }
      container.addView(tab)
    }
  }

  private fun availableVariationsForSelectedGame(): List<String> {
    if (selectedGame == GameTitle.CUSTOM) return emptyList()
    val distinct = repository.getBuiltInCheats(selectedGame).map { it.variation }.distinct()
    return if (distinct.size > 1) listOf("All") + distinct else emptyList()
  }

  private fun renderCategoryChips() {
    val container = drawerCategoryContainer ?: return
    container.removeAllViews()

    val variations = availableVariationsForSelectedGame()
    if (variations.isNotEmpty()) {
      val currentVar = if (selectedVariation in variations) selectedVariation else "All"
      val varChip =
        TextView(this).apply {
          text = if (currentVar == "All") "Ver: All ▾" else "$currentVar ▾"
          setTextColor(if (currentVar == "All") Color.parseColor("#38BDF8") else Color.parseColor("#042111"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
          typeface = Typeface.DEFAULT_BOLD
          background =
            GradientDrawable().apply {
              cornerRadius = dp(12).toFloat()
              setColor(if (currentVar == "All") Color.parseColor("#0B2C3E") else Color.parseColor("#38BDF8"))
              setStroke(dp(1), Color.parseColor("#38BDF8"))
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
            val idx = variations.indexOf(currentVar).coerceAtLeast(0)
            selectedVariation = variations[(idx + 1) % variations.size]
            renderCategoryChips()
            renderCheatCards()
          }
        }
      container.addView(varChip)
    }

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
    val base = repository.getCheatsForGame(selectedGame, selectedCategory)
    val variations = availableVariationsForSelectedGame()
    val cheats =
      if (selectedVariation == "All" || variations.isEmpty() || selectedVariation !in variations) {
        base
      } else {
        base.filter { it.variation == selectedVariation }
      }

    if (cheats.isEmpty()) {
      val emptyText =
        TextView(this).apply {
          text =
            if (selectedGame == GameTitle.CUSTOM) {
              "No custom cheats in this filter.\nAdd custom codes or macros inside GTA Cheats-YV app."
            } else {
              "No cheats match this filter."
            }
          setTextColor(Color.parseColor("#94A3B8"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
          gravity = Gravity.CENTER
          setPadding(dp(16), dp(28), dp(16), dp(28))
        }
      container.addView(emptyText)
      return
    }

    val isLandscape = resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels
    if (isLandscape) {
      var index = 0
      while (index < cheats.size) {
        val row =
          LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams =
              LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
              ).apply {
                bottomMargin = dp(6)
              }
          }
        val leftCard = createCheatCardView(cheats[index], inGrid = true)
        row.addView(
          leftCard,
          LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4)
          },
        )
        if (index + 1 < cheats.size) {
          val rightCard = createCheatCardView(cheats[index + 1], inGrid = true)
          row.addView(
            rightCard,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
              marginStart = dp(4)
            },
          )
        } else {
          row.addView(
            View(this),
            LinearLayout.LayoutParams(0, 1, 1f).apply {
              marginStart = dp(4)
            },
          )
        }
        container.addView(row)
        index += 2
      }
    } else {
      cheats.forEach { cheat ->
        container.addView(createCheatCardView(cheat, inGrid = false))
      }
    }
  }

  private fun createCheatCardView(cheat: CheatEntry, inGrid: Boolean = false): View {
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
        setPadding(dp(if (inGrid) 8 else 10), dp(9), dp(if (inGrid) 8 else 10), dp(9))
        if (!inGrid) {
          layoutParams =
            LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.MATCH_PARENT,
              LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
              bottomMargin = dp(6)
            }
        }
      }

    val badgeText =
      TextView(this).apply {
        text = iconGlyph(cheat.iconType)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (inGrid) 14f else 16f)
        gravity = Gravity.CENTER
        background =
          GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(if (cheat.isMacro) Color.parseColor("#332400") else Color.parseColor("#0C3120"))
          }
        layoutParams =
          LinearLayout.LayoutParams(dp(if (inGrid) 32 else 36), dp(if (inGrid) 32 else 36)).apply {
            marginEnd = dp(8)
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
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (inGrid) 12f else 13f)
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
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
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
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(if (inGrid) 6 else 8), dp(4), dp(if (inGrid) 6 else 8), dp(4))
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
      if (!isOurImeDefaultSelected()) {
        showOverlayHudBanner("Select 'GTA Cheats-YV Keyboard' as active keyboard first", isSuccess = false)
        runCatching {
          val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
          imm?.showInputMethodPicker()
        }
        return@setOnClickListener
      }

      if (!ImeBridge.isServiceBound()) {
        actionPill.text = "WAKE"
        actionPill.setTextColor(Color.parseColor("#FFB300"))
        updateDrawerImeStatus()
        showOverlayHudBanner("Waking GTA Cheats-YV Keyboard...", isSuccess = false)
        launchQuickImeWarmup()
        return@setOnClickListener
      }

      serviceScope.launch {
        val settings = repository.settingsFlow.value
        actionPill.text = "..."
        actionPill.setTextColor(Color.parseColor("#38BDF8"))

        if (settings.autoMinimizeAfterTap) {
          collapseDrawer()
        }

        val ok =
          if (cheat.isMacro) {
            ImeBridge.fireMacroSequence(
              codes = cheat.macroCodes,
              keyDelayMs = settings.keystrokeDelayMs,
              macroGapMs = cheat.macroGapMs,
              fromOverlay = true,
              profile = settings.keyDispatchProfile,
            )
          } else {
            ImeBridge.fireCheatSequence(
              code = cheat.code,
              delayMs = settings.keystrokeDelayMs,
              fromOverlay = true,
              profile = settings.keyDispatchProfile,
            )
          }

        if (settings.autoMinimizeAfterTap) {
          pulseBubbleFeedback(ok)
        }

        if (ok) {
          val targetPkg = ImeBridge.currentTargetPackage().orEmpty()
          val label =
            if (cheat.isMacro) "${cheat.label} (${cheat.macroCodes.size} cheats)"
            else cheat.code
          val targetShort = friendlyTargetName(targetPkg)
          val res = ImeBridge.lastDispatchResult.value
          val modeUsed = res?.modeLabel ?: settings.keyDispatchProfile.shortLabel
          val hudText =
            if (res?.isTextBoxTarget == true) {
              "⌨ Typed ($modeUsed): $label → $targetShort"
            } else {
              "⌨ Sent ($modeUsed): $label → $targetShort (No TextBox)"
            }
          showOverlayHudBanner(hudText, isSuccess = true)

          if (!settings.autoMinimizeAfterTap && card.isAttachedToWindow) {
            val flashBg =
              GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#3300E676"))
                setStroke(dp(1) + 1, Color.parseColor("#00E676"))
              }
            card.background = flashBg
            actionPill.text = "SENT"
            actionPill.setTextColor(Color.parseColor("#00E676"))
            delay(350L)
            if (card.isAttachedToWindow) {
              card.background = normalBg
              actionPill.text = "TAP"
              actionPill.setTextColor(Color.parseColor("#00E676"))
            }
          }
        } else {
          if (!settings.autoMinimizeAfterTap && card.isAttachedToWindow) {
            actionPill.text = "RETRY"
            actionPill.setTextColor(Color.parseColor("#FFB300"))
            updateDrawerImeStatus()
          }
          val msg =
            ImeBridge.lastDispatchResult.value?.message
              ?: "Unable to reach game input — tap game screen once and retry"
          showOverlayHudBanner("▲ $msg", isSuccess = false)
        }
      }
    }

    return card
  }

  private fun detectRunningGtaGame(): GameTitle? {
    val pkg = ImeBridge.currentTargetPackage()?.lowercase().orEmpty()
    return when {
      pkg.contains("gta3") -> GameTitle.GTA_III
      pkg.contains("gtavc") || pkg.contains("vicecity") -> GameTitle.VICE_CITY
      pkg.contains("gtasa") || pkg.contains("sanandreas") -> GameTitle.SAN_ANDREAS
      pkg.contains("gtactw") || pkg.contains("chinatown") -> GameTitle.CHINATOWN_WARS
      else -> null
    }
  }

  private fun friendlyTargetName(pkg: String): String {
    val lower = pkg.lowercase()
    return when {
      lower.contains("gta3") -> "GTA III"
      lower.contains("gtavc") || lower.contains("vicecity") -> "Vice City"
      lower.contains("gtasa") || lower.contains("sanandreas") -> "San Andreas"
      lower.contains("gtactw") || lower.contains("chinatown") -> "Chinatown Wars"
      pkg.isNotEmpty() -> pkg.substringAfterLast('.')
      else -> "Game"
    }
  }

  private fun showOverlayHudBanner(message: String, isSuccess: Boolean) {
    if (!Settings.canDrawOverlays(this)) {
      Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
      return
    }
    hudBannerJob?.cancel()
    removeViewSafely(hudBannerView)
    hudBannerView = null

    val accent = if (isSuccess) Color.parseColor("#00E676") else Color.parseColor("#FFB300")
    val bg = if (isSuccess) Color.parseColor("#E6072617") else Color.parseColor("#E62B1C00")
    val pill =
      TextView(this).apply {
        text = message
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background =
          GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(bg)
            setStroke(dp(1) + 1, accent)
          }
        elevation = dp(8).toFloat()
        alpha = 0f
      }

    val params =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = dp(18)
      }

    val added = runCatching { windowManager.addView(pill, params) }.isSuccess
    if (!added) {
      Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
      return
    }

    hudBannerView = pill
    pill.animate().alpha(1f).setDuration(120L).start()
    hudBannerJob =
      serviceScope.launch {
        delay(2200L)
        pill.animate().alpha(0f).setDuration(180L).start()
        delay(200L)
        if (hudBannerView === pill) {
          removeViewSafely(pill)
          hudBannerView = null
        }
      }
  }

  private fun launchQuickImeWarmup() {
    val warmupIntent =
      Intent(this, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        putExtra(MainActivity.EXTRA_WARMUP_IME, true)
      }
    runCatching { startActivity(warmupIntent) }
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
