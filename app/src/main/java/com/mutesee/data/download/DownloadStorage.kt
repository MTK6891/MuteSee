package com.mutesee.data.download

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Where a finished audio file and its companion `.lrc` / `.jpg` went. */
data class SavedFile(
    val uri: String,
    val displayName: String,
    val location: String,
)

/** A folder that can receive audio files and sidecar files. */
interface FileDestination {
    val location: String

    fun isTaken(displayName: String): Boolean

    fun writeAudio(displayName: String, mimeType: String, source: File, overwrite: Boolean): SavedFile

    /** Returns null when the destination cannot hold non-media sidecars next to audio. */
    fun writeSidecar(displayName: String, mimeType: String, source: File, overwrite: Boolean): SavedFile?

    /** Removes a file written by this destination (used to roll back a partial save). */
    fun delete(file: SavedFile)
}

/** Default destination: MediaStore `Music/MuteSee` on Android 10+, public Music dir below. */
class MediaStoreDestination(private val context: Context) : FileDestination {
    private val resolver = context.contentResolver

    override val location: String = "Music/MuteSee"

    private val legacyDir: File
        get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "MuteSee")

    override fun isTaken(displayName: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return File(legacyDir, displayName).exists()
        }
        return findRowIds(displayName).isNotEmpty()
    }

    override fun writeAudio(
        displayName: String,
        mimeType: String,
        source: File,
        overwrite: Boolean,
    ): SavedFile {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return writeLegacy(displayName, mimeType, source, overwrite, scan = true)
        }
        return writeMediaStore(
            collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            displayName = displayName,
            mimeType = mimeType,
            source = source,
            overwrite = overwrite,
        )
    }

    override fun writeSidecar(
        displayName: String,
        mimeType: String,
        source: File,
        overwrite: Boolean,
    ): SavedFile? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return writeLegacy(displayName, mimeType, source, overwrite, scan = false)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Scoped storage (Android 11+) rejects non-media inserts into Music/ outside
            // MediaStore audio, so .lrc/.jpg companions need a SAF folder instead.
            return null
        }
        return runCatching {
            writeMediaStore(
                collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                displayName = displayName,
                mimeType = mimeType,
                source = source,
                overwrite = overwrite,
            )
        }.getOrNull()
    }

    override fun delete(file: SavedFile) {
        val uri = runCatching { Uri.parse(file.uri) }.getOrNull() ?: return
        if (uri.scheme == "file") {
            runCatching { uri.path?.let { File(it).delete() } }
            return
        }
        runCatching { resolver.delete(uri, null, null) }
    }

    private fun writeMediaStore(
        collection: Uri,
        displayName: String,
        mimeType: String,
        source: File,
        overwrite: Boolean,
    ): SavedFile {
        if (overwrite) deleteExisting(displayName)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(collection, values)
        } catch (e: Exception) {
            throw DownloadException(DownloadError.STORAGE, e.message ?: "insert failed", e)
        } ?: throw DownloadException(DownloadError.STORAGE, "MediaStore insert failed")
        try {
            val output = resolver.openOutputStream(uri)
                ?: throw DownloadException(DownloadError.STORAGE, "openOutputStream failed")
            output.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            }
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        } catch (e: DownloadException) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw DownloadException(DownloadError.STORAGE, e.message ?: "write failed", e)
        }
        return SavedFile(uri.toString(), displayName, location)
    }

    private fun writeLegacy(
        displayName: String,
        mimeType: String,
        source: File,
        overwrite: Boolean,
        scan: Boolean,
    ): SavedFile {
        try {
            val dir = legacyDir
            if (!dir.exists() && !dir.mkdirs()) {
                throw DownloadException(DownloadError.STORAGE, "cannot create ${dir.absolutePath}")
            }
            val target = File(dir, displayName)
            if (overwrite && target.exists()) target.delete()
            source.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            if (scan) {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(target.absolutePath),
                    arrayOf(mimeType),
                    null,
                )
            }
            return SavedFile(Uri.fromFile(target).toString(), displayName, location)
        } catch (e: DownloadException) {
            throw e
        } catch (e: Exception) {
            throw DownloadException(DownloadError.STORAGE, e.message ?: "write failed", e)
        }
    }

    private fun findRowIds(displayName: String): List<Long> {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val ids = ArrayList<Long>()
        resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?",
            arrayOf(displayName, RELATIVE_PATH),
            null,
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(idColumn))
            }
        }
        return ids
    }

    private fun deleteExisting(displayName: String) {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        for (id in findRowIds(displayName)) {
            val uri = ContentUris.withAppendedId(collection, id)
            runCatching { resolver.delete(uri, null, null) }
        }
    }

    companion object {
        const val RELATIVE_PATH = "Music/MuteSee/"
    }
}

