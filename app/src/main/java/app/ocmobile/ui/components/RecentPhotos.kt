package app.ocmobile.ui.components

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import app.ocmobile.ui.theme.Ic
import app.ocmobile.ui.theme.Oc
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The newest photos on the phone, in a row at the top of the "+" sheet. The system picker keeps its own
 * index and shows a fresh or just-edited photo late; this row asks the phone's media store every time it
 * opens and again whenever a photo is added or changed, so the photo you just took is already first.
 * A tap attaches the photo, another tap takes it off.
 */
@Composable
fun RecentPhotos(attached: Set<Uri>, onToggle: (Uri) -> Unit) {
    val ctx = LocalContext.current
    val c = Oc.c
    var granted by remember { mutableStateOf(canRead(ctx)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = canRead(ctx) }
    if (!granted) {
        Row(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(Oc.round(16.dp)).background(c.surface)
                .tap(scale = 1f) { ask.launch(wanted()) }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(Ic.Image, tint = c.textDim, size = 22.dp); Spacer(Modifier.width(12.dp))
            Txt("Show your latest photos here", Modifier.weight(1f), size = 16.sp, maxLines = 2)
            Txt("Allow", size = 16.sp, color = c.link)
        }
        return
    }
    // bumped by the observer: any photo added, changed or removed reloads the row
    var gen by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { gen++ }
        }
        ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs)
        onDispose { ctx.contentResolver.unregisterContentObserver(obs) }
    }
    val photos by produceState(emptyList<Uri>(), gen) { value = withContext(Dispatchers.IO) { runCatching { latest(ctx) }.getOrDefault(emptyList()) } }
    if (photos.isEmpty()) return
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(photos, key = { it.toString() }) { u ->
            val on = u in attached
            Box(Modifier.size(88.dp).clip(Oc.round(14.dp)).tap(scale = 0.94f) { onToggle(u) }) {
                AsyncImage(u, null, contentScale = ContentScale.Crop, modifier = Modifier.size(88.dp).background(c.surfaceHigh))
                if (on) Box(Modifier.size(88.dp).border(3.dp, c.link, Oc.round(14.dp)))
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape)
                        .background(if (on) c.link else androidx.compose.ui.graphics.Color.Black.copy(alpha = .25f))
                        .border(1.5.dp, androidx.compose.ui.graphics.Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (on) Ico(Ic.Check, tint = androidx.compose.ui.graphics.Color.White, size = 14.dp) }
            }
        }
    }
}

private fun wanted(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

// on Android 14 "selected photos only" counts too: the row then shows just those
private fun canRead(ctx: Context) = wanted().any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

private fun latest(ctx: Context, n: Int = 40): List<Uri> {
    val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val out = ArrayList<Uri>()
    ctx.contentResolver.query(base, arrayOf(MediaStore.Images.Media._ID), null, null,
        "${MediaStore.Images.Media.DATE_MODIFIED} DESC, ${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { cur ->
        while (cur.moveToNext() && out.size < n) out.add(ContentUris.withAppendedId(base, cur.getLong(0)))
    }
    return out
}
