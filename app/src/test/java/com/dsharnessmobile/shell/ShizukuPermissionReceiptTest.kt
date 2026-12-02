package com.dsharnessmobile.shell

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ShizukuPermissionReceiptTest {
  private fun snapshot(granted: Boolean = false, running: Boolean = true) =
    JSONObject().put("running", running).put("granted", granted).put("ok", false)

  @Test fun pendingManagerDialogIsASuccessfullySentRequest() {
    val answer = shizukuPermissionReceipt(snapshot()) { true }
    assertTrue(answer.getBoolean("ok"))
    assertTrue(answer.getBoolean("requested"))
    assertFalse(answer.getBoolean("granted"))
  }

  @Test fun grantedButNotBoundDoesNotAskAgain() {
    val answer = shizukuPermissionReceipt(snapshot(granted = true)) { error("unexpected request") }
    assertTrue(answer.getBoolean("ok"))
    assertFalse(answer.getBoolean("requested"))
  }

  @Test fun binderFailureAndStoppedServiceReportAFailureReason() {
    val failed = shizukuPermissionReceipt(snapshot()) { false }
    val stopped = shizukuPermissionReceipt(snapshot(running = false)) { error("unexpected request") }
    for (answer in listOf(failed, stopped)) {
      assertFalse(answer.getBoolean("ok"))
      assertFalse(answer.getBoolean("requested"))
      assertEquals("bridge-error", answer.getString("reason"))
    }
  }
}
