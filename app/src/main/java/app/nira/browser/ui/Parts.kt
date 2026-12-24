package app.nira.browser.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.Formatter
import android.util.LruCache
import android.util.Size
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nira.browser.R
import app.nira.browser.download.Trouble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

@Composable
fun Bar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconAct(Icons.AutoMirrored.Rounded.ArrowBack, R.string.back, onClick = onBack)
        Text(title, Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** A full screen above the page. */
@Composable
fun Screen(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clickable(enabled = false) {}.windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column { content() }
    }
}

@Composable
fun IconAct(icon: ImageVector, @StringRes label: Int, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    IconButton(onClick, modifier.size(48.dp), enabled) {
        val color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tint
        Icon(icon, stringResource(label), tint = if (enabled) color else color.copy(alpha = 0.35f))
    }
}

@Composable
fun Row1(icon: ImageVector, title: String, modifier: Modifier = Modifier, note: String? = null, enabled: Boolean = true, onClick: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        end()
    }
}

@Composable
fun Empty(icon: ImageVector, title: String, note: String? = null, action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(40.dp), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(44.dp), MaterialTheme.colorScheme.outline)
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

@Composable
fun Ask(title: String, body: String, yes: String, no: String, onYes: () -> Unit, onNo: () -> Unit, danger: Boolean = false) = AlertDialog(
    onDismissRequest = onNo,
    title = { Text(title, style = MaterialTheme.typography.titleLarge) },
    text = { Text(body, style = MaterialTheme.typography.bodyLarge) },
    confirmButton = { TextButton(onYes) { Text(yes, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) } },
    dismissButton = { TextButton(onNo) { Text(no) } },
)

fun Context.size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

fun clock(seconds: Int): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)

@StringRes
fun Trouble.text() = when (this) {
    Trouble.OFFLINE -> R.string.e_offline; Trouble.CHECK -> R.string.e_check; Trouble.LOGIN -> R.string.e_login; Trouble.PROTECTED -> R.string.e_protected
    Trouble.UNSUPPORTED -> R.string.e_unsupported; Trouble.GONE -> R.string.e_gone; Trouble.REGION -> R.string.e_region
    Trouble.REFUSED -> R.string.e_refused; Trouble.LIVE -> R.string.live_now; Trouble.APP_FILE -> R.string.e_app
    Trouble.SPACE -> R.string.e_space; Trouble.OTHER -> R.string.e_other
}

private val pictures = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** They come back from disk or the web when looked at again. */
fun dropPictures() = pictures.evictAll()

/** A thumbnail from a saved file or from the web; [fallback] shows until (or unless) it arrives. */
@Composable
fun Picture(source: String?, modifier: Modifier, fallback: ImageVector) {
    val context = LocalContext.current
    val image by produceState(source?.let { pictures.get(it) }, source) {
        if (value == null && source != null) value = withContext(Dispatchers.IO) { runCatching { load(context, source) }.getOrNull() }?.also { pictures.put(source, it) }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), Alignment.Center) {
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(fallback, null, Modifier.size(24.dp), MaterialTheme.colorScheme.outline)
    }
}

private fun load(context: Context, source: String): Bitmap? {
    if (source.startsWith("content://")) return context.contentResolver.loadThumbnail(Uri.parse(source), Size(480, 480), null)
    val bytes = URL(source).openConnection().apply { connectTimeout = 15_000; readTimeout = 15_000 }.getInputStream().use { input ->
        // Thumbnails are small; refuse anything that isn't.
        input.readNBytesCompat(6 * 1024 * 1024)
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > 900) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < max) { val n = read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
    return out.toByteArray()
}
