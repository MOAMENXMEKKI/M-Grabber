package com.example

import com.example.data.DownloadMode
import com.example.data.DownloadState
import com.example.data.DownloadStatus
import com.example.data.SupportedPlatform
import com.example.engine.UrlSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UrlSupportTest {

  @Test
  fun `extracts url from shared text and detects platform`() {
    val text = "شاهد هذا الفيديو https://music.youtube.com/watch?v=abc123def! رائع"
    val url = UrlSupport.extractUrl(text)
    assertEquals("https://music.youtube.com/watch?v=abc123def", url)
    assertTrue(UrlSupport.isSupported(url!!))
    assertTrue(UrlSupport.isYouTubeMusic(url))
    assertEquals(SupportedPlatform.YOUTUBE_MUSIC, UrlSupport.detectPlatform(url))
  }

  @Test
  fun `upgrades pinterest and twitter image urls to original quality`() {
    val pin = "https://i.pinimg.com/236x/aa/bb/cc/sample.jpg"
    assertEquals(
      "https://i.pinimg.com/originals/aa/bb/cc/sample.jpg",
      UrlSupport.upgradePinterestImageUrl(pin),
    )

    val tw = "https://pbs.twimg.com/media/XYZ123?format=jpg&name=small"
    val upgraded = UrlSupport.upgradeTwitterImageUrl(tw)
    assertTrue(upgraded.contains("format=jpg"))
    assertTrue(upgraded.contains("name=orig"))
  }

  @Test
  fun `parses twitter status user and id`() {
    val ref = UrlSupport.parseTwitterStatus("https://x.com/AndroidDev/status/1234567890?s=20")
    assertNotNull(ref)
    assertEquals("AndroidDev", ref?.user)
    assertEquals("1234567890", ref?.statusId)
  }

  @Test
  fun `youtube music auto mode resolves to audio in download state`() {
    val item = DownloadState.enqueue("https://music.youtube.com/watch?v=xyz", DownloadMode.AUTO)
    assertEquals(DownloadMode.AUDIO, item.mode)
    assertEquals(DownloadStatus.QUEUED, item.status)
    DownloadState.remove(item.id)
  }
}
