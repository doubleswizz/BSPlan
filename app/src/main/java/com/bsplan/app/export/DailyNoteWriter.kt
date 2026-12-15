package com.bsplan.app.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File
import java.io.OutputStream

/**
 * Where the Markdown daily notes go (Oct 2026): Documents/BSPlan/Daily Notes by default, or a
 * folder the user picked (an Obsidian vault, a Syncthing folder) through Android's folder picker.
 * The picked folder is kept on this tablet only (its own preferences, not the exported settings).
 */
object DailyNoteWriter {
    private const val PREFS = "daily_notes"
    private const val KEY_TREE = "tree_uri"

    fun defaultFolder(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "BSPlan/Daily Notes")

    fun chosenFolder(context: Context): Uri? =
        prefs(context).getString(KEY_TREE, null)?.let(Uri::parse)

    /** Keeps the folder the picker returned, with lasting read and write access to it. */
    fun chooseFolder(context: Context, tree: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(tree, flags)
        val old = chosenFolder(context)
        prefs(context).edit().putString(KEY_TREE, tree.toString()).apply()
        if (old != null && old != tree && !stillUsedByExportFolders(context, old)) {
            runCatching { context.contentResolver.releasePersistableUriPermission(old, flags) }
        }
    }

    fun useDefaultFolder(context: Context) {
        val old = chosenFolder(context)
        prefs(context).edit().remove(KEY_TREE).apply()
        if (old != null && !stillUsedByExportFolders(context, old)) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
        }
    }

    private fun stillUsedByExportFolders(context: Context, folder: Uri): Boolean =
        folder == com.bsplan.app.io.ExportFolders.chosen(context, com.bsplan.app.io.ExportKind.PDF) ||
            folder == com.bsplan.app.io.ExportFolders.chosen(context, com.bsplan.app.io.ExportKind.MARKDOWN)

    /** "Documents/BSPlan/Daily Notes" or the picked folder's name, for Settings. */
    fun folderLabel(context: Context): String {
        val tree = chosenFolder(context) ?: return "Documents/BSPlan/Daily Notes"
        return runCatching { DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifEmpty { "Chosen folder" } }
            .getOrDefault("Chosen folder")
    }

    /**
     * Writes [fileName]: reads what is there, lets [update] make the new content, writes it.
     * Blocking; call from a background thread.
     */
    fun write(context: Context, fileName: String, update: (existing: String?) -> String) {
        writeTo(context, chosenFolder(context), fileName, update)
    }

    /** As [write], in [tree]; null is the default folder. */
    fun writeTo(context: Context, tree: Uri?, fileName: String, update: (existing: String?) -> String) {
        if (tree == null) writeFile(fileName, update) else writeDocument(context, tree, fileName, update)
    }

    /**
     * Writes [fileName] in the folder [subfolder] of [tree] (null is the default folder), replacing
     * a file of that name. Made beside the old file first, so a failure can't harm it. Blocking.
     */
    fun writeBinary(context: Context, tree: Uri?, subfolder: String, fileName: String, write: (OutputStream) -> Unit) {
        if (tree == null) {
            val dir = File(defaultFolder(), subfolder).apply { mkdirs() }
            val tmp = File(dir, "$fileName.tmp")
            tmp.outputStream().use(write)
            val target = File(dir, fileName)
            if (!tmp.renameTo(target)) {
                target.delete()
                check(tmp.renameTo(target)) { "Could not save ${target.absolutePath}" }
            }
            return
        }
        val resolver = context.contentResolver
        val parent = findChild(context, tree, subfolder)
            ?: DocumentsContract.createDocument(
                resolver,
                DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)),
                DocumentsContract.Document.MIME_TYPE_DIR,
                subfolder
            )
            ?: error("The folder refused a new folder")
        val target = findChild(context, parent, fileName)
            ?: DocumentsContract.createDocument(resolver, parent, "image/png", fileName)
            ?: error("The folder refused a new file")
        resolver.openOutputStream(target, "wt")?.use(write) ?: error("Could not write $fileName")
    }

    private fun writeFile(fileName: String, update: (String?) -> String) {
        val dir = defaultFolder().apply { mkdirs() }
        val target = File(dir, fileName)
        val content = update(if (target.isFile) target.readText() else null)
        val tmp = File(dir, "$fileName.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.delete()
            check(tmp.renameTo(target)) { "Could not save ${target.absolutePath}" }
        }
    }

    @Synchronized
    private fun writeDocument(context: Context, tree: Uri, fileName: String, update: (String?) -> String) {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val existing = findChild(context, tree, fileName)
        var target = existing
        fun readDocument() = target?.let { uri ->
            val stream = resolver.openInputStream(uri) ?: error("Could not read existing $fileName")
            stream.use { it.readBytes() }
        }
        writeOverSafely(
            keepDir = File(context.filesDir, KEEP_DIR),
            key = "${tree.toString().hashCode().toUInt().toString(16)}-$fileName",
            current = readDocument(),
            update = update,
            readCurrent = ::readDocument
        ) { bytes ->
            // application/octet-stream: providers keep the name as given (no ".txt" added)
            val doc = target ?: DocumentsContract.createDocument(resolver, parent, "application/octet-stream", fileName)
                ?: error("The folder refused a new file")
            target = doc
            resolver.openOutputStream(doc, "wt")?.use { it.write(bytes) } ?: error("Could not write $fileName")
        }
    }

    /**
     * Writes a note in a picked folder, where the only way is to write over the file itself (Dec
     * 2026). A write that is cut short (storage full, the app closed) leaves only the start of the
     * new text, and the user's own lines after BSPlan's part are gone. So the note's text from
     * before the write is kept on the tablet until the write is whole:
     * - the write fails: the old text is written back;
     * - that fails too, or the app was closed: the next write finds the cut note (it is the start
     *   of what was being written, or of the old text being written back) and makes the new note
     *   from the kept text;
     * - a note the user changed since is never replaced by the kept text.
     *
     * @param current the note's bytes now, null when there is no note yet
     * @param write writes the whole note; throws when it can't
     */
    internal fun writeOverSafely(
        keepDir: File,
        key: String,
        current: ByteArray?,
        update: (existing: String?) -> String,
        readCurrent: (() -> ByteArray?)? = null,
        write: (ByteArray) -> Unit
    ) {
        val keptOld = File(keepDir, "$key.old")
        val keptNew = File(keepDir, "$key.new")
        fun forget() {
            keptOld.delete()
            keptNew.delete()
        }

        var old = current
        if (keptOld.isFile) {
            val attempted = if (keptNew.isFile) keptNew.readBytes() else null
            val kept = keptOld.readBytes()
            fun isStartOf(whole: ByteArray?) = current != null && whole != null && current.size < whole.size &&
                current.contentEquals(whole.copyOf(current.size))
            if (!current.contentEquals(attempted) && (isStartOf(attempted) || isStartOf(kept))) {
                // Restore before replacing either recovery file. If this is interrupted too,
                // both prefixes still have the very same intact pair to recover from.
                check(readCurrent == null || current.contentEquals(readCurrent())) { "Note changed during recovery" }
                write(kept)
                check(readCurrent == null || kept.contentEquals(readCurrent())) { "Incomplete note recovery" }
                old = kept
            } else forget()
        }

        val before = old
        val content = update(before?.decodeToString()).toByteArray(Charsets.UTF_8)
        if (before != null) {
            keepDir.mkdirs()
            // Publish only complete local copies. Never truncate the last good one.
            fun stage(file: File, bytes: ByteArray) {
                val temp = File(keepDir, "${file.name}.tmp")
                temp.outputStream().use { it.write(bytes); it.fd.sync() }
                java.nio.file.Files.move(
                    temp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
            if (!keptOld.exists()) stage(keptOld, before)
            stage(keptNew, content)
        }
        check(readCurrent == null || before.contentEquals(readCurrent())) { "Note changed before writing" }
        try {
            write(content)
            check(readCurrent == null || content.contentEquals(readCurrent())) { "Incomplete note write" }
        } catch (e: Exception) {
            // Roll back only a prefix of our own attempted write. A different
            // document may have been edited externally while the provider was busy.
            if (before != null && runCatching {
                    val now = readCurrent?.invoke()
                    if (readCurrent != null && (now == null || now.size >= content.size ||
                            !now.contentEquals(content.copyOf(now.size)))) return@runCatching false
                    write(before)
                    readCurrent == null || before.contentEquals(readCurrent())
                }.getOrDefault(false)) forget()
            throw e
        }
        forget()
    }

    private const val KEEP_DIR = "daily-notes-kept"

    /** [name] inside [tree], which may be the picked folder or a folder inside it. */
    private fun findChild(context: Context, tree: Uri, name: String): Uri? {
        val folderId = if (DocumentsContract.isDocumentUri(context, tree)) DocumentsContract.getDocumentId(tree)
        else DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folderId)
        context.contentResolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
            }
        }
        return null
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
