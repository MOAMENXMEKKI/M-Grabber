package com.example

import com.example.data.UpdateManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {
  @Test
  fun comparesSemanticVersionsCorrectly() {
    assertTrue(UpdateManager.isNewerVersion("v1.1", "1.0"))
    assertTrue(UpdateManager.isNewerVersion("v2.0.0", "1.9.9"))
    assertTrue(UpdateManager.isNewerVersion("1.0.1", "1.0"))
    assertFalse(UpdateManager.isNewerVersion("v1.0", "1.0"))
    assertFalse(UpdateManager.isNewerVersion("v0.9", "1.0"))
    assertFalse(UpdateManager.isNewerVersion("v1.0.0", "1.0"))
  }
}
