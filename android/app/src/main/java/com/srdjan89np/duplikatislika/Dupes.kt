package com.srdjan89np.duplikatislika

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.roundToInt

data class Photo(
    val id: Long,
    val uri: Uri,
    val name: String,
    val album: String,
    val size: Long,
    val w: Int,
    val h: Int,
    val mime: String,
)

class Item(
    val p: Photo,
    val sha: String?,
    /** siva slika 32x32 (usrednjena iz 128x128) */
    val g: ByteArray?,
    /** gruba siva slika 8x8 za brzo odbacivanje */
    val c: ByteArray?,
    /** odnos sirine i visine onako kako se slika prikazuje */
    val ar: Float,
) {
    var keep by mutableStateOf(true)
}

data class Album(val id: Long, val name: String, val count: Int)

object Dupes {

    /** Isti otisak kao na web stranici: slika razvucena na 128x128, siva, usrednjena u 32x32 i 8x8. */
    fun signature(src: Bitmap): Pair<ByteArray, ByteArray> {
        val soft = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val s = Bitmap.createScaledBitmap(soft, 128, 128, true)
        val px = IntArray(128 * 128)
        s.getPixels(px, 0, 128, 0, 0, 128, 128)
        val acc = FloatArray(1024)
        for (y in 0 until 128) for (x in 0 until 128) {
            val c = px[y * 128 + x]
            val a = (c ushr 24) and 255
            val r = (c shr 16) and 255
            val gg = (c shr 8) and 255
            val b = c and 255
            var gray = r * .299f + gg * .587f + b * .114f
            if (a < 255) gray = gray * a / 255f + 255f * (1f - a / 255f) // providne slike na belu pozadinu
            acc[(y shr 2) * 32 + (x shr 2)] += gray / 16f
        }
        val coarse = FloatArray(64)
        for (y in 0 until 32) for (x in 0 until 32) coarse[(y shr 2) * 8 + (x shr 2)] += acc[y * 32 + x] / 16f
        val g = ByteArray(1024) { acc[it].roundToInt().coerceIn(0, 255).toByte() }
        val c = ByteArray(64) { coarse[it].roundToInt().coerceIn(0, 255).toByte() }
        return g to c
    }

    private fun mad(a: ByteArray, b: ByteArray, lim: Float): Float {
        val max = lim * a.size
        var s = 0f
        for (i in a.indices) {
            s += abs((a[i].toInt() and 255) - (b[i].toInt() and 255))
            if (s > max) return Float.MAX_VALUE
        }
        return s / a.size
    }

    private val lossless = setOf("image/png", "image/bmp", "image/x-ms-bmp", "image/tiff")

    /** bolji kvalitet prvo: rezolucija, format bez gubitaka, veci fajl, krace ime */
    val quality: Comparator<Item> = compareByDescending<Item> { it.p.w.toLong() * it.p.h }
        .thenByDescending { if (it.p.mime.lowercase() in lossless) 1 else 0 }
        .thenByDescending { it.p.size }
        .thenBy { it.p.name.length }

    fun sameQuality(a: Item, b: Item) = quality.compare(a, b) == 0 || (a.sha != null && a.sha == b.sha)

    fun group(items: List<Item>, prag: Int): List<List<Item>> {
        val n = items.size
        val p = IntArray(n) { it }
        fun f(i0: Int): Int {
            var i = i0
            while (p[i] != i) { p[i] = p[p[i]]; i = p[i] }
            return i
        }
        fun u(i: Int, j: Int) {
            val a = f(i); val b = f(j)
            if (a != b) p[b] = a
        }
        // 1) potpuno isti fajlovi
        val bySha = HashMap<String, Int>()
        items.forEachIndexed { i, it ->
            val s = it.sha ?: return@forEachIndexed
            val prev = bySha[s]
            if (prev != null) u(prev, i) else bySha[s] = i
        }
        // 2) vizuelno iste slike
        val t = 1.5f + prag * .7f
        for (i in 0 until n) {
            val a = items[i]
            val ag = a.g ?: continue
            val ac = a.c ?: continue
            for (j in i + 1 until n) {
                val b = items[j]
                val bg = b.g ?: continue
                val bc = b.c ?: continue
                if (abs(a.ar - b.ar) > .03f * maxOf(a.ar, b.ar)) continue
                if (f(i) == f(j)) continue
                if (mad(ac, bc, t * 1.5f) > t * 1.5f) continue
                if (mad(ag, bg, t) <= t) u(i, j)
            }
        }
        val m = LinkedHashMap<Int, MutableList<Item>>()
        for (i in 0 until n) m.getOrPut(f(i)) { mutableListOf() }.add(items[i])
        return m.values.filter { it.size > 1 }.map { g ->
            val sorted = g.sortedWith(quality)
            sorted.forEachIndexed { i, it -> it.keep = i == 0 }
            sorted
        }
    }

    fun loadThumb(ctx: Context, uri: Uri, size: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            ctx.contentResolver.loadThumbnail(uri, Size(size, size), null)
        } else {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (o.outWidth / (sample * 2) >= size && o.outHeight / (sample * 2) >= size) sample *= 2
            val o2 = BitmapFactory.Options().apply { inSampleSize = sample }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
        }
    } catch (e: Exception) {
        null
    }

    fun bounds(ctx: Context, uri: Uri): Pair<Int, Int> = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        o.outWidth.coerceAtLeast(0) to o.outHeight.coerceAtLeast(0)
    } catch (e: Exception) {
        0 to 0
    }

    fun sha256(ctx: Context, uri: Uri): String? {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            val input = ctx.contentResolver.openInputStream(uri) ?: return null
            input.use {
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val r = it.read(buf)
                    if (r < 0) break
                    md.update(buf, 0, r)
                }
            }
            md.digest().joinToString("") { b -> "%02x".format(b) }
        } catch (e: Exception) {
            null
        }
    }

    fun fmt(b: Long): String {
        var v = b.toDouble()
        val u = listOf("B", "KB", "MB", "GB")
        var i = 0
        while (v >= 1024 && i < 3) { v /= 1024; i++ }
        return if (i == 0) "${b} B" else String.format(java.util.Locale.US, "%.1f %s", v, u[i])
    }
}
