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
    val added: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    val mime: String,
    val duration: Long = 0,
) {
    val isVideo: Boolean get() = mime.startsWith("video")
    val isPdf: Boolean get() = mime == "application/pdf"
}

/** "1:05" o "1:02:03" */
fun durText(ms: Long): String {
    val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val ss = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
}

/** Una especie de MIS AVES o, con phone = true, una carpeta del teléfono (folder = ruta completa). */
data class Species(val folder: String, val photos: List<Photo>, val phone: Boolean = false) {
    val common: String get() = if (phone) friendlyFolder(folder) else if (folder.isEmpty()) "Fotos sueltas" else folder.substringBefore(" (").trim()
    val scientific: String get() = if (phone) folder else if (folder.contains(" (")) folder.substringAfter(" (").removeSuffix(")").trim() else ""
    val cover: Photo get() = photos.first()
    val lastAdded: Long by lazy { photos.maxOf { it.added } }
}

/** Formas de ordenar las especies del inicio. */
enum class SpeciesSort(val label: String) {
    NAME_AZ("Nombre (A-Z)"),
    NAME_ZA("Nombre (Z-A)"),
    TAKEN_NEW("Última foto tomada (reciente primero)"),
    TAKEN_OLD("Última foto tomada (antigua primero)"),
    ADDED_NEW("Última foto añadida a la galería"),
    COUNT("Número de fotos (más primero)"),
    COUNT_LESS("Número de fotos (menos primero)"),
}

/** Formas de ordenar las fotos dentro de una carpeta. */
enum class PhotoSort(val label: String) {
    TAKEN_NEW("Fecha de captura (reciente primero)"),
    TAKEN_OLD("Fecha de captura (antigua primero)"),
    ADDED_NEW("Fecha añadida a la galería (reciente primero)"),
    ADDED_OLD("Fecha añadida a la galería (antigua primero)"),
    NAME_AZ("Nombre de archivo (A-Z)"),
    NAME_ZA("Nombre de archivo (Z-A)"),
    SIZE("Tamaño (mayor primero)"),
}

fun sortSpecies(list: List<Species>, how: SpeciesSort): List<Species> {
    val col = Collator.getInstance(Locale("es", "ES")).apply { strength = Collator.PRIMARY }
    val byName = Comparator<Species> { a, b -> col.compare(a.common, b.common) }
    return when (how) {
        SpeciesSort.NAME_AZ -> list.sortedWith(byName)
        SpeciesSort.NAME_ZA -> list.sortedWith(byName.reversed())
        SpeciesSort.TAKEN_NEW -> list.sortedByDescending { it.cover.taken }
        SpeciesSort.TAKEN_OLD -> list.sortedBy { it.cover.taken }
        SpeciesSort.ADDED_NEW -> list.sortedByDescending { it.lastAdded }
        SpeciesSort.COUNT -> list.sortedWith(compareByDescending<Species> { it.photos.size }.then(byName))
        SpeciesSort.COUNT_LESS -> list.sortedWith(compareBy<Species> { it.photos.size }.then(byName))
    }
}

fun sortPhotos(list: List<Photo>, how: PhotoSort): List<Photo> {
    val col = Collator.getInstance(Locale("es", "ES")).apply { strength = Collator.SECONDARY }
    return when (how) {
        PhotoSort.TAKEN_NEW -> list.sortedByDescending { it.taken }
        PhotoSort.TAKEN_OLD -> list.sortedBy { it.taken }
        PhotoSort.ADDED_NEW -> list.sortedByDescending { it.added }
        PhotoSort.ADDED_OLD -> list.sortedBy { it.added }
        PhotoSort.NAME_AZ -> list.sortedWith { a, b -> col.compare(a.name, b.name) }
        PhotoSort.NAME_ZA -> list.sortedWith { a, b -> col.compare(b.name, a.name) }
        PhotoSort.SIZE -> list.sortedByDescending { it.size }
    }
}

