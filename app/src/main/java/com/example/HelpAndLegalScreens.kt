package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun HelpScreen(
  onOpenImeSettings: () -> Unit,
  onOpenImePicker: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val supportEmail = context.getString(R.string.support_email)

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      SectionCard(
        icon = Icons.Default.HelpOutline,
        title = "How to Use GTA Cheats-YV",
        body =
          "1. Enable 'GTA Cheats-YV Keyboard' in System Input Settings.\n" +
            "2. Switch your active input method to 'GTA Cheats-YV Keyboard'.\n" +
            "3. Grant 'Display Over Other Apps' and tap Start Bubble.\n" +
            "4. Test inside the home screen Sandbox first to see codes type automatically.\n" +
            "5. Open GTA III, Vice City, San Andreas, or Chinatown Wars on Android, tap the YV floating bubble, and tap any cheat button once.",
      )
    }

    item {
      SectionCard(
        icon = Icons.Default.Keyboard,
        title = "How Cheats Activate in Mobile GTA",
        body =
          "• Definitive Edition Mobile (Netflix / Rockstar Trilogy): Open Pause -> Options -> Accessibility -> Enter Cheat Code, tap the input box, then tap any cheat in the floating bubble (TXT / KEY mode). Fully supported on modern Android.\n" +
            "• Chinatown Wars Mobile: Open your Safehouse Replay Board cheat input, tap the text field, then tap any cheat.\n" +
            "• Classic Mobile Ports (GTA III / Vice City / San Andreas): Older builds accept software IME keys directly during gameplay (try KEY, CAPS, or IME mode chip in the floating header). Note: Rockstar's newer 64-bit patches (such as GTA III v1.10+ and GTA SA v2.10/v2.11+) and Android 11–16 sandboxing often ignore unrooted virtual keyboards during live gameplay without a physical Bluetooth/USB keyboard or Definitive Edition's cheat dialog.\n" +
            "• Characters missing on older builds? Raise Keystroke Speed to 25ms–40ms or switch between KEY / CAPS / IME modes.\n" +
            "• Need to type normally again? Tap 'Restore Normal Keyboard' on Setup or tap 'Switch Keyboard' on the mini QWERTY bar.",
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = onOpenImeSettings,
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Text("IME Settings")
          }
          OutlinedButton(
            onClick = onOpenImePicker,
            modifier = Modifier.weight(1f).height(48.dp),
          ) {
            Text("Switch Keyboard")
          }
        }
      }
    }

    item {
      SectionCard(
        icon = Icons.Default.Email,
        title = "Support & Feedback",
        body =
          "Need help on your Android device (Android 8.0 through Android 16+) or want to suggest a macro preset? Reach out anytime:\n\nSupport Mail: $supportEmail",
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = { openSupportEmail(context, supportEmail) },
            modifier = Modifier.weight(1f).height(48.dp).testTag("help_email_support_button"),
          ) {
            Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Email Support")
          }
          OutlinedButton(
            onClick = { copyEmailToClipboard(context, supportEmail) },
            modifier = Modifier.height(48.dp).testTag("help_copy_email_button"),
          ) {
            Icon(Icons.Default.ContentCopy, contentDescription = "Copy support email", modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Copy")
          }
        }
      }
    }
  }
}

@Composable
fun PrivacyAndTermsScreen(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val supportEmail = context.getString(R.string.support_email)

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    item {
      SectionCard(
        icon = Icons.Default.Lock,
        title = "Privacy Policy (100% Offline)",
        body =
          "App Name: GTA Cheats Floating Keyboard (GTA Cheats-YV)\nPackage ID: in.gtacheats.yourview\nContact: $supportEmail\n\n" +
            "• Zero Internet Access: This app does NOT declare or use the INTERNET permission. It cannot transmit, upload, or share any data.\n" +
            "• Zero Data Collection: We do not collect personal info, device identifiers, keystroke logs, analytics, crash telemetry, or advertising IDs.\n" +
            "• Local-Only Storage: Your custom cheat buttons, combo macros, bubble coordinates, opacity, and Dark/Light theme preferences are stored strictly locally on your device using Android SharedPreferences and are erased when you uninstall the app.\n" +
            "• No Keylogging: The built-in InputMethodService (GTA Cheats-YV Keyboard) never records or stores anything you type outside your explicit custom cheat definitions.",
      )
    }

    item {
      SectionCard(
        icon = Icons.Default.Layers,
        title = "Permissions Disclosure (Google Play Compliance)",
        body =
          "Every permission requested is strictly necessary for core user-initiated features:\n\n" +
            "• SYSTEM_ALERT_WINDOW (Display Over Other Apps): Displays the movable 48dp YV bubble and single-tap cheat drawer over gameplay only when you start the overlay.\n" +
            "• FOREGROUND_SERVICE & FOREGROUND_SERVICE_SPECIAL_USE: Keeps the floating cheat bubble responsive during gameplay with a visible persistent notification.\n" +
            "• POST_NOTIFICATIONS: Shows the persistent notification with quick Show/Hide and Stop controls.\n" +
            "• BIND_INPUT_METHOD: Registers 'GTA Cheats-YV Keyboard' so single-tap cheat buttons can dispatch standard KeyEvents when you select it.",
      )
    }

    item {
      SectionCard(
        icon = Icons.Default.Gavel,
        title = "Terms of Use & Independent Disclaimer",
        body =
          "• Single-Player Utility: GTA Cheats-YV is an independent, offline keyboard and macro utility designed purely for single-player classic mobile titles on your own device. It does not modify game binaries, memory, APKs, or save files, and must never be used to disrupt online multiplayer modes.\n" +
            "• Trademark Disclaimer: GTA, Grand Theft Auto, GTA III, Vice City, San Andreas, and Chinatown Wars are registered trademarks of Rockstar Games / Take-Two Interactive Software, Inc. GTA Cheats-YV is an independent utility and is not affiliated with, endorsed by, or sponsored by Rockstar Games.\n" +
            "• Limitation of Liability: Provided 'as is' for personal entertainment. Contact $supportEmail for support or policy questions.",
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = { openSupportEmail(context, supportEmail) },
            modifier = Modifier.weight(1f).height(48.dp).testTag("legal_email_support_button"),
          ) {
            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Contact: $supportEmail")
          }
        }
      }
    }
  }
}

@Composable
private fun SectionCard(
  icon: ImageVector,
  title: String,
  body: String,
  footer: (@Composable () -> Unit)? = null,
) {
  Card(
    modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(22.dp),
        )
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      }
      Text(
        text = body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      footer?.invoke()
    }
  }
}

private fun openSupportEmail(context: Context, email: String) {
  val intent =
    Intent(Intent.ACTION_SENDTO).apply {
      data = Uri.parse("mailto:$email")
      putExtra(Intent.EXTRA_SUBJECT, "GTA Cheats-YV Support")
    }
  runCatching {
    context.startActivity(Intent.createChooser(intent, "Contact Support"))
  }.onFailure {
    copyEmailToClipboard(context, email)
  }
}

private fun copyEmailToClipboard(context: Context, email: String) {
  val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
  clipboard?.setPrimaryClip(ClipData.newPlainText("Support Email", email))
  Toast.makeText(context, "Copied: $email", Toast.LENGTH_SHORT).show()
}
