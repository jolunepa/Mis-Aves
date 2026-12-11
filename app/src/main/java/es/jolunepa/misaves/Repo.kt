package es.jolunepa.misaves

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

data class Photo(
    val id: Long,
    val uri: Uri,
    val name: String,
    val relPath: String,
    val volume: String,
    val taken: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val mime: String,
)

data class Species(val folder: String, val photos: List<Photo>) {
    val common: String get() = folder.substringBefore(" (").trim()
    val scientific: String get() = if (folder.contains(" (")) folder.substringAfter(" (").removeSuffix(")").trim() else ""
    val cover: Photo get() = photos.first()
}

fun normal(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)

object Prefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences("misaves", Context.MODE_PRIVATE)
    fun root(ctx: Context): String? = p(ctx).getString("root", null)
    fun setRoot(ctx: Context, v: String?) = p(ctx).edit().putString("root", v).apply()
    fun cols(ctx: Context): Int = p(ctx).getInt("cols", 3)
    fun setCols(ctx: Context, v: Int) = p(ctx).edit().putInt("cols", v).apply()
    fun favs(ctx: Context): Set<String> = p(ctx).getStringSet("favs", emptySet()) ?: emptySet()
    fun setFavs(ctx: Context, v: Set<String>) = p(ctx).edit().putStringSet("favs", v).apply()
}

object Repo {
    private val collection: Uri get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private fun query(ctx: Context, selection: String?, args: Array<String>?): List<Photo> {
        val proj = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.VOLUME_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_MODIFIED,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
            MediaStore.Images.Media.MIME_TYPE,
        )
        val out = ArrayList<Photo>()
        ctx.contentResolver.query(collection, proj, selection, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(proj[0]); val iName = c.getColumnIndexOrThrow(proj[1])
            val iRel = c.getColumnIndexOrThrow(proj[2]); val iVol = c.getColumnIndexOrThrow(proj[3])
            val iTak = c.getColumnIndexOrThrow(proj[4]); val iMod = c.getColumnIndexOrThrow(proj[5])
            val iSize = c.getColumnIndexOrThrow(proj[6]); val iW = c.getColumnIndexOrThrow(proj[7])
            val iH = c.getColumnIndexOrThrow(proj[8]); val iMime = c.getColumnIndexOrThrow(proj[9])
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val vol = c.getString(iVol) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
                val taken = if (!c.isNull(iTak) && c.getLong(iTak) > 0) c.getLong(iTak) else c.getLong(iMod) * 1000
                out += Photo(
                    id = id,
                    uri = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(vol), id),
                    name = c.getString(iName) ?: "",
                    relPath = (c.getString(iRel) ?: "").trimEnd('/'),
                    volume = vol,
                    taken = taken,
                    size = c.getLong(iSize),
                    width = c.getInt(iW),
                    height = c.getInt(iH),
                    mime = c.getString(iMime) ?: "image/jpeg",
                )
            }
        }
        return out
    }

    /** Carpetas del móvil que tienen al menos 3 subcarpetas con fotos (posibles carpetas "MIS AVES"). */
    fun candidates(ctx: Context): List<Pair<String, Int>> {
        val children = HashMap<String, HashSet<String>>()
        folders(ctx).forEach { rel ->
            val seg = rel.split('/').filter { it.isNotEmpty() }
            for (d in 1 until seg.size) {
                val prefix = seg.take(d).joinToString("/")
                children.getOrPut(prefix) { HashSet() }.add(seg[d])
            }
        }
        return children.filter { it.value.size >= 3 }.map { it.key to it.value.size }.sortedByDescending { it.second }
    }

    /** Busca automáticamente una carpeta llamada MIS AVES. */
    fun detectRoot(ctx: Context): String? =
        candidates(ctx).map { it.first }.firstOrNull { it.substringAfterLast('/').equals("MIS AVES", ignoreCase = true) }

    /** Todas las carpetas del móvil que contienen fotos. */
    fun folders(ctx: Context): List<String> {
        val set = HashSet<String>()
        ctx.contentResolver.query(collection, arrayOf(MediaStore.Images.Media.RELATIVE_PATH), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.trimEnd('/')?.let { if (it.isNotEmpty()) set += it }
        }
        return set.sorted()
    }

    fun load(ctx: Context, root: String): List<Species> {
        val photos = query(ctx, "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf("$root/%"))
        val byFolder = HashMap<String, ArrayList<Photo>>()
        for (p in photos) {
            if (!p.relPath.startsWith("$root/", ignoreCase = true)) continue
            val sp = p.relPath.substring(root.length + 1).substringBefore('/')
            if (sp.isEmpty()) continue
            byFolder.getOrPut(sp) { ArrayList() }.add(p)
        }
        val col = Collator.getInstance(Locale("es", "ES")).apply { strength = Collator.PRIMARY }
        return byFolder.map { (k, v) -> Species(k, v.sortedByDescending { it.taken }) }
            .sortedWith { a, b -> col.compare(a.common, b.common) }
    }
}
