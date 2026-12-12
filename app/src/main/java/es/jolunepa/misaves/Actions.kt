package es.jolunepa.misaves

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Acciones sobre las fotos: compartir, copiar, mover, renombrar y mandar a la papelera. */
object Actions {

    fun share(ctx: Context, photos: List<Photo>, pkg: String? = null) {
        if (photos.isEmpty()) return
        val uris = ArrayList<Uri>(photos.map { it.uri })
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply { putExtra(Intent.EXTRA_STREAM, uris[0]) }
        else Intent(Intent.ACTION_SEND_MULTIPLE).apply { putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) }
        i.type = when {
            photos.all { it.isVideo } -> "video/*"
            photos.none { it.isVideo } -> "image/*"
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
    suspend fun askWrite(act: MainActivity, photos: List<Photo>): Boolean {
        val pi = MediaStore.createWriteRequest(act.contentResolver, photos.map { it.uri })
        return act.askSystem(pi)
    }

    suspend fun rename(act: MainActivity, p: Photo, newNameRaw: String): String? {
        var newName = newNameRaw.trim()
        if (newName.isEmpty()) return "Escribe un nombre"
        val ext = p.name.substringAfterLast('.', "")
        if (ext.isNotEmpty() && !newName.endsWith(".$ext", ignoreCase = true)) newName += ".$ext"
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

    /** Manda las fotos a la papelera del móvil (se pueden recuperar durante 30 días). */
    /** Manda a la papelera todas las fotos de una carpeta (por tandas, para no saturar al sistema). */
    suspend fun trashAll(act: MainActivity, photos: List<Photo>): Boolean {
        if (photos.isEmpty()) return false
        for (part in photos.chunked(400)) {
            val pi = MediaStore.createTrashRequest(act.contentResolver, part.map { it.uri }, true)
            if (!act.askSystem(pi)) return false
        }
        return true
    }

    suspend fun trash(act: MainActivity, photos: List<Photo>): Boolean {
        if (photos.isEmpty()) return false
        val pi = MediaStore.createTrashRequest(act.contentResolver, photos.map { it.uri }, true)
        return act.askSystem(pi)
    }
}
