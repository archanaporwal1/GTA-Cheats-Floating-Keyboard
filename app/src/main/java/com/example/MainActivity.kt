package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View as AndroidViewWidget
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.ui.theme.GtaCheatsTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

  private val viewModel: MainViewModel by viewModels()
  private var warmupEditText: EditText? = null
  private var warmupInProgress = false
  private var lastWarmupAttemptMs = 0L
  private var pendingFinishAfterWarmup = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (intent?.getBooleanExtra(EXTRA_WARMUP_IME, false) == true) {
      pendingFinishAfterWarmup = true
      viewModel.dismissWelcome()
    }

    setContent {
      val settings by viewModel.settings.collectAsStateWithLifecycle()
      val showWelcome by viewModel.showWelcome.collectAsStateWithLifecycle()
      val setupStatus by viewModel.setupStatus.collectAsStateWithLifecycle()

      GtaCheatsTheme(darkTheme = settings.isDarkTheme) {
        LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
          viewModel.refreshSetupStatus()
        }

        LaunchedEffect(setupStatus.isImeSelected, setupStatus.isImeBound) {
          if (setupStatus.isImeSelected && !setupStatus.isImeBound && hasWindowFocus()) {
            triggerSilentImeWarmup()
          }
        }

        Box(modifier = Modifier.fillMaxSize()) {
          // 1dp transparent anchor that silently binds CheatImeService before gameplay
          AndroidView(
            factory = { ctx ->
              EditText(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                setTextColor(android.graphics.Color.TRANSPARENT)
                isCursorVisible = false
                isFocusable = false
                isFocusableInTouchMode = false
                alpha = 0f
                importantForAccessibility = AndroidViewWidget.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = FrameLayout.LayoutParams(1, 1)
              }
            },
            update = { editText -> warmupEditText = editText },
            modifier = Modifier.size(1.dp),
          )

          AnimatedContent(
            targetState = showWelcome,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "welcomeTransition",
          ) { isWelcome ->
            if (isWelcome) {
              WelcomeSplashScreen(onContinue = { viewModel.dismissWelcome() })
            } else {
              MainDashboardScaffold(
                viewModel = viewModel,
                onRequestWarmup = { triggerSilentImeWarmup(force = true) },
              )
            }
          }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (intent.getBooleanExtra(EXTRA_WARMUP_IME, false)) {
      pendingFinishAfterWarmup = true
      viewModel.dismissWelcome()
      if (hasWindowFocus()) {
        triggerSilentImeWarmup(force = true)
      }
    }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      viewModel.refreshSetupStatus()
      val status = viewModel.setupStatus.value
      if (status.isImeSelected && (!status.isImeBound || pendingFinishAfterWarmup)) {
        triggerSilentImeWarmup(force = pendingFinishAfterWarmup)
      } else if (pendingFinishAfterWarmup) {
        pendingFinishAfterWarmup = false
        finish()
      }
    }
  }

  private fun triggerSilentImeWarmup(force: Boolean = false) {
    if (warmupInProgress) return
    val now = System.currentTimeMillis()
    if (!force && now - lastWarmupAttemptMs < 1500L) return
    val anchor = warmupEditText ?: return

    warmupInProgress = true
    lastWarmupAttemptMs = now

    lifecycleScope.launch {
      try {
        if (!ImeBridge.isServiceBound()) {
          ImeBridge.setStealthWarmup(true)
          anchor.isFocusable = true
          anchor.isFocusableInTouchMode = true
          anchor.requestFocus()

          val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
          imm?.showSoftInput(anchor, 0)

          repeat(20) {
            delay(30L)
            if (ImeBridge.isServiceBound()) return@repeat
          }

          imm?.hideSoftInputFromWindow(anchor.windowToken, 0)
          anchor.clearFocus()
          anchor.isFocusable = false
          anchor.isFocusableInTouchMode = false
          ImeBridge.setStealthWarmup(false)
          viewModel.refreshSetupStatus()
        }
      } finally {
        warmupInProgress = false
        if (pendingFinishAfterWarmup) {
          pendingFinishAfterWarmup = false
          if (ImeBridge.isServiceBound()) {
            Toast.makeText(
              this@MainActivity,
              "GTA Cheats-YV Keyboard ready!",
              Toast.LENGTH_SHORT,
            ).show()
          }
          finish()
        }
      }
    }
  }

  companion object {
    const val EXTRA_WARMUP_IME = "in.gtacheats.yourview.EXTRA_WARMUP_IME"
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainDashboardScaffold(
  viewModel: MainViewModel,
  onRequestWarmup: () -> Unit,
) {
  val context = LocalContext.current
  val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
  val setupStatus by viewModel.setupStatus.collectAsStateWithLifecycle()
  val settings by viewModel.settings.collectAsStateWithLifecycle()
  val selectedGame by viewModel.selectedGame.collectAsStateWithLifecycle()
  val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
  val customCheats by viewModel.customCheats.collectAsStateWithLifecycle()
  val sandboxText by viewModel.sandboxText.collectAsStateWithLifecycle()
  val lastDispatchResult by viewModel.lastDispatchResult.collectAsStateWithLifecycle()

  val notificationLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
      viewModel.refreshSetupStatus()
      startFloatingOverlayService(context)
    }

  val openImeSettings: () -> Unit = {
    val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
    runCatching { context.startActivity(intent) }
  }

  val openImePicker: () -> Unit = {
    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.showInputMethodPicker()
    viewModel.schedulePickerRefreshPoll()
  }

  val handleOverlayAction: () -> Unit = {
    if (setupStatus.isImeSelected && !setupStatus.isImeBound) {
      onRequestWarmup()
    }
    if (!Settings.canDrawOverlays(context)) {
      val intent =
        Intent(
          Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
          Uri.parse("package:${context.packageName}"),
        )
      runCatching { context.startActivity(intent) }
    } else if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else if (setupStatus.isOverlayRunning) {
      val expandIntent =
        Intent(context, FloatingOverlayService::class.java).apply {
          action = FloatingOverlayService.ACTION_EXPAND_DRAWER
        }
      runCatching {
        ContextCompat.startForegroundService(context, expandIntent)
      }.onFailure {
        Toast.makeText(context, "Tap the floating bubble to expand", Toast.LENGTH_SHORT).show()
      }
    } else {
      startFloatingOverlayService(context)
    }
  }

  val stopOverlayService: () -> Unit = {
    val stopIntent = Intent(context, FloatingOverlayService::class.java)
    context.stopService(stopIntent)
    viewModel.refreshSetupStatus()
  }

  if (activeTab != AppTab.SETUP) {
    BackHandler { viewModel.selectTab(AppTab.SETUP) }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 680.dp

    Scaffold(
      contentWindowInsets = WindowInsets.safeDrawing,
      topBar = {
        TopAppBar(
          colors =
            TopAppBarDefaults.topAppBarColors(
              containerColor = MaterialTheme.colorScheme.surface,
              titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
          title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Image(
                painter = painterResource(id = R.drawable.ic_launcher_art_gta_1797116794216),
                contentDescription = "GTA Cheats-YV Logo",
                modifier =
                  Modifier.size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop,
              )
              Spacer(modifier = Modifier.width(10.dp))
              Text(
                text = "GTA Cheats-YV",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          },
          actions = {
            IconButton(
              onClick = { viewModel.toggleDarkTheme() },
              modifier = Modifier.size(48.dp).testTag("theme_toggle_button"),
            ) {
              Icon(
                imageVector =
                  if (settings.isDarkTheme) Icons.Default.LightMode
                  else Icons.Default.DarkMode,
                contentDescription =
                  if (settings.isDarkTheme) "Switch to Light Mode"
                  else "Switch to Dark Mode",
                tint = MaterialTheme.colorScheme.secondary,
              )
            }
          },
        )
      },
      bottomBar = {
        if (!useRail) {
          NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            AppTab.entries.forEach { tab ->
              NavigationBarItem(
                selected = tab == activeTab,
                onClick = { viewModel.selectTab(tab) },
                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useRail) {
          NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
            AppTab.entries.forEach { tab ->
              NavigationRailItem(
                selected = tab == activeTab,
                onClick = { viewModel.selectTab(tab) },
                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                label = { Text(tab.label, maxLines = 1) },
                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
              )
            }
          }
        }

        when (activeTab) {
          AppTab.SETUP ->
            DashboardScreen(
              setupStatus = setupStatus,
              settings = settings,
              sandboxText = sandboxText,
              lastDispatchResult = lastDispatchResult,
              onSandboxTextChange = viewModel::updateSandboxText,
              onClearSandbox = viewModel::clearSandbox,
              onOpenImeSettings = openImeSettings,
              onOpenImePicker = openImePicker,
              onRequestOverlayOrToggleService = handleOverlayAction,
              onStopOverlayService = stopOverlayService,
              onKeystrokeDelayChange = viewModel::setKeystrokeDelay,
              onBubbleOpacityChange = viewModel::setBubbleOpacity,
              onAutoMinimizeChange = viewModel::setAutoMinimize,
              onKeyDispatchProfileChange = viewModel::setKeyDispatchProfile,
              onFireTestCheat = viewModel::testCheatInApp,
            )
          AppTab.CHEATS ->
            CheatsAndMacrosScreen(
              selectedGame = selectedGame,
              selectedCategory = selectedCategory,
              customCheats = customCheats,
              onSelectGame = viewModel::selectGame,
              onSelectCategory = viewModel::selectCategory,
              onFireCheat = viewModel::testCheatInApp,
              onAddCustomCheat = viewModel::addCustomCheat,
              onAddCustomMacro = viewModel::addCustomMacro,
              onDeleteCustomCheat = viewModel::deleteCustomCheat,
            )
          AppTab.HELP ->
            HelpScreen(
              onOpenImeSettings = openImeSettings,
              onOpenImePicker = openImePicker,
            )
          AppTab.LEGAL -> PrivacyAndTermsScreen()
        }
      }
    }
  }
}

private fun tabIcon(tab: AppTab): ImageVector =
  when (tab) {
    AppTab.SETUP -> Icons.Default.Build
    AppTab.CHEATS -> Icons.Default.Gamepad
    AppTab.HELP -> Icons.Default.HelpOutline
    AppTab.LEGAL -> Icons.Default.Gavel
  }

private fun startFloatingOverlayService(context: Context) {
  if (!Settings.canDrawOverlays(context)) return
  val intent = Intent(context, FloatingOverlayService::class.java)
  runCatching {
    ContextCompat.startForegroundService(context, intent)
  }.onFailure {
    Toast.makeText(context, "Unable to start floating bubble", Toast.LENGTH_SHORT).show()
  }
}
