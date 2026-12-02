package com.dsharnessmobile.shell.deck

import com.dsharnessmobile.shell.BuildConfig
import java.io.File
import java.util.zip.ZipFile
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** The ARM64 validation tests run against precisely the APK that is installed. */
class DeckArtifactTest {
  @Test fun packagingContainsBothBackendsWithoutTheArchive() {
    val type = BuildConfig.BUILD_TYPE
    val apk = File("build/outputs/apk/deck/$type/app-deck-$type.apk")
    assertTrue("Missing $type APK", apk.isFile)
    ZipFile(apk).use { zip ->
      assertNull(zip.getEntry("assets/snapshot.tar.xz"))
      assertNotNull(zip.getEntry("assets/deck-engine.js"))
      for (name in listOf("bionilux-loader", "dsh_linux_xz", "dsh_phone_control_core", "dsh_rootfs_verify"))
        assertNotNull(zip.getEntry("lib/arm64-v8a/lib$name.so"))
      fun assetText(name: String) = zip.getInputStream(zip.getEntry("assets/$name")).bufferedReader().use { it.readText() }
      val expected = "398739bc0ca538c465a0e15d9f34392ecc9a16b85ecb0b3a41ec63ac2eae191c"
      assertEquals(expected, assetText("snapshot.sha256").trim())
      assertEquals(expected, JSONObject(assetText("plugin-hard-manifest.json")).getString("fingerprint"))
    }
  }
}