/** Nombre bonito para una carpeta del teléfono. */
fun friendlyFolder(path: String): String = when (val n = path.substringAfterLast('/')) {
    "Camera" -> "Cámara"
    "Screenshots" -> "Capturas"
    "Download" -> "Descargas"
    "Pictures" -> "Imágenes"
    "Restored" -> "Restauradas"
    else -> n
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
    fun speciesSort(ctx: Context): SpeciesSort = runCatching { SpeciesSort.valueOf(p(ctx).getString("ssort", null)!!) }.getOrDefault(SpeciesSort.NAME_AZ)
    fun setSpeciesSort(ctx: Context, v: SpeciesSort) = p(ctx).edit().putString("ssort", v.name).apply()
    /** Portadas elegidas a mano: "carpeta<TAB>nombre de la foto". */
    fun covers(ctx: Context): Map<String, String> = (p(ctx).getStringSet("covers", emptySet()) ?: emptySet())
        .mapNotNull { it.split('\t').takeIf { l -> l.size == 2 }?.let { l -> l[0] to l[1] } }.toMap()
    fun setCovers(ctx: Context, v: Map<String, String>) = p(ctx).edit().putStringSet("covers", v.map { "${it.key}\t${it.value}" }.toSet()).apply()
    /** "aves" = carpeta MIS AVES, "tlf" = resto de carpetas del teléfono. */
    fun mode(ctx: Context): String = p(ctx).getString("mode", "aves") ?: "aves"
    fun setMode(ctx: Context, v: String) = p(ctx).edit().putString("mode", v).apply()
    fun photoSort(ctx: Context): PhotoSort = runCatching { PhotoSort.valueOf(p(ctx).getString("psort", null)!!) }.getOrDefault(PhotoSort.TAKEN_NEW)
    fun setPhotoSort(ctx: Context, v: PhotoSort) = p(ctx).edit().putString("psort", v.name).apply()
}

object Repo {
    private val collection: Uri get() = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private fun query(ctx: Context, selection: String?, args: Array<String>?): List<Photo> =
        queryOne(ctx, false, selection, args) + queryOne(ctx, true, selection, args) + queryPdf(ctx, selection, args)

    /** PDF: Android solo deja verlos con "Acceso a todos los archivos". */
    private fun queryPdf(ctx: Context, selection: String?, args: Array<String>?): List<Photo> {
        if (!android.os.Environment.isExternalStorageManager()) return emptyList()
        val sel = (if (selection != null) "($selection) AND " else "") + MediaStore.MediaColumns.MIME_TYPE + "=?"
        val a = (args ?: emptyArray()) + "application/pdf"
        return queryOne(ctx, false, sel, a, pdf = true)
    }

