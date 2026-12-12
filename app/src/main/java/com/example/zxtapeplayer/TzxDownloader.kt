package com.example.zxtapeplayer

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.FilterInputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.zip.ZipException
import java.net.URI
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.net.ssl.HttpsURLConnection

internal object TzxDownloader {
    private const val LIMIT = 32 * 1024 * 1024
    fun isAllowedPath(path: String): Boolean {
        val lower = path.lowercase(Locale.ROOT)
        return (path.startsWith("/zxdb/sinclair/") || path.startsWith("/pub/sinclair/")) &&
            !path.contains('\\') && !path.contains('%') && !path.contains("//") &&
            path.split('/').none { it == "." || it == ".." || it.equals("denied", true) } &&
            (lower.endsWith(".tzx") || lower.endsWith(".tzx.zip") || lower.endsWith(".tap") || lower.endsWith(".tap.zip")) && path.none { it.isISOControl() }
    }
    fun download(tape: ZxTape, request: ZxRequest): List<Pair<ByteArray, String>> {
        val path = tape.path
        val lower = path.lowercase(Locale.ROOT)
        require(isAllowedPath(path)) { "Unsupported download path" }
        val connection = URI("https", "spectrumcomputing.co.uk", path, null).toURL().openConnection() as HttpsURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", "ZX-Spectrum-Tape-Player/1.4.0")
        try {
            request.attach(connection)
            val code = connection.responseCode
            if (code != 200) throw IOException("Download failed (HTTP $code)")
            if (connection.contentLengthLong > LIMIT) throw IOException("Download exceeds 32 MiB limit")
            return connection.inputStream.use { input ->
                val bounded = object : FilterInputStream(input) {
                    private var count = 0L
                    private fun account(n: Int) {
                        if (n > 0) count += n
                        if (count > LIMIT) throw IOException("Download exceeds 32 MiB limit")
                    }
                    override fun read(): Int { request.check(); return super.read().also { if (it >= 0) account(1) } }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        request.check(); return super.read(b, off, len).also { account(it) }
                    }
                }
                if (lower.endsWith(".zip")) unpackStream(bounded, request)
                else listOf(readLimited(bounded, LIMIT, request) to path.substringAfterLast('/'))
            }
        } finally { request.detach(); connection.disconnect() }
    }
    internal fun unpack(bytes: ByteArray, request: ZxRequest): List<Pair<ByteArray, String>> = unpackStream(bytes.inputStream(), request)

    private fun unpackStream(input: InputStream, request: ZxRequest): List<Pair<ByteArray, String>> {
        val result = mutableListOf<Pair<ByteArray, String>>()
        var remaining = LIMIT
        var entries = 0
        val buffer = ByteArray(8192)
        ZipInputStream(input).use { zip ->
            while (true) {
                request.check()
                val entry = zip.nextEntry ?: break
                if (++entries > 256) throw IOException("ZIP contains too many entries (maximum 256)")
                val keep = !entry.isDirectory && (entry.name.endsWith(".tzx", true) || entry.name.endsWith(".tap", true))
                val out = if (keep) ByteArrayOutputStream() else null
                while (true) {
                    request.check()
                    val n = zip.read(buffer)
                    if (n < 0) break
                    if (n > remaining) throw IOException("ZIP exceeds 32 MiB expanded size limit")
                    remaining -= n
                    out?.write(buffer, 0, n)
                }
                if (out != null) result.add(out.toByteArray() to entry.name)
                zip.closeEntry()
            }
        }
        request.check()
        if (result.isEmpty()) throw IOException("ZIP contains no TAP or TZX files")
        return result
    }
    fun errorMessage(e: Exception): String = when (e) {
        is SocketTimeoutException -> "Connection timed out. Please try again."
        is UnknownHostException -> "Server not reachable. Check your internet connection."
        is ZipException -> "Invalid or damaged ZIP archive."
        else -> e.message ?: "Could not download tape"
    }
    private fun readLimited(input: InputStream, limit: Int, request: ZxRequest): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            request.check()
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val n = input.read(buffer)
            if (n < 0) break
            if (n > limit - out.size()) throw IOException("File exceeds size limit")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
