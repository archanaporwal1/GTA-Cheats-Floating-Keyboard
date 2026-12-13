package com.example

import android.content.Context
import android.content.pm.PackageManager
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

  @Test
  fun `verify app identity strings and offline manifest permissions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("GTA Cheats-YV", context.getString(R.string.app_name))
    assertEquals("GTA Cheats-YV Keyboard", context.getString(R.string.ime_name))
    assertEquals("yourview.in@gmail.com", context.getString(R.string.support_email))

    val pkgInfo =
      context.packageManager.getPackageInfo(
        context.packageName,
        PackageManager.GET_PERMISSIONS,
      )
    val permissions = pkgInfo.requestedPermissions?.toList().orEmpty()
    assertFalse("App must not declare INTERNET permission", permissions.contains(android.Manifest.permission.INTERNET))
    assertTrue(permissions.contains(android.Manifest.permission.SYSTEM_ALERT_WINDOW))
  }

  @Test
  fun `repository persists custom cheats macros and settings via shared singleton`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = CheatRepository.getInstance(context)
    val secondRef = CheatRepository.getInstance(context)
    assertSame(repo, secondRef)

    assertEquals(5, GameTitle.entries.size)
    val iii = repo.getBuiltInCheats(GameTitle.GTA_III)
    val vc = repo.getBuiltInCheats(GameTitle.VICE_CITY)
    val sa = repo.getBuiltInCheats(GameTitle.SAN_ANDREAS)
    val cw = repo.getBuiltInCheats(GameTitle.CHINATOWN_WARS)

    assertEquals(25, iii.size)
    assertEquals(57, vc.size)
    assertEquals(127, sa.size)
    assertEquals(17, cw.size)

    val allBuiltInGames = listOf(iii, vc, sa, cw)
    allBuiltInGames.forEach { list ->
      assertEquals(list.size, list.map { it.id }.distinct().size)
      assertTrue(list.all { it.code.isNotEmpty() && it.code == CheatRepository.sanitizeCheatCode(it.code) })
    }

    val custom = repo.addCustomCheat("SA Armor", "Test", "ab-12!", CheatCategory.PLAYER)
    assertEquals("AB12", custom.code)

    val macro =
      repo.addCustomMacro(
        label = "Starter",
        description = "Combo",
        codes = listOf("hesoyam", "aezakmi"),
        gapMs = 150L,
      )
    assertTrue(macro.isMacro)
    assertEquals(listOf("HESOYAM", "AEZAKMI"), macro.effectiveSequence())

    repo.updateSettings { it.copy(keystrokeDelayMs = 99L, bubbleOpacity = 0.1f, isDarkTheme = false) }
    assertEquals(60L, repo.settingsFlow.value.keystrokeDelayMs)
    assertEquals(0.30f, repo.settingsFlow.value.bubbleOpacity, 0.001f)
    assertFalse(repo.settingsFlow.value.isDarkTheme)

    val reloaded = CheatRepository(context)
    assertTrue(reloaded.customCheatsFlow.value.any { it.id == custom.id })
    assertTrue(reloaded.customCheatsFlow.value.any { it.id == macro.id })
    assertFalse(reloaded.settingsFlow.value.isDarkTheme)
  }

  @Test
  fun `ime service differentiates game windows from real text editors and preserves FrameLayout params`() {
    assertFalse(CheatImeService.isRealEditableField(null))
    assertFalse(
      CheatImeService.isRealEditableField(
        EditorInfo().apply { inputType = InputType.TYPE_NULL }
      )
    )
    assertFalse(
      CheatImeService.isRealEditableField(
        EditorInfo().apply {
          inputType = InputType.TYPE_CLASS_TEXT
          initialSelStart = -1
          initialSelEnd = -1
        }
      )
    )
    assertTrue(
      CheatImeService.isRealEditableField(
        EditorInfo().apply {
          inputType = InputType.TYPE_CLASS_TEXT
          initialSelStart = 0
          initialSelEnd = 0
        }
      )
    )
    assertEquals(KeyEvent.KEYCODE_H, CheatImeService.charToKeyCode('h'))
    assertEquals(KeyEvent.KEYCODE_9, CheatImeService.charToKeyCode('9'))

    val controller = Robolectric.buildService(CheatImeService::class.java).create()
    val service = controller.get()
    assertTrue(ImeBridge.isServiceBound())

    val hostFrame = FrameLayout(service)
    val inputView = service.onCreateInputView()
    hostFrame.addView(inputView)

    ImeBridge.setStealthWarmup(true)
    assertTrue(ImeBridge.isStealthActive)
    service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }, false)
    assertTrue(inputView.layoutParams is FrameLayout.LayoutParams)
    ImeBridge.setStealthWarmup(false)
    assertFalse(ImeBridge.isStealthActive)

    ImeBridge.setInjectingInGame(true)
    service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_NULL }, false)
    assertTrue(inputView.layoutParams is FrameLayout.LayoutParams)

    ImeBridge.setInjectingInGame(false)
    service.onStartInputView(EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }, false)
    assertTrue(inputView.layoutParams is FrameLayout.LayoutParams)

    controller.destroy()
    assertFalse(ImeBridge.isServiceBound())
  }
}