    /** Fotos (video = false) o vídeos (video = true) */
    private fun queryOne(ctx: Context, video: Boolean, selection: String?, args: Array<String>?, pdf: Boolean = false): List<Photo> {
        val proj = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.VOLUME_NAME,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DURATION,
        )
        val coll = when {
            pdf -> MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
            video -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            else -> collection
        }
        val out = ArrayList<Photo>()
        runCatching {
            ctx.contentResolver.query(coll, proj, selection, args, null)?.use { c ->
                val ix = proj.map { c.getColumnIndexOrThrow(it) }
                while (c.moveToNext()) {
                    val id = c.getLong(ix[0])
                    val vol = c.getString(ix[3]) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY
                    val taken = if (!c.isNull(ix[4]) && c.getLong(ix[4]) > 0) c.getLong(ix[4]) else c.getLong(ix[5]) * 1000
                    out += Photo(
                        id = id,
                        uri = ContentUris.withAppendedId(
                            when {
                                pdf -> MediaStore.Files.getContentUri(vol)
                                video -> MediaStore.Video.Media.getContentUri(vol)
                                else -> MediaStore.Images.Media.getContentUri(vol)
                            }, id),
                        name = c.getString(ix[1]) ?: "",
                        relPath = (c.getString(ix[2]) ?: "").trimEnd('/'),
                        volume = vol,
                        taken = taken,
                        added = c.getLong(ix[10]) * 1000,
                        size = c.getLong(ix[6]),
                        width = c.getInt(ix[7]),
                        height = c.getInt(ix[8]),
                        mime = c.getString(ix[9]) ?: if (video) "video/mp4" else "image/jpeg",
                        duration = if (c.isNull(ix[11])) 0 else c.getLong(ix[11]),
                    )
                }
            }
        }
        return out
    }

    /** Carpetas del móvil que tienen al menos 3 subcarpetas con fotos (posibles carpetas "MIS AVES"). */
    fun candidates(ctx: Context): List<Pair<String, Int>> {
        val all = folders(ctx)
        val children = HashMap<String, HashSet<String>>()
        val withPhotos = HashSet<String>()
        all.forEach { rel ->
            val seg = rel.split('/').filter { it.isNotEmpty() }
            withPhotos.add(seg.joinToString("/"))
            for (dd in 1 until seg.size) {
                val prefix = seg.take(dd).joinToString("/")
                children.getOrPut(prefix) { HashSet() }.add(seg[dd])
            }
        }
        // Cualquier carpeta con subcarpetas, más las que se llamen Mi Galería / MIS AVES aunque solo tengan fotos sueltas
        val keys = children.keys + withPhotos.filter { normal(it.substringAfterLast('/')) in setOf("mi galeria", "mis aves") }
        fun rank(p: String) = when (normal(p.substringAfterLast('/'))) { "mi galeria" -> 0; "mis aves" -> 1; else -> 2 }
        return keys.distinct().map { it to (children[it]?.size ?: 0) }
            .sortedWith(compareBy<Pair<String, Int>>({ rank(it.first) }, { -it.second }))
    }

    /** Busca automáticamente la carpeta "Mi Galería" (o, si no hay, la antigua "MIS AVES"). */
    fun detectRoot(ctx: Context): String? {
        val all = folders(ctx)
        // Primero: la carpeta "Mi Galería" que tenga fotos (la que más)
        val withPhotos = all.mapNotNull { rel ->
            val seg = rel.split('/').filter { it.isNotEmpty() }
            val i = seg.indexOfFirst { normal(it) == "mi galeria" }
            if (i >= 0) seg.take(i + 1).joinToString("/") else null
        }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        if (withPhotos != null) return withPhotos
        for (want in listOf("mi galeria", "mis aves")) {
            if (want == "mi galeria") {
                // también vale aunque esté vacía (sin fotos todavía)
                runCatching {
                    for (base in listOf("Pictures", "DCIM", "", "Download")) {
                        val dir = if (base.isEmpty()) ext else java.io.File(ext, base)
                        dir.listFiles()?.firstOrNull { it.isDirectory && normal(it.name) == want }?.let {
                            return if (base.isEmpty()) it.name else "$base/${it.name}"
                        }
                    }
                }
                // y si está metida dentro de otras carpetas, buscarla en todo el móvil
                allDirs().firstOrNull { normal(it.substringAfterLast('/')) == want }?.let { return it }
            }
            for (rel in all) {
                val seg = rel.split('/').filter { it.isNotEmpty() }
                val i = seg.indexOfFirst { normal(it) == want }
                if (i >= 0) return seg.take(i + 1).joinToString("/")
            }
        }
        return null
    }

    val ext: java.io.File get() = android.os.Environment.getExternalStorageDirectory()
    fun dirExists(rel: String): Boolean = java.io.File(ext, rel).isDirectory

    /** Todas las carpetas del móvil (aunque estén vacías), como rutas relativas. Sin ocultas ni Android/. */
    fun allDirs(): List<String> {
        val out = ArrayList<String>()
        fun walk(f: java.io.File, rel: String, depth: Int) {
            if (depth > 6 || out.size > 6000) return
            val kids = f.listFiles() ?: return
            for (k in kids) {
                if (!k.isDirectory || k.name.startsWith(".")) continue
                if (depth == 0 && k.name.equals("Android", true)) continue
                val r = if (rel.isEmpty()) k.name else "$rel/${k.name}"
                out.add(r); walk(k, r, depth + 1)
            }
        }
        walk(ext, "", 0)
        return out
    }

    /** Crea Imágenes/Mi Galería si no existe y devuelve su ruta. */
    fun createMiGaleria(): String? {
        val pics = android.os.Environment.DIRECTORY_PICTURES
        val f = java.io.File(ext, "$pics/Mi Galería")
        return if (f.isDirectory || f.mkdirs()) "$pics/Mi Galería" else null
    }

    /** true si la ruta está dentro de una carpeta llamada "Mi Galería". */
    fun inMiGaleria(rel: String): Boolean = rel.split('/').any { normal(it) == "mi galeria" }

    /** Todas las carpetas del móvil que contienen fotos. */
    fun folders(ctx: Context): List<String> {
        val set = HashSet<String>()
        for (coll in listOf(collection, MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL))) runCatching {
            ctx.contentResolver.query(coll, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { c ->
                while (c.moveToNext()) c.getString(0)?.trimEnd('/')?.let { if (it.isNotEmpty()) set += it }
            }
        }
        return set.sorted()
    }

    /** Todas las carpetas del teléfono con fotos, menos la carpeta MIS AVES y lo que hay dentro. */
    fun loadPhone(ctx: Context, root: String?): List<Species> {
        val byFolder = HashMap<String, ArrayList<Photo>>()
        for (p in query(ctx, null, null)) {
            if (p.relPath.isEmpty()) continue
            if (root != null && (p.relPath.equals(root, true) || p.relPath.startsWith("$root/", true))) continue
            if (inMiGaleria(p.relPath)) continue  // la carpeta Mi Galería nunca sale en Teléfono
            byFolder.getOrPut(p.relPath) { ArrayList() }.add(p)
        }
        return byFolder.map { (k, v) -> Species(k, v.sortedByDescending { it.taken }, phone = true) }
    }

    fun load(ctx: Context, root: String): List<Species> {
        // Se compara la ruta sin tildes ni mayúsculas para no fallar por "Galería"/"Galeria"
        val nr = normal(root.trimEnd('/'))
        val byFolder = HashMap<String, ArrayList<Photo>>()
        for (p in query(ctx, null, null)) {
            val np = normal(p.relPath)
            if (np == nr) { byFolder.getOrPut("") { ArrayList() }.add(p); continue }   // fotos sueltas
            if (!np.startsWith("$nr/")) continue
            val sp = p.relPath.split('/').filter { it.isNotEmpty() }.getOrNull(nr.split('/').size) ?: continue
            byFolder.getOrPut(sp) { ArrayList() }.add(p)
        }
        val col = Collator.getInstance(Locale("es", "ES")).apply { strength = Collator.PRIMARY }
        return byFolder.map { (k, v) -> Species(k, v.sortedByDescending { it.taken }) }
            .sortedWith { a, b -> col.compare(a.common, b.common) }
    }

    /** Imágenes que hay de verdad en la carpeta (aunque Android no las tenga en su índice). */
    fun filesOnDisk(root: String): List<java.io.File> {
        val exts = setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "dng", "mp4", "mov", "3gp", "3g2", "mkv", "webm", "m4v", "avi", "wmv", "flv", "ts", "mts", "m2ts", "mpg", "mpeg", "vob", "ogv", "pdf")
        return java.io.File(ext, root).walkTopDown().maxDepth(4)
            .filter { it.isFile && it.extension.lowercase() in exts && !it.name.startsWith(".") }.take(5000).toList()
    }
    /** Archivos .nomedia que ocultan la carpeta (en ella, dentro o en las de fuera). */
    fun noMediaFiles(root: String): List<java.io.File> {
        val out = ArrayList<java.io.File>()
        var f: java.io.File? = java.io.File(ext, root)
        while (f != null && f != ext) { java.io.File(f, ".nomedia").takeIf { it.exists() }?.let { out += it }; f = f.parentFile }
        java.io.File(ext, root).walkTopDown().maxDepth(3).filter { it.name == ".nomedia" }.forEach { if (it !in out) out += it }
        return out
    }
    fun hasNoMedia(root: String): Boolean {
        var f: java.io.File? = java.io.File(ext, root)
        while (f != null && f != ext) { if (java.io.File(f, ".nomedia").exists()) return true; f = f.parentFile }
        return java.io.File(ext, root).walkTopDown().maxDepth(3).any { it.name == ".nomedia" }
    }
}
