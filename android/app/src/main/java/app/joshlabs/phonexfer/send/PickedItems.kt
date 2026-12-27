package app.joshlabs.phonexfer.send

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import app.joshlabs.phonexfer.data.ItemKind
import app.joshlabs.phonexfer.data.PhotoDao
import app.joshlabs.phonexfer.data.PhotoRecord
import app.joshlabs.phonexfer.data.PhotoStatus
import app.joshlabs.phonexfer.protocol.FALLBACK_FILE_NAME
import app.joshlabs.phonexfer.protocol.Protocol
import app.joshlabs.phonexfer.protocol.safeAlbumName
import app.joshlabs.phonexfer.protocol.safeFileName
import java.security.MessageDigest

/** What one hand-pick put in the queue, and what was left out for being too big. */
data class Picked(val added: Int, val skipped: Int)

/**
 * MediaStore ids are positive, so a document gets a negative key from its URI.
 * Same URI picked twice means the same row, which the ledger then ignores.
 */
fun fileKey(uri: String): Long {
    val digest = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray())
    var value = 0L
    for (i in 0 until 8) {
        value = (value shl 8) or (digest[i].toLong() and 0xff)
    }
    val positive = value and Long.MAX_VALUE
    return if (positive == 0L) -1L else -positive
}

/**
 * One-shot picks: chosen files and folders go straight into the queue instead of
 * becoming a saved source, so nothing is rescanned on the next launch.
 */
object PickedItems {
    /** Loose picks have no folder of their own, so they land side by side. */
    const val LOOSE_FOLDER = "Files"

    private const val MAX_DEPTH = 16

    suspend fun addFiles(
        context: Context,
        dao: PhotoDao,
        uris: List<Uri>,
        isCancelled: () -> Boolean = { false },
    ): Picked {
        var added = 0
        var skipped = 0
        for (uri in uris) {
            if (isCancelled()) return Picked(added, skipped)
            val meta = readMeta(context, uri) ?: continue
            if (meta.size > Protocol.MAX_BYTES) {
                skipped++
                continue
            }
            if (insert(dao, uri, meta, LOOSE_FOLDER)) added++
        }
        return Picked(added, skipped)
    }

    suspend fun addTree(
        context: Context,
        dao: PhotoDao,
        treeUri: Uri,
        isCancelled: () -> Boolean = { false },
    ): Picked {
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return Picked(0, 0)
        val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
        val rootName = readMeta(context, rootUri)?.name.orEmpty()
        var added = 0
        var skipped = 0
        for ((uri, meta) in collect(context, treeUri, rootId, rootName, isCancelled)) {
            if (isCancelled()) return Picked(added, skipped)
            if (meta.size > Protocol.MAX_BYTES) {
                skipped++
            } else if (insert(dao, uri, meta, meta.folder)) {
                added++
            }
        }
        return Picked(added, skipped)
    }

    /** Gallery items keep their MediaStore identity, so deleting the original still works. */
    suspend fun addPhotos(context: Context, dao: PhotoDao, ids: List<Long>): Picked {
        if (ids.isEmpty()) return Picked(0, 0)
        val projection = arrayOf(
            MediaItems.ID,
            MediaItems.NAME,
            MediaItems.SIZE,
            MediaItems.DATE_ADDED,
            MediaItems.DATE_TAKEN,
            MediaItems.MEDIA_TYPE,
        )
        val selection = "${MediaItems.MEDIA_FILTER} AND " +
            "${MediaItems.ID} IN (${ids.joinToString(",") { "?" }})"
        val args = ids.map { it.toString() }.toTypedArray()
        var added = 0
        context.contentResolver.query(
            MediaItems.COLLECTION,
            projection,
            selection,
            args,
            null,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaItems.ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaItems.NAME)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaItems.SIZE)
            val addedIdx = cursor.getColumnIndexOrThrow(MediaItems.DATE_ADDED)
            val takenIdx = cursor.getColumnIndex(MediaItems.DATE_TAKEN)
            val typeIdx = cursor.getColumnIndexOrThrow(MediaItems.MEDIA_TYPE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val size = cursor.getLong(sizeIdx)
                if (size <= 0L) continue
                val dateAdded = cursor.getLong(addedIdx)
                val taken = if (takenIdx >= 0) cursor.getLong(takenIdx) else 0L
                val inserted = dao.insertIgnore(
                    PhotoRecord(
                        mediaId = id,
                        uri = MediaItems.uriFor(id, cursor.getInt(typeIdx)).toString(),
                        displayName = cursor.getString(nameIdx) ?: "photo.jpg",
                        size = size,
                        dateTaken = if (taken > 0L) taken else dateAdded * 1000L,
                        dateAdded = dateAdded,
                        sha256 = null,
                        status = PhotoStatus.PENDING,
                        lastError = null,
                    ),
                )
                if (inserted > 0) added++
            }
        }
        return Picked(added, 0)
    }

    private suspend fun insert(dao: PhotoDao, uri: Uri, meta: DocMeta, folder: String): Boolean {
        val text = uri.toString()
        val inserted = dao.insertIgnore(
            PhotoRecord(
                mediaId = fileKey(text),
                uri = text,
                displayName = safeFileName(meta.name, FALLBACK_FILE_NAME),
                size = meta.size,
                dateTaken = meta.modified,
                dateAdded = meta.modified / 1000L,
                sha256 = null,
                status = PhotoStatus.PENDING,
                lastError = null,
                kind = ItemKind.FILE,
                album = safeAlbumName(folder.ifBlank { LOOSE_FOLDER }),
            ),
        )
        return inserted > 0
    }

    /** Subfolders keep their own name, since a receiver folder cannot nest. */
    private fun collect(
        context: Context,
        treeUri: Uri,
        rootId: String,
        rootName: String,
        isCancelled: () -> Boolean,
    ): List<Pair<Uri, DocMeta>> {
        val out = ArrayList<Pair<Uri, DocMeta>>()
        val folders = ArrayDeque<Triple<String, String, Int>>()
        folders += Triple(rootId, rootName, 0)
        while (folders.isNotEmpty()) {
            if (isCancelled()) return out
            val (currentId, currentFolder, depth) = folders.removeFirst()
            if (depth > MAX_DEPTH) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentId)
            context.contentResolver.query(children, DOC_PROJECTION, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (isCancelled()) return out
                    val childId = cursor.getString(0) ?: continue
                    val meta = readMeta(cursor, currentFolder)
                    if (meta.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        folders += Triple(childId, meta.name, depth + 1)
                    } else {
                        out += DocumentsContract.buildDocumentUriUsingTree(treeUri, childId) to meta
                    }
                }
            }
        }
        return out
    }

    private fun readMeta(context: Context, uri: Uri): DocMeta? =
        context.contentResolver.query(uri, DOC_PROJECTION, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) readMeta(cursor, "") else null
        }

    private fun readMeta(cursor: Cursor, folder: String): DocMeta {
        val modified = cursor.getLong(3)
        return DocMeta(
            name = cursor.getString(1).orEmpty(),
            mime = cursor.getString(2).orEmpty(),
            size = cursor.getLong(4),
            modified = if (modified > 0L) modified else System.currentTimeMillis(),
            folder = folder,
        )
    }

    private data class DocMeta(
        val name: String,
        val mime: String,
        val size: Long,
        val modified: Long,
        val folder: String,
    )

    private val DOC_PROJECTION = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE,
    )
}
