package es.jolunepa.misaves

import android.app.Application
import android.content.Context
import android.graphics.ImageDecoder
import kotlin.math.roundToInt
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.util.Size
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.memory.MemoryCache
import coil.request.Options

/** Miniatura nítida de una foto, al tamaño en píxeles de su casilla. */
data class Thumb(val uri: Uri, val px: Int)

class ThumbFetcher(private val data: Thumb, private val ctx: Context) : Fetcher {
    override suspend fun fetch(): FetchResult {
        // Se decodifica la foto original al tamaño exacto de la casilla (nítida),
        // en vez de usar la miniatura comprimida que guarda Android.
        val bmp = if (data.uri.toString().contains("/file/")) pdfPage(ctx, data.uri, 0, data.px)
        else if (data.uri.toString().contains("/video/")) ctx.contentResolver.loadThumbnail(data.uri, Size(data.px, data.px), null)
        else try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, data.uri)) { dec, info, _ ->
                val w = info.size.width; val h = info.size.height
                val s = data.px.toFloat() / minOf(w, h)
                if (s < 1f) dec.setTargetSize(maxOf(1, (w * s).roundToInt()), maxOf(1, (h * s).roundToInt()))
            }
        } catch (e: Exception) {
            ctx.contentResolver.loadThumbnail(data.uri, Size(data.px, data.px), null)
        }
        return DrawableResult(BitmapDrawable(ctx.resources, bmp), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory(private val ctx: Context) : Fetcher.Factory<Thumb> {
        override fun create(data: Thumb, options: Options, imageLoader: ImageLoader): Fetcher = ThumbFetcher(data, ctx)
    }
}

class ThumbKeyer : Keyer<Thumb> {
    override fun key(data: Thumb, options: Options): String = "thumb:${data.uri}:${data.px}"
}

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        // Si la app se cierra por un error, se guarda para enseñarlo la próxima vez
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                java.io.File(filesDir, "ultimo_error.txt").writeText(
                    "Mi Galería ${BuildConfig.VERSION_NAME} · " + java.util.Date() + "\n" + android.util.Log.getStackTraceString(e).take(6000)
                )
            }
            prev?.uncaughtException(t, e)
        }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ThumbKeyer())
            add(ThumbFetcher.Factory(this@App))
        }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.30).build() }
        .crossfade(false)
        .build()
}


/** Dibuja una página de un PDF a un ancho dado (fondo blanco). */
fun pdfPage(ctx: Context, uri: android.net.Uri, page: Int, width: Int): android.graphics.Bitmap {
    ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
        android.graphics.pdf.PdfRenderer(fd).use { r ->
            r.openPage(page.coerceIn(0, r.pageCount - 1)).use { pg ->
                val w = width.coerceAtLeast(64); val h = (w.toFloat() * pg.height / pg.width).toInt().coerceAtLeast(1)
                val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE)
                pg.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return b
            }
        }
    }
}
