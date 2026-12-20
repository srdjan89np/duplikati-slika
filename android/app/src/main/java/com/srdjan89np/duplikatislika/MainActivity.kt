package com.srdjan89np.duplikatislika

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

val Dark = Color(0xFF16181B)
val Paper = Color(0xFFF4F1EA)
val Accent = Color(0xFFE8401C)
val Keep = Color(0xFF17794A)
val Line = Color(0xFFDCD7CC)
val Muted = Color(0xFF5D6168)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Accent, secondary = Keep, background = Paper, surface = Paper)) {
                App()
            }
        }
    }
}

// ---------- dozvole ----------

private fun permsToAsk(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
    Build.VERSION.SDK_INT >= 30 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
}

private fun granted(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

/** 0 = nema pristupa, 1 = samo izabrane slike (Android 14+), 2 = sve slike */
private fun access(ctx: Context): Int = when {
    Build.VERSION.SDK_INT >= 33 && granted(ctx, Manifest.permission.READ_MEDIA_IMAGES) -> 2
    Build.VERSION.SDK_INT >= 34 && granted(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> 1
    Build.VERSION.SDK_INT < 33 && granted(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) -> 2
    else -> 0
}

// ---------- sličice ----------

object ThumbCache {
    private val cache = object : LruCache<Uri, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: Uri, value: Bitmap) = value.allocationByteCount
    }
    fun get(u: Uri): Bitmap? = cache.get(u)
    fun put(u: Uri, b: Bitmap) { cache.put(u, b) }
}

@Composable
fun Thumb(uri: Uri, modifier: Modifier, alpha: Float) {
    val ctx = LocalContext.current
    val bmp by produceState(ThumbCache.get(uri), uri) {
        if (value == null) value = withContext(Dispatchers.IO) { Dupes.loadThumb(ctx, uri, 320)?.also { ThumbCache.put(uri, it) } }
    }
    val b = bmp
    if (b != null) Image(b.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop, alpha = alpha)
    else Box(modifier.background(Color(0xFF2A2D31)))
}

// ---------- ekrani ----------

@Composable
fun App(vm: MainVm = viewModel()) {
    BackHandler(vm.screen == Screen.Results) { vm.screen = Screen.Start }
    when (vm.screen) {
        Screen.Start -> StartScreen(vm)
        Screen.Results -> ResultsScreen(vm)
    }
}

@Composable
fun StartScreen(vm: MainVm) {
    val ctx = LocalContext.current
    var acc by remember { mutableStateOf(access(ctx)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        acc = access(ctx)
        if (acc > 0) vm.loadAlbums()
    }
    LaunchedEffect(Unit) { if (acc > 0) vm.loadAlbums() }

    Surface(color = Dark, modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column {
                    Text("Duplikati", color = Paper, fontSize = 42.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 44.sp)
                    Text("slika", color = Accent, fontSize = 42.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 44.sp)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Pronalazi iste slike u galeriji, i kad su smanjene, kompresovane ili u drugom formatu. " +
                            "Zadržava onu najboljeg kvaliteta, a ostale premešta u otpad.",
                        color = Color(0xFFC9C6BF), fontSize = 16.sp, lineHeight = 23.sp,
                    )
                }
            }
            if (acc == 0) {
                item {
                    Button(
                        onClick = { launcher.launch(permsToAsk()) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    ) { Text("Dozvoli pristup slikama", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                }
                item { Note("Aplikacija čita slike samo na telefonu. Ništa se ne šalje na internet.") }
            } else {
                if (acc == 1) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Note("Dozvolili ste pristup samo nekim slikama, pa će se proveriti samo one.")
                        OutlinedButton(onClick = { launcher.launch(permsToAsk()) }) { Text("Promeni izbor slika", color = Paper) }
                    }
                }
                item {
                    Column {
                        Text("Strogost poređenja: ${vm.prag}", color = Paper, fontSize = 15.sp)
                        Slider(
                            value = vm.prag.toFloat(), onValueChange = { vm.prag = it.roundToInt() },
                            valueRange = 0f..12f, steps = 11,
                            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                        )
                        Text("Pomerite udesno ako propušta duplikate, ulevo ako spaja slike koje samo liče.", color = Color(0xFF9AA0A8), fontSize = 13.sp)
                    }
                }
                item {
                    Button(
                        onClick = { vm.scan() }, enabled = !vm.scanning,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    ) {
                        val n = if (vm.selected.isEmpty()) vm.albums.sumOf { it.count } else vm.albums.filter { it.id in vm.selected }.sumOf { it.count }
                        Text(if (vm.scanning) "Proveravam…" else "Pronađi duplikate ($n slika)", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (vm.scanning || vm.status.isNotEmpty()) item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (vm.scanning) LinearProgressIndicator(progress = { vm.progress }, modifier = Modifier.fillMaxWidth(), color = Accent)
                        Text(vm.status, color = Paper, fontSize = 14.sp)
                    }
                }
                item { Text("Albumi", color = Paper, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
                item {
                    AlbumRow("Sve slike", vm.albums.sumOf { it.count }, vm.selected.isEmpty()) { vm.selected.clear() }
                }
                items(vm.albums, key = { it.id }) { a ->
                    AlbumRow(a.name, a.count, a.id in vm.selected) {
                        if (a.id in vm.selected) vm.selected.remove(a.id) else vm.selected.add(a.id)
                    }
                }
            }
        }
    }
}

@Composable
fun Note(t: String) {
    Text(t, color = Color(0xFFE9E5DD), fontSize = 14.sp, lineHeight = 20.sp,
        modifier = Modifier.fillMaxWidth().background(Color(0xFF26292D), RoundedCornerShape(10.dp)).padding(12.dp))
}

@Composable
fun AlbumRow(name: String, count: Int, checked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, { onClick() }, colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = Color(0xFF8D9299)))
        Text(name, color = Paper, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count", color = Color(0xFF9AA0A8), fontSize = 14.sp, modifier = Modifier.padding(end = 8.dp))
    }
}

