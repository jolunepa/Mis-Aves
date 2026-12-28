package es.jolunepa.misaves

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Acciones sobre las fotos: compartir, copiar, mover, renombrar y borrar. */
object Actions {
    /** Con "Acceso a todos los archivos" se trabaja con los archivos directamente (vale en cualquier carpeta). */
    private fun fileMode(): Boolean = android.os.Environment.isExternalStorageManager()
    private fun fileOf(p: Photo) = java.io.File(Repo.ext, "${p.relPath}/${p.name}")
    private fun freeName(dir: java.io.File, name: String): java.io.File {
        var f = java.io.File(dir, name); var i = 1
        val base = name.substringBeforeLast('.'); val e = name.substringAfterLast('.', "")
        while (f.exists()) { f = java.io.File(dir, if (e.isEmpty()) "$base ($i)" else "$base ($i).$e"); i++ }
        return f
    }
    /** Avisa a Android de los cambios para que la galería se actualice */
    private suspend fun scan(ctx: Context, paths: List<String>) {
        if (paths.isEmpty()) return
        val done = kotlinx.coroutines.CompletableDeferred<Unit>(); var left = paths.size
        android.media.MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null) { _, _ -> if (--left <= 0) done.complete(Unit) }
        kotlinx.coroutines.withTimeoutOrNull(30000) { done.await() }
    }
    private fun movable(rel: String) = rel.startsWith("DCIM/", true) || rel.startsWith("Pictures/", true) || rel.startsWith("Movies/", true) ||
        rel.equals("DCIM", true) || rel.equals("Pictures", true) || rel.equals("Movies", true)


    fun share(ctx: Context, photos: List<Photo>, pkg: String? = null) {
        if (photos.isEmpty()) return
        val uris = ArrayList<Uri>(photos.map { it.uri })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply { putExtra(Intent.EXTRA_STREAM, uris[0]) }
        else Intent(Intent.ACTION_SEND_MULTIPLE).apply { putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) }
        i.type = when {
            photos.all { it.isPdf } -> "application/pdf"
            photos.all { it.isVideo } -> "video/*"
            photos.none { it.isVideo || it.isPdf } -> "image/*"
            else -> "*/*"
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (pkg != null) {
            val candidates = if (pkg == "com.whatsapp") listOf("com.whatsapp", "com.whatsapp.w4b") else listOf(pkg)
            for (p in candidates) {
                val direct = Intent(i).setPackage(p)
                if (direct.resolveActivity(ctx.packageManager) != null) {
                    runCatching { ctx.startActivity(direct) }.onSuccess { return }
                }
            }
        }
        ctx.startActivity(Intent.createChooser(i, "Compartir con…"))
    }

    /** Pide permiso al sistema para modificar estas fotos. */
    suspend fun askWriteOne(act: MainActivity, p: Photo): Boolean = askWrite(act, listOf(p))
    suspend fun askWrite(act: MainActivity, photos: List<Photo>): Boolean {
        val pi = MediaStore.createWriteRequest(act.contentResolver, photos.map { it.uri })
        return act.askSystem(pi)
    }

    suspend fun rename(act: MainActivity, p: Photo, newNameRaw: String): String? {
        var newName = newNameRaw.trim()
        if (newName.isEmpty()) return "Escribe un nombre"
        val ext = p.name.substringAfterLast('.', "")
        if (ext.isNotEmpty() && !newName.endsWith(".$ext", ignoreCase = true)) newName += ".$ext"
        if (fileMode()) return withContext(Dispatchers.IO) {
            val src = fileOf(p); val dst = java.io.File(src.parentFile, newName)
            if (dst.exists()) return@withContext "Ya existe un archivo con ese nombre"
            if (src.renameTo(dst)) { scan(act, listOf(src.absolutePath, dst.absolutePath)); null } else "No se ha podido cambiar el nombre"
        }
        if (!askWrite(act, listOf(p))) return "Cancelado"
        return withContext(Dispatchers.IO) {
            runCatching {
                val v = ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME, newName) }
                act.contentResolver.update(p.uri, v, null, null)
                null
            }.getOrElse { "No se ha podido cambiar el nombre (¿ya existe una foto con ese nombre?)" }
        }
    }

    suspend fun move(act: MainActivity, photos: List<Photo>, destRel: String): Int = moveEach(act, photos) { destRel }

    /** Mueve cada foto a la carpeta que diga destFor (por tandas de 400 para no saturar al sistema). */
    suspend fun moveEach(act: MainActivity, photos: List<Photo>, destFor: (Photo) -> String): Int {
        if (fileMode()) return withContext(Dispatchers.IO) {
            val changed = ArrayList<String>(); var k = 0
            for (p in photos) runCatching {
                val src = fileOf(p); val dir = java.io.File(Repo.ext, destFor(p).trimEnd('/')); dir.mkdirs()
                if (src.parentFile == dir) return@runCatching
                val dst = freeName(dir, p.name)
                if (src.renameTo(dst) || (src.copyTo(dst).exists() && src.delete())) { k++; changed += src.absolutePath; changed += dst.absolutePath }
            }
            scan(act, changed); k
        }
        if (photos.any { !movable(destFor(it)) || !movable(it.relPath) }) {
            withContext(Dispatchers.Main) { toast(act, "Para mover aquí, da a la app \"Acceso a todos los archivos\" (aviso en Mi Galería)") }
        }
        var n = 0
        for (part in photos.chunked(400)) {
            if (!askWrite(act, part)) return n
            n += withContext(Dispatchers.IO) {
                var k = 0
                for (p in part) {
                    runCatching {
                        val v = ContentValues().apply { put(MediaStore.Images.Media.RELATIVE_PATH, destFor(p).trimEnd('/') + "/") }
                        if (act.contentResolver.update(p.uri, v, null, null) > 0) k++
                    }
                }
                k
            }
        }
        return n
    }

    suspend fun copy(ctx: Context, photos: List<Photo>, destRel: String): Int = withContext(Dispatchers.IO) {
        if (fileMode()) {
            val dir = java.io.File(Repo.ext, destRel.trimEnd('/')); dir.mkdirs()
            val made = ArrayList<String>()
            for (p in photos) runCatching {
                val dst = freeName(dir, p.name)
                ctx.contentResolver.openInputStream(p.uri).use { i -> dst.outputStream().use { o -> i!!.copyTo(o, 256 * 1024) } }
                dst.setLastModified(fileOf(p).lastModified())
                made += dst.absolutePath
            }
            scan(ctx, made)
            return@withContext made.size
        }
        var n = 0
        val cr = ctx.contentResolver
        for (p in photos) {
            runCatching {
                val v = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, p.name)
                    put(MediaStore.Images.Media.MIME_TYPE, p.mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, destRel.trimEnd('/') + "/")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val coll = if (p.isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val target = cr.insert(coll, v)
                    ?: error("sin destino")
                cr.openInputStream(p.uri).use { inp ->
                    cr.openOutputStream(target).use { out -> inp!!.copyTo(out!!, 128 * 1024) }
                }
                cr.update(target, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                n++
            }
        }
        n
    }

    /** Borra las fotos/vídeos definitivamente (sin papelera). Por tandas, para no saturar al sistema. */
    suspend fun trashAll(act: MainActivity, photos: List<Photo>): Boolean = trash(act, photos)
    suspend fun trash(act: MainActivity, photos: List<Photo>): Boolean {
        if (photos.isEmpty()) return false
        if (fileMode()) return withContext(Dispatchers.IO) {
            val gone = ArrayList<String>()
            for (p in photos) runCatching {
                val f = fileOf(p)
                if (f.delete() || !f.exists()) { gone += f.absolutePath; runCatching { act.contentResolver.delete(p.uri, null, null) } }
            }
            scan(act, gone)
            gone.isNotEmpty()
        }
        for (part in photos.chunked(400)) {
            val pi = MediaStore.createDeleteRequest(act.contentResolver, part.map { it.uri })
            if (!act.askSystem(pi)) return false
        }
        return true
    }
}
