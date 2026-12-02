package com.dsharnessmobile.shell.deck

import org.junit.Assert.*
import org.junit.Test

class StartupFailureTest {
  @Test fun httpAuthenticationAndServerFailureHaveDifferentGuidance() {
    assertEquals(StartupCheck.AUTH,StartupCheck.http(401))
    assertEquals(StartupCheck.AUTH,StartupCheck.http(403))
    assertEquals(StartupCheck.HTTP,StartupCheck.http(503))
    assertEquals(StartupCheck.HTTP,StartupCheck.http(302))
  }

  @Test fun acceptsTheDshSessionCookieRedirectOnlyOnTheSameOrigin() {
    val source=java.net.URI("http://127.0.0.1:3080/")
    assertTrue(acceptedSessionResponse(303,source,"/"))
    assertTrue(acceptedSessionResponse(200,source,null))
    for (target in listOf(null,"//example.org/","http://127.0.0.1:3081/","http://user@127.0.0.1:3080/"))
      assertFalse(acceptedSessionResponse(303,source,target))
    assertFalse(acceptedSessionResponse(401,source,"/"))
  }

  @Test fun keepUnknownErrorsAtTheirSourceStage() {
    assertEquals(StartupCheck.WORKER,StartupCheck.fromWire("WORKER",StartupCheck.GUEST))
    assertEquals(StartupCheck.GUEST,StartupCheck.fromWire("NEW_DD_CODE",StartupCheck.GUEST))
    assertEquals(Recovery.STORAGE,StartupCheck.ARCHIVE_SPACE.recovery)
    assertEquals(Recovery.WEBVIEW,StartupCheck.PAINT.recovery)
  }

  @Test fun redactSessionAndPairingSecretsOnErrorScreens() {
    assertEquals("GET /?token=… failed",diagnosticText("GET /?token=secret failed"))
    assertEquals("",diagnosticText("const displayEndpoint = private credential"))
  }
}
