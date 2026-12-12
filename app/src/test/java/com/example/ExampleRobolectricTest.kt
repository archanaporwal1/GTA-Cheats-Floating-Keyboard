package com.example

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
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
  fun `repository persists custom cheats macros and settings`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val repo = CheatRepository(context)

    val iii = repo.getBuiltInCheats(GameTitle.GTA_III)
    val vc = repo.getBuiltInCheats(GameTitle.VICE_CITY)
    val sa = repo.getBuiltInCheats(GameTitle.SAN_ANDREAS)
    assertEquals(24, iii.size)
    assertEquals(47, vc.size)
    assertEquals(82, sa.size)
    assertEquals(iii.size, iii.map { it.id }.distinct().size)
    assertEquals(vc.size, vc.map { it.id }.distinct().size)
    assertEquals(sa.size, sa.map { it.id }.distinct().size)

    val custom = repo.addCustomCheat("LCS Health", "Test", "ab-12!", CheatCategory.PLAYER)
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
    assertEquals(50L, repo.settingsFlow.value.keystrokeDelayMs)
    assertEquals(0.30f, repo.settingsFlow.value.bubbleOpacity, 0.001f)
    assertFalse(repo.settingsFlow.value.isDarkTheme)

    val reloaded = CheatRepository(context)
    assertTrue(reloaded.customCheatsFlow.value.any { it.id == custom.id })
    assertTrue(reloaded.customCheatsFlow.value.any { it.id == macro.id })
    assertFalse(reloaded.settingsFlow.value.isDarkTheme)
  }
}