@Composable
fun ResultsScreen(vm: MainVm) {
    val ctx = LocalContext.current
    val del = vm.groups.flatten().filter { !it.keep }
    var pending by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var confirmLegacy by remember { mutableStateOf(false) }

    val trash = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val n = pending.size
            vm.removeDeleted(pending)
            Toast.makeText(ctx, "Premešteno u otpad: $n slika. Mogu da se vrate još 30 dana.", Toast.LENGTH_LONG).show()
        }
        pending = emptySet()
    }

    fun onDelete() {
        if (del.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                pending = del.map { it.p.id }.toSet()
                val pi = MediaStore.createTrashRequest(ctx.contentResolver, del.map { it.p.uri }, true)
                trash.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (e: Exception) {
                Toast.makeText(ctx, "Brisanje nije uspelo: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } else confirmLegacy = true
    }

    if (confirmLegacy) AlertDialog(
        onDismissRequest = { confirmLegacy = false },
        title = { Text("Obrisati ${del.size} slika?") },
        text = { Text("Na ovoj verziji Androida slike se brišu trajno, ne idu u otpad.") },
        confirmButton = {
            TextButton(onClick = {
                confirmLegacy = false
                vm.deleteLegacy(del) { n -> Toast.makeText(ctx, "Obrisano: $n slika", Toast.LENGTH_LONG).show() }
            }) { Text("Obriši", color = Accent) }
        },
        dismissButton = { TextButton(onClick = { confirmLegacy = false }) { Text("Otkaži") } },
    )

    Column(Modifier.fillMaxSize().background(Paper)) {
        Row(
            Modifier.fillMaxWidth().background(Dark).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { vm.screen = Screen.Start }) { Text("‹ Nazad", color = Paper, fontSize = 16.sp) }
            Text("Duplikati", color = Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    Text("Provereno ${vm.total} slika · grupa duplikata: ${vm.groups.size}", fontSize = 15.sp, color = Muted)
                    Text("Strogost poređenja: ${vm.prag}", fontSize = 14.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                    Slider(
                        value = vm.prag.toFloat(), onValueChange = { vm.prag = it.roundToInt() },
                        onValueChangeFinished = { vm.regroup() }, valueRange = 0f..12f, steps = 11,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent),
                    )
                    Text("Dodirnite sliku da je zadržite ili obrišete. Možete zadržati i više slika iz grupe.", fontSize = 13.sp, color = Muted)
                }
            }
            if (vm.groups.isEmpty()) item {
                Text("Nema duplikata. Ako ih ipak ima, pomerite strogost udesno.", fontSize = 16.sp, modifier = Modifier.padding(vertical = 24.dp))
            }
            itemsIndexed(vm.groups, key = { _, g -> g.first().p.id }) { gi, g -> GroupCard(gi, g) }
        }
        Surface(color = Color.White, shadowElevation = 8.dp) {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${del.size} za brisanje", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("oslobađa ${Dupes.fmt(del.sumOf { it.p.size })}", fontSize = 13.sp, color = Muted)
                }
                Button(
                    onClick = { onDelete() }, enabled = del.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    modifier = Modifier.height(48.dp),
                ) { Text("Obriši (${del.size})", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
fun GroupCard(gi: Int, g: List<Item>) {
    var warn by remember(g) { mutableStateOf(false) }
    val kept = g.count { it.keep }
    Column(
        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(14.dp))
            .border(1.dp, Line, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Grupa ${gi + 1} · ${g.size} slike · zadržavam $kept", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Muted)
        if (warn) Text("Bar jedna slika mora da ostane.", fontSize = 13.sp, color = Accent, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { g.forEach { it.keep = true }; warn = false }, enabled = kept < g.size) { Text("Zadrži sve") }
            OutlinedButton(onClick = { g.forEachIndexed { i, it -> it.keep = i == 0 }; warn = false }, enabled = !(kept == 1 && g[0].keep)) { Text("Samo najbolja") }
        }
        BoxWithConstraints {
            val cols = maxOf(2, (maxWidth / 170.dp).toInt())
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                g.chunked(cols).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { it ->
                            Cell(it, best = it === g[0], same = g.any { o -> o !== it && o.sha != null && o.sha == it.sha }, modifier = Modifier.weight(1f)) {
                                if (!it.keep) { it.keep = true; warn = false }
                                else if (g.count { x -> x.keep } <= 1) warn = true
                                else it.keep = false
                            }
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
fun Cell(it: Item, best: Boolean, same: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.clip(shape).border(2.dp, if (it.keep) Keep else Line, shape).background(Paper).clickable(onClick = onClick),
    ) {
        Box {
            Thumb(it.p.uri, Modifier.fillMaxWidth().aspectRatio(4f / 3f), if (it.keep) 1f else .5f)
            Text(
                if (it.keep) "Zadržavam" else "Brišem",
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(6.dp).background(if (it.keep) Keep else Accent, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(it.p.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = buildString {
                if (best) append("★ najbolja · ")
                if (it.p.w > 0) append("${it.p.w}×${it.p.h} · ")
                append(Dupes.fmt(it.p.size))
                if (same) append(" · isti fajl")
                if (it.p.album.isNotEmpty()) append("\n").append(it.p.album)
            }
            Text(meta, fontSize = 11.sp, color = Muted, lineHeight = 14.sp)
        }
    }
}
