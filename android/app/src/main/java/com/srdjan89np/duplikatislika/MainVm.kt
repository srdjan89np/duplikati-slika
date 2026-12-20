package com.srdjan89np.duplikatislika

import android.app.Application
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

enum class Screen { Start, Results }

class MainVm(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    var screen by mutableStateOf(Screen.Start)
    var albums by mutableStateOf<List<Album>>(emptyList())
    val selected = mutableStateListOf<Long>() // prazno = sve slike
    var prag by mutableIntStateOf(5)
    var scanning by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var status by mutableStateOf("")
    var groups by mutableStateOf<List<List<Item>>>(emptyList())
    var total by mutableIntStateOf(0)
    private var items: List<Item> = emptyList()

    private val collection: Uri =
        if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    fun loadAlbums() {
        viewModelScope.launch {
            albums = withContext(Dispatchers.IO) {
                val m = LinkedHashMap<Long, Pair<String, Int>>()
                val cols = arrayOf(MediaStore.Images.Media.BUCKET_ID, MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                try {
                    ctx.contentResolver.query(collection, cols, null, null, MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { c ->
                        val iId = c.getColumnIndexOrThrow(cols[0])
                        val iName = c.getColumnIndexOrThrow(cols[1])
                        while (c.moveToNext()) {
                            val id = c.getLong(iId)
                            val name = c.getString(iName) ?: "Bez imena"
                            val old = m[id]
                            m[id] = name to ((old?.second ?: 0) + 1)
                        }
                    }
                } catch (e: Exception) { }
                m.map { (id, v) -> Album(id, v.first, v.second) }
            }
            selected.retainAll(albums.map { it.id }.toSet())
        }
    }

    private fun queryPhotos(): List<Photo> {
        val cols = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.MIME_TYPE,
        )
        val sel = if (selected.isEmpty()) null
        else MediaStore.Images.Media.BUCKET_ID + " IN (" + selected.joinToString(",") + ")"
        val out = ArrayList<Photo>()
        ctx.contentResolver.query(collection, cols, sel, null, MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { c ->
            val i = cols.map { c.getColumnIndexOrThrow(it) }
            while (c.moveToNext()) {
                val id = c.getLong(i[0])
                out += Photo(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    name = c.getString(i[1]) ?: "slika_$id",
                    album = c.getString(i[2]) ?: "",
                    size = c.getLong(i[3]),
                    w = c.getInt(i[4]),
                    h = c.getInt(i[5]),
                    mime = c.getString(i[6]) ?: "",
                )
            }
        }
        return out
    }

    fun scan() {
        if (scanning) return
        scanning = true
        progress = 0f
        status = "Tražim slike…"
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { queryPhotos() }
                total = list.size
                if (list.isEmpty()) {
                    status = "Nema slika za proveru."
                    return@launch
                }
                // SHA-256 samo za fajlove iste velicine (jedino oni mogu biti identicni)
                val sizeCount = list.groupingBy { it.size }.eachCount()
                val done = AtomicInteger(0)
                val sem = Semaphore(4)
                val res = coroutineScope {
                    list.map { p0 ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                var p = p0
                                if (p.w <= 0 || p.h <= 0) {
                                    val (w, h) = Dupes.bounds(ctx, p.uri)
                                    p = p.copy(w = w, h = h)
                                }
                                val sha = if ((sizeCount[p.size] ?: 0) > 1) Dupes.sha256(ctx, p.uri) else null
                                val bmp = Dupes.loadThumb(ctx, p.uri, 256)
                                val item = if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                                    val (g, c) = Dupes.signature(bmp)
                                    Item(p, sha, g, c, bmp.width.toFloat() / bmp.height)
                                } else if (sha != null) Item(p, sha, null, null, 0f) else null
                                val d = done.incrementAndGet()
                                if (d % 10 == 0 || d == list.size) {
                                    withContext(Dispatchers.Main) {
                                        progress = d.toFloat() / list.size
                                        status = "Analiziram $d od ${list.size}"
                                    }
                                }
                                item
                            }
                        }
                    }.awaitAll()
                }.filterNotNull()
                status = "Upoređujem…"
                val gr = withContext(Dispatchers.Default) { Dupes.group(res, prag) }
                items = res
                groups = gr
                status = ""
                screen = Screen.Results
            } catch (e: Exception) {
                status = "Greška: ${e.message}"
            } finally {
                scanning = false
            }
        }
    }

    fun regroup() {
        viewModelScope.launch {
            groups = withContext(Dispatchers.Default) { Dupes.group(items, prag) }
        }
    }

    fun removeDeleted(ids: Set<Long>) {
        items = items.filter { it.p.id !in ids }
        total -= ids.size
        regroup()
    }

    /** Android 10 i stariji: brisanje direktno (dozvola WRITE_EXTERNAL_STORAGE). */
    fun deleteLegacy(del: List<Item>, done: (Int) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                del.filter {
                    try { ctx.contentResolver.delete(it.p.uri, null, null) > 0 } catch (e: Exception) { false }
                }.map { it.p.id }.toSet()
            }
            removeDeleted(ok)
            done(ok.size)
        }
    }
}
