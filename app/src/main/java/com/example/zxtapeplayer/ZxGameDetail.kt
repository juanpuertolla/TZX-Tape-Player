package com.example.zxtapeplayer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import java.net.URI
import javax.net.ssl.HttpsURLConnection

private object ZxImages {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    fun load(path: String, request: ZxRequest): Bitmap? {
        cache.get(path)?.let { return it }
        if (!path.startsWith('/') || path.startsWith("//") || path.contains("/denied/", true)) return null
        val hosts = if (path.startsWith("/zxscreens/")) listOf("api.zxinfo.dk", "zxinfo.dk") else listOf("spectrumcomputing.co.uk")
        for (host in hosts) {
            try {
                request.check()
                val url = URI("https", host, path, null).toURL()
                val connection = url.openConnection() as HttpsURLConnection
                connection.connectTimeout = 8000
                connection.readTimeout = 12000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "ZX-Spectrum-Tape-Player/1.4.0")
                try {
                    request.attach(connection)
                    if (connection.responseCode != 200) continue
                    val bytes = connection.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            request.check()
                            val n = input.read(buf)
                            if (n < 0) break
                            if (out.size() + n > 8 * 1024 * 1024) throw java.io.IOException("Image too large")
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    if (opts.outWidth <= 0 || opts.outHeight <= 0) continue
                    opts.inSampleSize = 1
                    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1200) opts.inSampleSize *= 2
                    opts.inJustDecodeBounds = false
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: continue
                    request.check()
                    cache.put(path, bitmap)
                    return bitmap
                } finally { request.detach(); connection.disconnect() }
            } catch (e: Exception) { if (e is CancellationException) throw e }
        }
        return null
    }
}

@Composable
private fun ZxPicture(path: String?, label: String, modifier: Modifier = Modifier) {
    var bitmap by remember(path) { mutableStateOf<Bitmap?>(null) }
    var busy by remember(path) { mutableStateOf(path != null) }
    val request = remember(path) { ZxRequest(20) }
    DisposableEffect(request) { onDispose { request.cancel() } }
    LaunchedEffect(path) {
        bitmap = path?.let { withContext(Dispatchers.IO) { request.use { active -> ZxImages.load(it, active) } } }
        request.close()
        busy = false
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().then(if (path == null || (!busy && bitmap == null)) Modifier.height(64.dp) else Modifier.aspectRatio(4f / 3f)), contentAlignment = Alignment.Center) {
            val image = bitmap
            if (image != null) Image(painter = remember(image) { BitmapPainter(image.asImageBitmap(), filterQuality = FilterQuality.None) }, contentDescription = label, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else if (busy) CircularProgressIndicator(Modifier.size(24.dp))
            else Text(if (path == null) "Not available" else "Image unavailable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ZxGameDetail(game: ZxGame, favorite: Boolean, onFavorite: () -> Unit, canCancel: Boolean, onCancel: () -> Unit, onBack: () -> Unit, downloading: Boolean, error: String?, onLoad: (ZxTape) -> Unit, onCredit: (String, Boolean) -> Unit) {
    var tape by remember(game.id) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !downloading) { Text("‹ Back") }
            Text("ZX LIBRARY", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Text("ZXInfo", style = MaterialTheme.typography.labelSmall)
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(game.title, style = MaterialTheme.typography.titleLarge)
            Text("${game.year ?: "Unknown year"} · ${game.publisher ?: "Unknown publisher"}", style = MaterialTheme.typography.bodySmall)
            ZxPicture(game.runningScreen, "Running screen", Modifier.fillMaxWidth())
            HorizontalDivider()
            listOf("Title" to game.title, "Year" to game.year?.toString(), "Publisher" to game.publisher, "Authors" to game.authors, "Genre" to game.genre, "Machine" to game.machine).forEach { (label, value) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.weight(0.35f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (value != null && (label == "Publisher" || label == "Authors")) {
                        Column(Modifier.weight(0.65f), horizontalAlignment = Alignment.End) {
                            value.split(" / ").filter { it.isNotBlank() }.forEach { name ->
                                Text(name, Modifier.clickable(enabled = !downloading) { onCredit(name, label == "Authors") }.padding(vertical = 5.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline, textAlign = TextAlign.End)
                            }
                        }
                    } else Text(value ?: "Unknown", Modifier.weight(0.65f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End)
                }
            }
            HorizontalDivider()
            if (game.canLoad) Text("Available tapes", style = MaterialTheme.typography.titleMedium)
            game.tapes.forEachIndexed { index, item ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = tape == index, onClick = { tape = index }, enabled = !downloading)
                    Column(Modifier.weight(1f)) {
                        Text(if (item.release == 0) "Original release" else "Release ${item.release}")
                        Text(item.path.substringAfterLast('/'), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                if (downloading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Button(shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB52B32), contentColor = Color.White), onClick = { game.tapes.getOrNull(tape)?.let(onLoad) }, enabled = !downloading && game.canLoad, modifier = Modifier.fillMaxWidth()) { if (!downloading) {
                    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
                        val w = size.width; val h = size.height
                        drawRoundRect(Color.White, topLeft = androidx.compose.ui.geometry.Offset(1f, h * .18f), size = androidx.compose.ui.geometry.Size(w - 2f, h * .64f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                        drawCircle(Color.White, w * .10f, androidx.compose.ui.geometry.Offset(w * .30f, h * .46f))
                        drawCircle(Color.White, w * .10f, androidx.compose.ui.geometry.Offset(w * .70f, h * .46f))
                        drawLine(Color.White, androidx.compose.ui.geometry.Offset(w * .30f, h * .68f), androidx.compose.ui.geometry.Offset(w * .70f, h * .68f), 1.dp.toPx())
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (downloading) "Loading tape…" else "LOAD TAPE") }
                if (!game.canLoad) Text(if (game.distributionDenied) "Distribution denied" else "No TAP or TZX available", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                if (canCancel) TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("CANCEL") }
                Button(onClick = onFavorite, enabled = !downloading, shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF69B4), contentColor = Color(0xFF351027)), modifier = Modifier.fillMaxWidth()) { Text(if (favorite) "♥  REMOVE FAVORITE" else "♡  FAVORITE") }
            }
        }
    }
}
