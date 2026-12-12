package com.example

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExampleUnitTest {

  @Test
  fun `charToKeyCode maps A-Z and 0-9 accurately`() {
    assertEquals(KeyEvent.KEYCODE_A, CheatImeService.charToKeyCode('a'))
    assertEquals(KeyEvent.KEYCODE_Z, CheatImeService.charToKeyCode('Z'))
    assertEquals(KeyEvent.KEYCODE_0, CheatImeService.charToKeyCode('0'))
    assertEquals(KeyEvent.KEYCODE_9, CheatImeService.charToKeyCode('9'))
    assertNull(CheatImeService.charToKeyCode('-'))
    assertNull(CheatImeService.charToKeyCode(' '))
  }

  @Test
  fun `sanitizeCheatCode strips spaces and symbols`() {
    assertEquals("HESOYAM", CheatRepository.sanitizeCheatCode(" hesoyam! "))
    assertEquals("CHITTY123", CheatRepository.sanitizeCheatCode("chitty-123"))
  }
}
