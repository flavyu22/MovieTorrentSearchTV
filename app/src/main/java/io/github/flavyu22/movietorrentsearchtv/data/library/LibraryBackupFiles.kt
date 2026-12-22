package io.github.flavyu22.movietorrentsearchtv.data.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Where backups are kept: a file picked by the user or, on the many TVs without a file picker,
 * the app's own folder on shared storage, which a computer or a file manager can reach.
 */
internal class LibraryBackupFiles(private val context: Context) {
    val folder: File? get() = context.getExternalFilesDir(FOLDER)

    fun suggestedName(): String =
        PREFIX + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + SUFFIX

    fun write(uri: Uri, content: String) {
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("The backup file cannot be opened")
        stream.use { it.write(content.toByteArray()) }
    }

    fun writeToFolder(content: String): File {
        val target = File(folder ?: throw IOException("No shared storage"), suggestedName())
        target.writeText(content)
        return target
    }

    fun read(uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("The backup file cannot be opened")
        return stream.use(::readBounded)
    }

    /** The newest backup of the app's folder; null when there is none. */
    fun readFromFolder(): String? = folder
        ?.listFiles { file -> file.isFile && file.name.endsWith(SUFFIX) }
        ?.maxByOrNull(File::lastModified)
        ?.inputStream()
        ?.use(::readBounded)

    private fun readBounded(stream: InputStream): String {
        val limit = LibraryBackupCodec.MAX_BACKUP_BYTES
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            bytes.write(buffer, 0, read)
            if (bytes.size() > limit) throw IOException("The backup file is too large")
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val MIME_TYPE = "application/json"
        private const val FOLDER = "backup"
        private const val PREFIX = "movietorrent-backup-"
        private const val SUFFIX = ".json"

        /** Android TV answers file-picker intents with a stub that only says "not available". */
        private const val TV_STUB_PACKAGE = "frameworkpackagestubs"

        fun hasFilePicker(context: Context): Boolean =
            listOf(Intent.ACTION_CREATE_DOCUMENT, Intent.ACTION_OPEN_DOCUMENT).all { action ->
                val handler = Intent(action)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(MIME_TYPE)
                    .resolveActivity(context.packageManager)
                handler != null && !handler.packageName.contains(TV_STUB_PACKAGE)
            }
    }
}
