package app.gymlog.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Exercise pictures. Downloaded once from free-exercise-db and cached on the device,
 * so they keep working in a gym basement with no signal.
 */
class ImageStore(context: Context, private val onLoaded: () -> Unit) {
    private val dir = File(context.filesDir, "img").apply { mkdirs() }
    private val cache = LruCache<String, Bitmap>(40)
    private val inFlight = Collections.synchronizedSet(HashSet<String>())
    private val failed = Collections.synchronizedSet(HashSet<String>())
    private val executor = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun file(ex: Exercise): File = File(dir, "${ex.id}.jpg")

    fun hasFile(ex: Exercise): Boolean = file(ex).length() > 0

    /** Returns the cached bitmap, or null and starts a background download. */
    fun bitmap(ex: Exercise): Bitmap? {
        cache.get(ex.id)?.let { return it }
        val f = file(ex)
        if (f.length() > 0) {
            val bmp = decodeSampled(f, 256) ?: return null
            cache.put(ex.id, bmp)
            return bmp
        }
        fetch(ex)
        return null
    }

    fun prefetch(list: List<Exercise>) = list.forEach { if (!hasFile(it)) fetch(it) }

    private fun fetch(ex: Exercise) {
        val path = ex.image ?: return
        if (ex.id in failed || !inFlight.add(ex.id)) return
        executor.execute {
            try {
                val conn = URL(BASE + path).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                if (conn.responseCode == 200) {
                    val tmp = File(dir, "${ex.id}.tmp")
                    conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    tmp.renameTo(file(ex))
                    main.post(onLoaded)
                } else {
                    failed += ex.id
                }
                conn.disconnect()
            } catch (_: Exception) {
                // offline: try again next time it is requested
            } finally {
                inFlight -= ex.id
            }
        }
    }

    private fun decodeSampled(f: File, maxPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private const val BASE = "https://raw.githubusercontent.com/yuhonas/free-exercise-db/main/exercises/"
    }
}
