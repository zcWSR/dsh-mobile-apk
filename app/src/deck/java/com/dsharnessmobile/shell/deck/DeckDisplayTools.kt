package com.dsharnessmobile.shell.deck

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.net.LocalSocket
import java.net.InetAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.net.ssl.X509ExtendedKeyManager
import java.security.Principal
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.security.auth.x500.X500Principal
import android.util.Log
import com.dsharnessmobile.shell.nativecontrol.NativeControlFrames
import com.dsharnessmobile.shell.nativecontrol.NativeControlRuntime
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import android.net.LocalSocketAddress

/** Display tools use a separate DD entry point. The original native socket stays private. */
internal object DeckDisplayTools {
  private val pool = ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(4))
  private var server: SSLServerSocket? = null
  private var certificate = ""
  private val credential = ByteArray(32).also { SecureRandom().nextBytes(it) }
  // Display actions target the owned virtual screen. Host diagnostics and animation settings are screen-independent.
  private val arguments = mapOf(
    "vdCreate" to setOf("session","width","height","densityDpi"),
    "vdInfo" to setOf("session"), "vdDestroy" to setOf("session"),
    "vdLaunchApp" to setOf("session","pkg"),
    "shExec" to setOf("command"), "prepareEnvironment" to setOf("restore"),
    "global" to setOf("action"), "snapshot" to emptySet(), "nodeText" to setOf("ref"),
    "screenshot" to emptySet(), "readRegion" to setOf("x1","y1","x2","y2"),
    "click" to setOf("x","y","ref"), "longClick" to setOf("x","y","ref"),
    "setText" to setOf("text","ref","clear"), "keyEvent" to setOf("key"),
    "scroll" to setOf("x","y","ref","direction"),
    "swipe" to setOf("x1","y1","x2","y2","durationMs")
  )
  private val operations = arguments.keys
  private val diagnostics = setOf("id", "whoami", "uptime", "uname -m", "wm size", "wm density",
    "getprop ro.product.model", "getprop ro.build.version.sdk", "getprop ro.build.version.release")
  private fun targetMatches(op: String, request: JSONObject): Boolean =
    if (op == "shExec" || op == "prepareEnvironment") !request.has("screenId")
    else request.optString("screenId") == "virtual-1"


  @Synchronized fun start(context: Context): JSONObject {
    val app = context.applicationContext
    if (server == null) {
      val alias = "deck-display-tools-tls"
      val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
      if (!store.containsAlias(alias)) {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
          .setAlgorithmParameterSpec(java.security.spec.ECGenParameterSpec("secp256r1"))
          .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384)
          .setCertificateSubject(X500Principal("CN=localhost")).build()
        KeyPairGenerator.getInstance("EC", "AndroidKeyStore").apply { initialize(spec); generateKeyPair() }
      }
      val keys = object : X509ExtendedKeyManager() {
        override fun chooseServerAlias(type: String?, issuers: Array<out Principal>?, socket: Socket?) = if (type == "EC") alias else null
        override fun getServerAliases(type: String?, issuers: Array<out Principal>?) = if (type == "EC") arrayOf(alias) else null
        override fun chooseClientAlias(types: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        override fun getClientAliases(type: String?, issuers: Array<out Principal>?): Array<String>? = null
        override fun getPrivateKey(name: String?) = if (name == alias) store.getKey(alias, null) as java.security.PrivateKey else null
        override fun getCertificateChain(name: String?) = if (name == alias) arrayOf(store.getCertificate(alias) as X509Certificate) else null
      }
      val tls = SSLContext.getInstance("TLS").apply { init(arrayOf(keys), null, null) }
      val socket = tls.serverSocketFactory.createServerSocket(0, 8, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
      certificate = Base64.encodeToString(store.getCertificate(alias).encoded, Base64.NO_WRAP)
      server = socket
      Thread({
        while (true) {
          val conn = try { socket.accept() } catch (_: java.io.IOException) { break }
          try { pool.execute { conn.use { serve(app, it) } } }
          catch (_: java.util.concurrent.RejectedExecutionException) { conn.close() }
        }
      }, "deck-display-tools").apply { isDaemon = true; start() }
    }
    com.dsharnessmobile.shell.ShizukuTransport.kickBind(app)
    NativeControlRuntime.ensureStarted(app)
    return JSONObject().put("port", requireNotNull(server).localPort).put("certificate", certificate)
      .put("key", Base64.encodeToString(credential, Base64.NO_WRAP))
  }

  private fun serve(app: Context, conn: Socket) {
    try {
      conn.soTimeout = 8000
      val supplied = ByteArray(credential.size)
      DataInputStream(conn.getInputStream()).readFully(supplied)
      if (!MessageDigest.isEqual(credential, supplied)) return
      val request = NativeControlFrames.readRequest(conn.getInputStream())
      val method = request.getString("method")
      val op = request.optString("operation")
      val enabled = app.getSharedPreferences("environment", Context.MODE_PRIVATE).getString("backend", "") == "dd"
      if (enabled && method == "execute" && op == "postWorkReport") {
        NativeControlFrames.writeResponse(conn.outputStream, receiveReport(app, request))
        return
      }
      val allowed = enabled && (method == "capabilities" || (method == "execute" && op in operations &&
        targetMatches(op, request) && validArgs(op, request.optJSONObject("args"))))
      val result = if (allowed) exchange(app, request) else JSONObject().put("ok", false)
        .put("protocolVersion", 1).put("code", "deck-operation-unavailable").put("executed", "no")
        .put("screenId", request.opt("screenId") ?: JSONObject.NULL)
        .apply { if (request.has("callId")) put("callId", request.getString("callId")) }
      if (method == "capabilities" && result.optBoolean("ok")) {
        val ops = result.optJSONArray("operations") ?: JSONArray()
        result.put("operations", JSONArray((0 until ops.length()).map { ops.optString(it) }.filter { it in operations }))
      }
      NativeControlFrames.writeResponse(conn.outputStream, result)
    } catch (e: Exception) { Log.w("DeckDisplayTools", "display request failed", e) }
  }

  // The guest event plugin uses the existing paired socket without registering a model tool.
  @Synchronized private fun receiveReport(app: Context, request: JSONObject): JSONObject {
    val id = request.getString("callId")
    val entry = request.getJSONObject("args")
    val fields = setOf("kind","ts","sessionId","title","summary","body","durationMs","durationLabel",
      "toolCount","turn","outcome","outcomeLabel","popup","presentedFiles")
    require(entry.optString("kind") == "report" && entry.optString("sessionId").length in 1..256 &&
      entry.keys().asSequence().all { it in fields })
    val prefs = app.getSharedPreferences("deck-report-receipts", Context.MODE_PRIVATE)
    val receipts = prefs.getString("recent","").orEmpty().split(',').filter { it.isNotEmpty() }
    if (id !in receipts) {
      val result = com.dsharnessmobile.shell.NotifyStore.dispatch(app, entry.toString())
      if (result == null || result == com.dsharnessmobile.shell.NotifyCenter.Result.ERROR)
        return JSONObject().put("ok",false)
      if (!prefs.edit().putString("recent", (receipts + id).takeLast(128).joinToString(",")).commit())
        return JSONObject().put("ok",false)
    }
    return JSONObject().put("ok",true)
  }

  private fun validArgs(op: String, args: JSONObject?): Boolean {
    val keys = arguments[op] ?: return false
    if (args == null || ("session" in keys && args.optString("session").isBlank())) return false
    if (!args.keys().asSequence().all { it in keys }) return false
    if (op == "global" && args.optString("action") != "back") return false
    if (op == "shExec" && args.optString("command") !in diagnostics) return false
    if (op == "prepareEnvironment" && args.has("restore") && args.opt("restore") !is Boolean) return false
    for ((key, range) in mapOf("width" to 64..4096, "height" to 64..4096, "densityDpi" to 120..640)) {
      if (args.has(key) && (args.opt(key) !is Int || args.getInt(key) !in range)) return false
    }
    return true
  }

  private fun exchange(app: Context, request: JSONObject): JSONObject {
    val path = File(app.filesDir, ".native-control/control-v1.sock").absolutePath
    return LocalSocket().use { sock ->
      sock.connect(LocalSocketAddress(path, LocalSocketAddress.Namespace.FILESYSTEM))
      sock.soTimeout = 16000
      NativeControlFrames.writeResponse(sock.outputStream, request)
      val input = DataInputStream(sock.inputStream)
      val size = input.readInt()
      require(size in 1..NativeControlFrames.MAX_RESPONSE_BYTES)
      val body = ByteArray(size)
      input.readFully(body)
      JSONObject(String(body, Charsets.UTF_8))
    }
  }
}