/** Custom folder picked through the system folder chooser (SAF tree URI). */
class SafDestination(
    private val context: Context,
    private val treeUri: Uri,
) : FileDestination {
    private val resolver = context.contentResolver
    private val treeDocumentId: String = DocumentsContract.getTreeDocumentId(treeUri)

    override val location: String = treeUri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "SAF" } ?: "SAF"

    private fun parentDocumentUri(): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)

    private fun children(): Map<String, String> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocumentId)
        val map = LinkedHashMap<String, String>()
        try {
            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val id = cursor.getString(idIndex) ?: continue
                    val name = cursor.getString(nameIndex) ?: continue
                    map[name] = id
                }
            }
        } catch (e: Exception) {
            throw DownloadException(DownloadError.STORAGE, e.message ?: "cannot list folder", e)
        }
        return map
    }

    override fun isTaken(displayName: String): Boolean = children().containsKey(displayName)

    override fun writeAudio(
        displayName: String,
        mimeType: String,
        source: File,
        overwrite: Boolean,
    ): SavedFile = writeDocument(displayName, mimeType, source, overwrite)

    override fun writeSidecar(
        displayName: String,
        mimeType: String,
        source: File,
        overwrite: Boolean,
    ): SavedFile = writeDocument(displayName, mimeType, source, overwrite)

    override fun delete(file: SavedFile) {
        val uri = runCatching { Uri.parse(file.uri) }.getOrNull() ?: return
        runCatching { DocumentsContract.deleteDocument(resolver, uri) }
    }

    private fun writeDocument(
        displayName: String,
        mimeType: String,
        source: File,
        overwrite: Boolean,
    ): SavedFile {
        try {
            val existingId = children()[displayName]
            if (existingId != null && overwrite) {
                val existingUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, existingId)
                runCatching { DocumentsContract.deleteDocument(resolver, existingUri) }
            }
            val target = DocumentsContract.createDocument(
                resolver,
                parentDocumentUri(),
                mimeType,
                displayName,
            ) ?: throw DownloadException(DownloadError.STORAGE, "cannot create $displayName")
            val output = resolver.openOutputStream(target, "w")
                ?: throw DownloadException(DownloadError.STORAGE, "cannot open $displayName")
            output.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            }
            return SavedFile(target.toString(), displayName, location)
        } catch (e: DownloadException) {
            throw e
        } catch (e: Exception) {
            throw DownloadException(DownloadError.STORAGE, e.message ?: "write failed", e)
        }
    }
}

fun destinationFor(context: Context, options: DownloadOptions): FileDestination {
    if (options.customFolder) {
        val tree = runCatching { Uri.parse(options.folderTreeUri) }.getOrNull()
        if (tree != null) {
            val safe = runCatching { SafDestination(context, tree) }.getOrNull()
            if (safe != null) return safe
        }
        throw DownloadException(DownloadError.STORAGE, "invalid download folder")
    }
    return MediaStoreDestination(context)
}

@Suppress("unused")
private fun IOException.toStorage(): DownloadException =
    DownloadException(DownloadError.STORAGE, message ?: "storage error", this)
