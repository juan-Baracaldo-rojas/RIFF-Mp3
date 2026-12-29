package com.riff.app

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val Negro = Color(0xFF0D0D0D)
val Rojo = Color(0xFFE10600)
val Amarillo = Color(0xFFF5E000)
val Hueso = Color(0xFFF2EDE4)

data class Song(val id: Long, val title: String, val artist: String)

fun loadSongs(context: Context): List<Song> {
    val out = mutableListOf<Song>()
    val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    context.contentResolver.query(
        m, arrayOf("_id", "title", "artist"), "is_music != 0", null, "title COLLATE NOCASE"
    )?.use { while (it.moveToNext()) out += Song(it.getLong(0), it.getString(1) ?: "Sin título", it.getString(2) ?: "Desconocido") }
    return out
}

fun Song.toItem(): MediaItem {
    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    return MediaItem.Builder().setMediaId(id.toString())
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build())
        .build()
}

class MainActivity : ComponentActivity() {
    private var future: ListenableFuture<MediaController>? = null
    private var player by mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Rojo, secondary = Amarillo, background = Negro, onBackground = Hueso)) {
                App(player)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val f = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlayerService::class.java))).buildAsync()
        future = f
        f.addListener({ if (!f.isCancelled) player = f.get() }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        future?.let { MediaController.releaseFuture(it) }
        player = null
        super.onStop()
    }
}

@Composable
fun App(player: MediaController?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    var granted by remember { mutableStateOf(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    var search by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(granted) { if (granted) songs = withContext(Dispatchers.IO) { loadSongs(context) } }
    LaunchedEffect(player) { while (true) { tick++; delay(500) } }

    Column(Modifier.fillMaxSize().background(Negro).safeDrawingPadding().padding(12.dp)) {
        Text("RIFF ⚡", color = Rojo, fontSize = 48.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
        if (!granted) {
            Text("RIFF necesita acceso a tu audio para encontrar tus canciones. Nada sale de tu celular.", color = Hueso)
            Button(onClick = { ask.launch(permission) }) { Text("DAR PERMISO") }
            return@Column
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), label = { Text("Buscar") }, singleLine = true)
        val shown = songs.filter { it.title.contains(search, true) || it.artist.contains(search, true) }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(shown) { i, s ->
                Column(Modifier.fillMaxWidth().clickable {
                    player?.run { setMediaItems(shown.map { it.toItem() }, i, 0L); prepare(); play() }
                }.padding(vertical = 10.dp)) {
                    Text(s.title, color = Hueso, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.artist, color = Amarillo, fontSize = 12.sp)
                }
            }
        }
        val p = player
        if (p != null && tick >= 0 && p.currentMediaItem != null) NowPlaying(p, tick)
    }
}

@Composable
fun NowPlaying(p: Player, tick: Int) {
    // tick obliga a releer el estado del reproductor cada medio segundo
    key(tick) {
        Text(p.mediaMetadata.title?.toString() ?: "", color = Amarillo, maxLines = 1, fontWeight = FontWeight.Bold)
    }
    val duration = p.duration.coerceAtLeast(1)
    Slider(value = (p.currentPosition.toFloat() / duration).coerceIn(0f, 1f), onValueChange = { p.seekTo((it * duration).toLong()) })
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
        TextButton({ p.shuffleModeEnabled = !p.shuffleModeEnabled }) { Text("🔀", color = Hueso, fontSize = if (p.shuffleModeEnabled) 28.sp else 18.sp) }
        TextButton({ p.seekToPrevious() }) { Text("⏮", fontSize = 28.sp) }
        Button({ if (p.isPlaying) p.pause() else p.play() }) { Text(if (p.isPlaying) "❚❚" else "▶", fontSize = 28.sp) }
        TextButton({ p.seekToNext() }) { Text("⏭", fontSize = 28.sp) }
        TextButton({ p.repeatMode = (p.repeatMode + 1) % 3 }) { Text(listOf("➡", "🔂", "🔁")[p.repeatMode], fontSize = 22.sp) }
    }
}
