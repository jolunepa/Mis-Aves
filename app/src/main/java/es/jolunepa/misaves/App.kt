package es.jolunepa.misaves

import android.app.Application
import android.content.Context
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

/** Miniatura rápida: usa la caché de miniaturas del propio Android. */
data class Thumb(val uri: Uri, val px: Int)

class ThumbFetcher(private val data: Thumb, private val ctx: Context) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val bmp = ctx.contentResolver.loadThumbnail(data.uri, Size(data.px, data.px), null)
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
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ThumbKeyer())
            add(ThumbFetcher.Factory(this@App))
        }
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.30).build() }
        .crossfade(false)
        .build()
}
