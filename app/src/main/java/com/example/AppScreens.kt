package com.example

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalPolice
import androidx.compose.material.icons.filled.MonetizationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsBackupRestore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.roundToInt

@Composable
fun WelcomeSplashScreen(onContinue: () -> Unit) {
  val infiniteTransition = rememberInfiniteTransition(label = "welcomePulse")
  val glowAlpha by
    infiniteTransition.animateFloat(
      initialValue = 0.45f,
      targetValue = 0.95f,
      animationSpec =
        infiniteRepeatable(
          animation = tween(1000, easing = FastOutSlowInEasing),
          repeatMode = RepeatMode.Reverse,
        ),
      label = "glowAlpha",
    )

  Box(
    modifier =
      Modifier.fillMaxSize()
        .background(
          Brush.verticalGradient(
            colors =
              listOf(
                MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.surface,
                MaterialTheme.colorScheme.background,
              )
          )
        )
        .systemBarsPadding()
        .padding(24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(
      modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
      // Hero Tactical Artwork Card
      Card(
        shape = MaterialTheme.shapes.large,
        border =
          BorderStroke(
            1.5.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = glowAlpha),
          ),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
      ) {
        Box(modifier = Modifier.fillMaxWidth().height(190.dp)) {
          Image(
            painter = painterResource(id = R.drawable.img_welcome_hero_1797115719021),
            contentDescription = "GTA Cheats-YV Tactical Keyboard Artwork",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
          Box(
            modifier =
              Modifier.fillMaxSize()
                .background(
                  Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                  )
                )
          )
          Row(
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Image(
              painter = painterResource(id = R.drawable.ic_launcher_art_gta_1797116794216),
              contentDescription = "GTA Cheats-YV Brand Logo",
              modifier =
                Modifier.size(44.dp)
                  .clip(CircleShape)
                  .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape),
              contentScale = ContentScale.Crop,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
              Text(
                text = "GTA Cheats-YV",
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
              )
              Text(
                text = "Offline Floating Cheat Keyboard",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }
        }
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "SINGLE-TAP CHEAT ENGINE",
          style = MaterialTheme.typography.headlineMedium,
          color = MaterialTheme.colorScheme.onBackground,
          textAlign = TextAlign.Center,
        )
        Text(
          text =
            "Built exclusively for GTA Mobile (GTA III, Vice City, San Andreas, Chinatown Wars & Definitive Editions) — 100% offline on Android 8.0 to 16+ with zero root.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TrustPill("100% Offline", Icons.Default.VerifiedUser)
        TrustPill("No Ads", Icons.Default.Shield)
        TrustPill("No Root", Icons.Default.Gamepad)
      }

      LinearProgressIndicator(
        modifier = Modifier.fillMaxWidth(0.75f).height(6.dp).clip(RoundedCornerShape(3.dp)),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
      )

      Button(
        onClick = onContinue,
        modifier = Modifier.fillMaxWidth(0.75f).height(50.dp).testTag("welcome_continue_button"),
      ) {
        Text("Enter Dashboard", style = MaterialTheme.typography.labelLarge)
        Spacer(modifier = Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
      }
    }
  }
}

@Composable
private fun TrustPill(label: String, icon: ImageVector) {
  Surface(
    shape = RoundedCornerShape(50),
    color = MaterialTheme.colorScheme.surfaceVariant,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}

@Composable
fun DashboardScreen(
  setupStatus: SetupStatus,
  settings: UserSettings,
  sandboxText: String,
  lastDispatchResult: CheatDispatchResult?,
  onSandboxTextChange: (String) -> Unit,
  onClearSandbox: () -> Unit,
  onOpenImeSettings: () -> Unit,
  onOpenImePicker: () -> Unit,
  onRequestOverlayOrToggleService: () -> Unit,
  onStopOverlayService: () -> Unit,
  onKeystrokeDelayChange: (Long) -> Unit,
  onBubbleOpacityChange: (Float) -> Unit,
  onAutoMinimizeChange: (Boolean) -> Unit,
  onKeyDispatchProfileChange: (KeyDispatchProfile) -> Unit,
  onFireTestCheat: (CheatEntry) -> Unit,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    // 1. Header Status Card (READY TO PLAY vs SETUP REQUIRED)
    item {
      val ready = setupStatus.isReadyToPlay
      val statusBg by
        animateColorAsState(
          targetValue =
            if (ready) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.secondaryContainer,
          label = "statusBg",
        )
      val statusAccent =
        if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary

      Card(
        modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, statusAccent.copy(alpha = 0.55f)),
      ) {
        Column(
          modifier = Modifier.padding(18.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
              modifier = Modifier.weight(1f),
            ) {
              Image(
                painter = painterResource(id = R.drawable.ic_launcher_art_gta_1797116794216),
                contentDescription = "GTA Cheats-YV Icon",
                modifier =
                  Modifier.size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, statusAccent, RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Crop,
              )
              Column {
                Text(
                  text = "GTA Cheats-YV",
                  style = MaterialTheme.typography.titleLarge,
                )
                Text(
                  text = "GTA Cheats Floating Keyboard",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }

            Surface(
              shape = RoundedCornerShape(50),
              color = statusBg,
              border = BorderStroke(1.dp, statusAccent),
            ) {
              Text(
                text = if (ready) "READY TO PLAY" else "SETUP REQUIRED",
                style = MaterialTheme.typography.labelSmall,
                color = statusAccent,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = onRequestOverlayOrToggleService,
              modifier =
                Modifier.weight(1f).height(48.dp).testTag("toggle_floating_bubble_button"),
              colors =
                ButtonDefaults.buttonColors(
                  containerColor =
                    if (setupStatus.isOverlayRunning) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.primary
                ),
            ) {
              Icon(
                imageVector =
                  if (setupStatus.isOverlayRunning) Icons.Default.Layers
                  else Icons.Default.PlayArrow,
                contentDescription = null,
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text =
                  when {
                    !setupStatus.hasOverlayPermission -> "Grant Overlay"
                    setupStatus.isOverlayRunning -> "Bubble Active"
                    else -> "Start Bubble"
                  },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }

            if (setupStatus.isOverlayRunning) {
              OutlinedButton(
                onClick = onStopOverlayService,
                modifier = Modifier.height(48.dp).testTag("stop_overlay_button"),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
              ) {
                Icon(
                  imageVector = Icons.Default.Stop,
                  contentDescription = "Stop floating overlay",
                  tint = MaterialTheme.colorScheme.error,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Stop", color = MaterialTheme.colorScheme.error)
              }
            }
          }
        }
      }
    }

    // 2. 3-Step Quick Activation Wizard
    item {
      Card(
        modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "3-Step Quick Activation",
            style = MaterialTheme.typography.titleMedium,
          )

          WizardStepRow(
            stepNumber = 1,
            title = "Enable GTA Cheats-YV Keyboard",
            subtitle = "Turn on the offline cheat IME in System Language & Input settings.",
            isDone = setupStatus.isImeEnabled,
            actionLabel = if (setupStatus.isImeEnabled) "Enabled" else "Enable",
            testTag = "wizard_step1_button",
            onClick = onOpenImeSettings,
          )

          WizardStepRow(
            stepNumber = 2,
            title = "Select GTA Cheats-YV as Active Keyboard",
            subtitle =
              when {
                setupStatus.isImeSelected && setupStatus.isImeBound ->
                  "Active & bound — ready to inject cheats in GTA games without pausing."
                setupStatus.isImeSelected ->
                  "Selected — waking keyboard engine..."
                else -> "Choose GTA Cheats-YV Keyboard in the system input picker."
              },
            isDone = setupStatus.isImeSelected,
            actionLabel =
              when {
                setupStatus.isImeSelected && setupStatus.isImeBound -> "Ready"
                setupStatus.isImeSelected -> "Active"
                else -> "Select"
              },
            testTag = "wizard_step2_button",
            onClick = onOpenImePicker,
          )

          WizardStepRow(
            stepNumber = 3,
            title = "Grant Overlay & Start Floating Bubble",
            subtitle = "Allow Display Over Other Apps to float over GTA gameplay.",
            isDone = setupStatus.hasOverlayPermission && setupStatus.isOverlayRunning,
            actionLabel =
              when {
                !setupStatus.hasOverlayPermission -> "Grant"
                setupStatus.isOverlayRunning -> "Running"
                else -> "Launch"
              },
            testTag = "wizard_step3_button",
            onClick = onRequestOverlayOrToggleService,
          )
        }
      }
    }

    // 3. Interactive Cheat Sandbox (Built-in Tester)
    item {
      Card(
        modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Interactive Cheat Sandbox",
              style = MaterialTheme.typography.titleMedium,
            )
            TextButton(
              onClick = onClearSandbox,
              modifier = Modifier.testTag("clear_sandbox_button"),
            ) {
              Icon(Icons.Default.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Clear")
            }
          }

          OutlinedTextField(
            value = sandboxText,
            onValueChange = onSandboxTextChange,
            label = { Text("Tap floating bubble & test any cheat button here") },
            placeholder = { Text("Letters from your single-tap cheat appear here...") },
            modifier = Modifier.fillMaxWidth().testTag("cheat_sandbox_input"),
            textStyle =
              MaterialTheme.typography.bodyLarge.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
              ),
            singleLine = false,
            minLines = 2,
            maxLines = 4,
          )

          AnimatedVisibility(visible = lastDispatchResult != null) {
            lastDispatchResult?.let { result ->
              Surface(
                shape = MaterialTheme.shapes.small,
                color =
                  if (result.success) MaterialTheme.colorScheme.primaryContainer
                  else MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Text(
                  text = result.message,
                  style = MaterialTheme.typography.bodySmall,
                  color =
                    if (result.success) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSecondaryContainer,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            val quickVerifySa = CheatRepository.sanAndreasCheats.first()
            val quickVerifyIii = CheatRepository.gta3Cheats.first()
            FilledTonalButton(
              onClick = { onFireTestCheat(quickVerifySa) },
              modifier = Modifier.weight(1f).height(48.dp).testTag("sandbox_test_hesoyam_button"),
            ) {
              Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Test HESOYAM", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
              onClick = { onFireTestCheat(quickVerifyIii) },
              modifier = Modifier.weight(1f).height(48.dp).testTag("sandbox_test_gesundheit_button"),
            ) {
              Icon(Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Test GESUNDHEIT", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }
    }

    // 4. Customization & Quick Restore
    item {
      Card(
        modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Text(
            text = "Injection Timing & Bubble Controls",
            style = MaterialTheme.typography.titleMedium,
          )

          // Keystroke Speed Slider (10ms - 50ms)
          Column {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  Icons.Default.Speed,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Text("Keystroke Speed", style = MaterialTheme.typography.bodyMedium)
              }
              Text(
                text = "${settings.keystrokeDelayMs} ms / key",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            Slider(
              value = settings.keystrokeDelayMs.toFloat(),
              onValueChange = { onKeystrokeDelayChange(it.roundToInt().toLong()) },
              valueRange = 12f..60f,
              steps = 11,
              modifier = Modifier.testTag("keystroke_speed_slider"),
              colors =
                SliderDefaults.colors(
                  thumbColor = MaterialTheme.colorScheme.primary,
                  activeTrackColor = MaterialTheme.colorScheme.primary,
                ),
            )
            Text(
              text = "Recommended: 22ms–30ms so mobile GTA engines never drop characters.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          // Bubble Opacity Slider (30% - 100%)
          Column {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text("Floating Bubble Opacity", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "${(settings.bubbleOpacity * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
              )
            }
            Slider(
              value = settings.bubbleOpacity,
              onValueChange = onBubbleOpacityChange,
              valueRange = 0.30f..1.0f,
              modifier = Modifier.testTag("bubble_opacity_slider"),
              colors =
                SliderDefaults.colors(
                  thumbColor = MaterialTheme.colorScheme.tertiary,
                  activeTrackColor = MaterialTheme.colorScheme.tertiary,
                ),
            )
          }

          // Auto-minimize Toggle
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
              Text(
                text = "Auto-Close Cheat Drawer After Tap",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
              )
              Text(
                text = "Automatically shrinks back to the floating bubble right after tapping a cheat (turn off to tap multiple cheats at once).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = settings.autoMinimizeAfterTap,
              onCheckedChange = onAutoMinimizeChange,
              modifier = Modifier.testTag("auto_minimize_switch"),
            )
          }

          // Key Injection Mode selector (Hardware KEY / Uppercase CAPS / Direct TXT)
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "In-Game Key Injection Mode",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              items(KeyDispatchProfile.entries) { profile ->
                val selected = profile == settings.keyDispatchProfile
                FilterChip(
                  selected = selected,
                  onClick = { onKeyDispatchProfileChange(profile) },
                  label = { Text("${profile.shortLabel} • ${profile.displayName}") },
                  modifier = Modifier.testTag("key_mode_${profile.id}"),
                )
              }
            }
            Text(
              text = settings.keyDispatchProfile.subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }

          OutlinedButton(
            onClick = onOpenImePicker,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("restore_keyboard_button"),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary),
          ) {
            Icon(
              Icons.Default.SettingsBackupRestore,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.secondary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Restore Normal Keyboard (Gboard / System)",
              color = MaterialTheme.colorScheme.secondary,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun WizardStepRow(
  stepNumber: Int,
  title: String,
  subtitle: String,
  isDone: Boolean,
  actionLabel: String,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    shape = MaterialTheme.shapes.medium,
    color =
      if (isDone) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      else MaterialTheme.colorScheme.surfaceVariant,
    border =
      BorderStroke(
        1.dp,
        if (isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
      ),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier =
          Modifier.size(34.dp)
            .clip(CircleShape)
            .background(
              if (isDone) MaterialTheme.colorScheme.primary
              else MaterialTheme.colorScheme.surface
            ),
        contentAlignment = Alignment.Center,
      ) {
        if (isDone) {
          Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = "Completed",
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(20.dp),
          )
        } else {
          Text(
            text = "$stepNumber",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
      }

      Column(modifier = Modifier.weight(1f)) {
        Text(text = title, style = MaterialTheme.typography.titleSmall)
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.height(48.dp).testTag(testTag),
      ) {
        Text(actionLabel)
      }
    }
  }
}

@Composable
fun CheatsAndMacrosScreen(
  selectedGame: GameTitle,
  selectedCategory: CheatCategory,
  customCheats: List<CheatEntry>,
  onSelectGame: (GameTitle) -> Unit,
  onSelectCategory: (CheatCategory) -> Unit,
  onFireCheat: (CheatEntry) -> Unit,
  onAddCustomCheat: (label: String, desc: String, code: String, category: CheatCategory) -> Unit,
  onAddCustomMacro: (label: String, desc: String, codes: List<String>, gapMs: Long) -> Unit,
  onDeleteCustomCheat: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var showCreateDialog by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var selectedVariation by remember(selectedGame) { mutableStateOf("All") }

  val baseCheats =
    remember(selectedGame, customCheats) {
      when (selectedGame) {
        GameTitle.GTA_III -> CheatRepository.gta3Cheats
        GameTitle.VICE_CITY -> CheatRepository.viceCityCheats
        GameTitle.SAN_ANDREAS -> CheatRepository.sanAndreasCheats
        GameTitle.CHINATOWN_WARS -> CheatRepository.chinatownWarsCheats
        GameTitle.CUSTOM -> customCheats
      }
    }

  val availableVariations =
    remember(baseCheats) {
      val distinct = baseCheats.map { it.variation }.distinct()
      if (distinct.size > 1) listOf("All") + distinct else emptyList()
    }

  val cheats =
    remember(baseCheats, selectedCategory, selectedVariation, searchQuery) {
      val byCategory =
        if (selectedCategory == CheatCategory.ALL) baseCheats
        else baseCheats.filter { it.category == selectedCategory }
      val byVariation =
        if (selectedVariation == "All" || availableVariations.isEmpty()) byCategory
        else byCategory.filter { it.variation == selectedVariation }
      val query = searchQuery.trim().lowercase()
      if (query.isEmpty()) {
        byVariation
      } else {
        byVariation.filter {
          it.label.lowercase().contains(query) ||
            it.description.lowercase().contains(query) ||
            it.code.lowercase().contains(query) ||
            it.variation.lowercase().contains(query)
        }
      }
    }

  Column(
    modifier = modifier.fillMaxSize(),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Column(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Cheat Vault & Macros (${cheats.size})", style = MaterialTheme.typography.titleLarge)
          Text(
            text = "Mobile GTA Classics & Definitive Editions • Tap any card to test",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Button(
          onClick = { showCreateDialog = true },
          modifier = Modifier.height(48.dp).testTag("open_create_macro_button"),
        ) {
          Icon(Icons.Default.Add, contentDescription = null)
          Spacer(modifier = Modifier.width(4.dp))
          Text("Add")
        }
      }

      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = { Text("Search cheat, code, or variation (e.g., Tank, Short Hash)...") },
        singleLine = true,
        trailingIcon = {
          if (searchQuery.isNotEmpty()) {
            IconButton(onClick = { searchQuery = "" }) {
              Icon(Icons.Default.Clear, contentDescription = "Clear search")
            }
          }
        },
        modifier = Modifier.fillMaxWidth().testTag("cheats_search_input"),
      )

      // Game Selector Row
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(GameTitle.entries) { game ->
          FilterChip(
            selected = game == selectedGame,
            onClick = { onSelectGame(game) },
            label = { Text(game.shortLabel) },
            colors =
              FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
              ),
            modifier = Modifier.testTag("game_tab_${game.id}"),
          )
        }
      }

      // Category Selector Row
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(CheatCategory.entries) { category ->
          FilterChip(
            selected = category == selectedCategory,
            onClick = { onSelectCategory(category) },
            label = { Text(category.label) },
            colors =
              FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
              ),
          )
        }
      }

      // Code Variation Row (shown when the selected game has multiple code versions)
      if (availableVariations.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(availableVariations) { variation ->
            FilterChip(
              selected = variation == selectedVariation,
              onClick = { selectedVariation = variation },
              label = { Text(if (variation == "All") "All Versions" else variation) },
              colors =
                FilterChipDefaults.filterChipColors(
                  selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                  selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                ),
              modifier = Modifier.testTag("variation_chip_${variation.lowercase().replace(" ", "_")}"),
            )
          }
        }
      }
    }

    LazyColumn(
      modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (cheats.isEmpty()) {
        item {
          Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          ) {
            Column(
              modifier = Modifier.padding(24.dp).fillMaxWidth(),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                Icons.Default.Keyboard,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
              )
              Text(
                text = "No cheats match this filter",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = "Tap + Add to create custom cheat codes or multi-cheat combo macros.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
            }
          }
        }
      } else {
        items(cheats, key = { it.id }) { cheat ->
          CheatItemCard(
            entry = cheat,
            onTap = { onFireCheat(cheat) },
            onDelete = if (cheat.isCustom) { { onDeleteCustomCheat(cheat.id) } } else null,
          )
        }
      }
    }
  }

  if (showCreateDialog) {
    CreateCheatOrMacroDialog(
      onDismiss = { showCreateDialog = false },
      onCreateSingle = { label, desc, code, cat ->
        onAddCustomCheat(label, desc, code, cat)
        onSelectGame(GameTitle.CUSTOM)
        showCreateDialog = false
      },
      onCreateMacro = { label, desc, codes, gapMs ->
        onAddCustomMacro(label, desc, codes, gapMs)
        onSelectGame(GameTitle.CUSTOM)
        showCreateDialog = false
      },
    )
  }
}

@Composable
private fun CheatItemCard(
  entry: CheatEntry,
  onTap: () -> Unit,
  onDelete: (() -> Unit)?,
) {
  Card(
    modifier =
      Modifier.fillMaxWidth()
        .clip(MaterialTheme.shapes.medium)
        .clickable(onClick = onTap)
        .testTag("cheat_card_${entry.id}"),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border =
      BorderStroke(
        1.dp,
        if (entry.isMacro) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
        else MaterialTheme.colorScheme.outline,
      ),
  ) {
    Row(
      modifier = Modifier.padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier =
          Modifier.size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
              if (entry.isMacro) MaterialTheme.colorScheme.secondaryContainer
              else MaterialTheme.colorScheme.primaryContainer
            ),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = cheatVectorIcon(entry.iconType),
          contentDescription = null,
          tint =
            if (entry.isMacro) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.primary,
        )
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = entry.label,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
          ) {
            Text(
              text = entry.variation,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
        }
        Text(
          text = entry.description,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text =
            if (entry.isMacro) {
              "MACRO (${entry.macroGapMs}ms gap): ${entry.macroCodes.joinToString(" + ")}"
            } else {
              entry.code
            },
          style = MaterialTheme.typography.labelSmall,
          color =
            if (entry.isMacro) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.primary,
        )
      }

      if (onDelete != null) {
        IconButton(
          onClick = onDelete,
          modifier = Modifier.size(48.dp).testTag("delete_custom_${entry.id}"),
        ) {
          Icon(
            imageVector = Icons.Default.DeleteOutline,
            contentDescription = "Delete custom cheat",
            tint = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
}

@Composable
private fun CreateCheatOrMacroDialog(
  onDismiss: () -> Unit,
  onCreateSingle: (label: String, desc: String, code: String, category: CheatCategory) -> Unit,
  onCreateMacro: (label: String, desc: String, codes: List<String>, gapMs: Long) -> Unit,
) {
  var isMacroMode by remember { mutableStateOf(false) }
  var label by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var codeInput by remember { mutableStateOf("") }
  var selectedCategory by remember { mutableStateOf(CheatCategory.PLAYER) }
  var macroGapMs by remember { mutableFloatStateOf(150f) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (isMacroMode) "Create Combo Macro" else "Create Custom Cheat") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip(
            selected = !isMacroMode,
            onClick = { isMacroMode = false },
            label = { Text("Single Cheat") },
          )
          FilterChip(
            selected = isMacroMode,
            onClick = { isMacroMode = true },
            label = { Text("Combo Macro") },
          )
        }

        OutlinedTextField(
          value = label,
          onValueChange = { label = it },
          label = { Text("Button Label") },
          placeholder = {
            Text(if (isMacroMode) "e.g., God Starter" else "e.g., LCS Full Health")
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("dialog_cheat_label_input"),
        )

        OutlinedTextField(
          value = codeInput,
          onValueChange = { codeInput = it },
          label = {
            Text(
              if (isMacroMode) "Codes separated by commas or spaces"
              else "Cheat Code (A-Z, 0-9)"
            )
          },
          placeholder = {
            Text(if (isMacroMode) "HESOYAM, UZUMYMW, AEZAKMI" else "GESUNDHEIT")
          },
          singleLine = !isMacroMode,
          modifier = Modifier.fillMaxWidth().testTag("dialog_cheat_code_input"),
        )

        OutlinedTextField(
          value = description,
          onValueChange = { description = it },
          label = { Text("Description (Optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        if (!isMacroMode) {
          LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(CheatCategory.entries.filter { it != CheatCategory.ALL }) { cat ->
              FilterChip(
                selected = cat == selectedCategory,
                onClick = { selectedCategory = cat },
                label = { Text(cat.label) },
              )
            }
          }
        } else {
          Column {
            Text(
              text = "Delay Between Macro Cheats: ${macroGapMs.roundToInt()} ms",
              style = MaterialTheme.typography.bodySmall,
            )
            Slider(
              value = macroGapMs,
              onValueChange = { macroGapMs = it },
              valueRange = 80f..400f,
            )
          }
        }
      }
    },
    confirmButton = {
      val parsedCodes =
        codeInput
          .split(',', ' ', '\n', '+')
          .map { CheatRepository.sanitizeCheatCode(it) }
          .filter { it.isNotEmpty() }

      Button(
        enabled = parsedCodes.isNotEmpty(),
        onClick = {
          if (isMacroMode) {
            onCreateMacro(label, description, parsedCodes, macroGapMs.roundToInt().toLong())
          } else {
            onCreateSingle(label, description, parsedCodes.first(), selectedCategory)
          }
        },
        modifier = Modifier.testTag("dialog_save_cheat_button"),
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

fun cheatVectorIcon(type: CheatIconType): ImageVector =
  when (type) {
    CheatIconType.HEALTH -> Icons.Default.Favorite
    CheatIconType.ARMOR -> Icons.Default.Shield
    CheatIconType.WEAPONS -> Icons.Default.Whatshot
    CheatIconType.MONEY -> Icons.Default.MonetizationOn
    CheatIconType.POLICE_DOWN, CheatIconType.POLICE_UP -> Icons.Default.LocalPolice
    CheatIconType.TANK -> Icons.Default.Security
    CheatIconType.JET -> Icons.Default.Flight
    CheatIconType.JETPACK -> Icons.Default.RocketLaunch
    CheatIconType.FLYING_CAR, CheatIconType.HANDLING -> Icons.Default.DirectionsCar
    CheatIconType.WATER_CAR, CheatIconType.WEATHER_RAIN -> Icons.Default.WaterDrop
    CheatIconType.EXPLOSION -> Icons.Default.Bolt
    CheatIconType.WEATHER_SUN -> Icons.Default.WbSunny
    CheatIconType.TIME_SLOW, CheatIconType.TIME_FAST -> Icons.Default.Speed
    CheatIconType.POWER -> Icons.Default.FlashOn
    CheatIconType.MACRO -> Icons.Default.Build
  }
