package com.dsharnessmobile.shell.deck

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal object BuiltinArchive {
  private const val BYTES = 168206700L
  private const val URL_PATH = "https://github.com/kelai141/dsh-mobile-apk/releases/download/v0.15.0-preview/snapshot-arm64.tar.xz"

  private fun archive(context: Context): File {
    val digest = context.assets.open("snapshot.sha256").bufferedReader().use { it.readText().trim() }
    require(digest.matches(Regex("[a-f0-9]{64}")))
    return File(context.noBackupFilesDir, "builtin/$digest.tar.xz")
  }

  fun available(context: Context) = archive(context).let { it.isFile && it.length() == BYTES }

  private inline fun <T> save(block: () -> T): T = try { block() } catch (e:IOException) {
    throw StartupFailure(StartupCheck.ARCHIVE_SAVE,e.message.orEmpty())
  }

  @Synchronized fun download(context: Context, progress: (Int) -> Unit) {
    val dest = archive(context)
    if (available(context)) return
    if (!dest.parentFile!!.isDirectory && !dest.parentFile!!.mkdirs()) throw StartupFailure(StartupCheck.ARCHIVE_SAVE,"mkdir builtin")
    if (dest.parentFile!!.usableSpace < BYTES + 924887040L) throw StartupFailure(StartupCheck.ARCHIVE_SPACE,"")
    val tmp = save { File.createTempFile("snapshot-", ".part", dest.parentFile) }
    val connection = (URL(URL_PATH).openConnection() as HttpURLConnection).apply { connectTimeout = 20_000; readTimeout = 30_000 }
    try {
      val digest = MessageDigest.getInstance("SHA-256")
      var bytes = 0L
      var percent = -1
      val status = connection.responseCode
      if (status !in 200..299) throw StartupFailure(StartupCheck.ARCHIVE_DOWNLOAD,"HTTP $status")
      connection.getInputStream().use { input ->
        save { tmp.outputStream() }.use { output ->
          val buffer = ByteArray(128 * 1024)
          while (true) {
            if (Thread.currentThread().isInterrupted) throw IOException("Cancelled")
            val n = input.read(buffer)
            if (n < 0) break
            bytes += n
            if (bytes > BYTES) throw StartupFailure(StartupCheck.ARCHIVE_VERIFY,"$bytes > $BYTES bytes")
            save { output.write(buffer, 0, n) }
            digest.update(buffer, 0, n)
            val current = (100 * bytes / BYTES).toInt()
            if (current != percent) { percent = current; progress(current) }
          }
          save { output.fd.sync() }
        }
      }
      val hash = digest.digest().joinToString("") { "%02x".format(it) }
      if (bytes != BYTES || dest.name != "$hash.tar.xz") throw StartupFailure(StartupCheck.ARCHIVE_VERIFY,if(bytes!=BYTES) "$bytes / $BYTES bytes" else "SHA-256 mismatch")
      if (!tmp.renameTo(dest)) throw StartupFailure(StartupCheck.ARCHIVE_SAVE,"rename failed")
    } finally {
      tmp.delete()
      connection.disconnect()
    }
  }
}
