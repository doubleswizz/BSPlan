package com.bsplan.app.sleepscreen

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.os.Environment
import android.util.Log
import com.bsplan.app.data.db.DayPageRepository
import com.bsplan.app.data.db.PageRepository
import com.bsplan.app.ocr.source.MemoBitmapSource
import com.bsplan.app.today.DayDigest
import com.bsplan.app.today.DayDigestLoader
import com.bsplan.app.data.datastore.AppSettings
import com.onyx.android.sdk.api.device.screensaver.ScreenResourceManager
import com.onyx.android.sdk.api.device.screensaver.ScreenUtils
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Draws today's agenda and hands it to BOOX as the sleep screen.
 *
 * BOOX takes the image through the Onyx SDK (ScreenResourceManager.setScreensaver): its system app
 * (com.onyx) is told the file's path and its sleep screen (OnyxDaydreamService) shows it.
 *
 * The image goes straight into Pictures/. BOOX shows a sleep image from Pictures/<name>: a file
 * handed over from a subfolder gets copied into Pictures/ as BOOX's own file, which an app without
 * All Files Access cannot delete. Writing straight into Pictures/ keeps the file owned by BSPlan so
 * updates replace it cleanly and turning the setting off deletes it so BOOX restores its own image.
 * Legacy Pictures/BSPlan and Pictures/BooxDay folders are cleaned up where Android allows it.
 *
 * Every new image gets a unique filename and a SHA-256 receipt so cleanup only deletes BSPlan's own
 * images and never touches user photos.
 *
 * Nothing is drawn or handed over when the day looks the same as last time ([fingerprint]).
 */
object SleepScreenPublisher {
    private const val TAG = "SleepScreenPublisher"
    private const val PREFS = "sleep_agenda"
    private const val KEY_FINGERPRINT = "fingerprint"
    private const val KEY_DATE = "date"
    private const val KEY_FILE = "file"
    private const val KEY_OWNED_FILES = "owned_files"
    private const val NAME_PREFIX = "bsplan-today"
    /** The user's own image on its way back to BOOX ([handBack]). */
    private const val BACK_PREFIX = "bsplan-back"
    private const val LEGACY_NAME_PREFIX = "booxday-today"
    private const val LEGACY_BACK_PREFIX = "booxday-back"
    /** The fixed name builds before 24 Oct 2026 used. */
    private const val OLD_FIXED_NAME = "booxday-today.png"
    private val TODAY_FILE_PATTERN = Regex("^(?:$NAME_PREFIX|$LEGACY_NAME_PREFIX)-\\d{13}\\.png$")
    private val BACK_FILE_PATTERN = Regex("^(?:$BACK_PREFIX|$LEGACY_BACK_PREFIX)-\\d{13}\\.jpg$")

    private val mutex = Mutex()

    /** Pictures/: where BSPlan writes the image and BOOX shows it from without making an owned copy. */
    fun folder(): File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)

    /** Legacy subfolders used by older builds; cleaned up once empty. */
    private fun legacyFolders(): List<File> = listOf(File(folder(), "BSPlan"), File(folder(), "BooxDay"))

    /** The day the image on the sleep screen shows, or null when none was handed over. */
    fun shownDate(context: Context): String? = prefs(context).getString(KEY_DATE, null)

    /** When the sleep screen was last updated (or found up to date), or why the last try failed. */
    val lastWrite = com.bsplan.app.today.LastWrite(PREFS)

    /** Draws the agenda for now and hands it over when it changed. [force]: hand over even if unchanged. */
    suspend fun publish(context: Context, force: Boolean = false): Boolean = mutex.withLock {
        val app = context.applicationContext
        try {
            if (!SleepAgenda.isEnabled(app)) {
                Log.i(TAG, "Sleep screen publish skipped: disabled before render")
                return@withLock true
            }
            val nowMs = System.currentTimeMillis()
            val today = LocalDate.now()
            val (width, height, ppi) = panel(app)
            val sizeClass = SleepSizeClass.of(minOf(width, height), ppi)
            val loader = DayDigestLoader(app)
            val digest = loader.load(today, nextDays = if (sizeClass == SleepSizeClass.LARGE) 3 else 0)
            val choice = settings(app).sleepScreenContent
            val memo = if (sizeClass != SleepSizeClass.COMPACT && choice.memo) memoBitmap(app, loader, today) else null
            val fingerprint = fingerprint(digest, nowMs, sizeClass, memo, choice)
            if (!force && fingerprint == prefs(app).getString(KEY_FINGERPRINT, null)) {
                memo?.recycle()
                lastWrite.succeeded(app)  // still up to date
                return@withLock true
            }

            val bitmap = SleepAgendaRenderer(SleepAgendaStyle.forClass(sizeClass, ppi)).render(
                SleepAgendaRenderer.Input(
                    digest = digest, widthPx = width, heightPx = height, nowMs = nowMs,
                    use24Hour = settings(app).timeFormat == AppSettings.TimeFormat.TwentyFourHour,
                    memo = memo,
                    firstDayOfWeek = settings(app).firstDayOfWeek.dayOfWeek,
                    choice = choice,
                )
            )
            memo?.recycle()
            if (!SleepAgenda.isEnabled(app)) {
                bitmap.recycle()
                Log.i(TAG, "Sleep screen hand-off aborted: disabled while rendering")
                return@withLock true
            }
            val previous = prefs(app).getString(KEY_FILE, null) ?: OLD_FIXED_NAME
            val file = File(folder().apply { mkdirs() }, "$NAME_PREFIX-$nowMs-v2.png")
            val receipt = try {
                writeImage(file) { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        throw java.io.IOException("Failed to encode PNG for ${file.name}")
                    }
                }
            } finally {
                bitmap.recycle()
            }

            val accepted = ScreenResourceManager.setScreensaver(app, file.absolutePath, false)
            Log.i(TAG, "Sleep screen ${if (accepted) "set" else "refused"}: $today, ${sizeClass.name.lowercase()} ${width}x$height, ${file.name}")
            if (accepted) lastWrite.succeeded(app) else lastWrite.failed(app, "BOOX didn't take the image")
            if (accepted) {
                val owned = ownedFiles(app) + receipt
                prefs(app).edit()
                    .putString(KEY_FINGERPRINT, fingerprint)
                    .putString(KEY_DATE, today.toString())
                    .putString(KEY_FILE, file.name)
                    .putStringSet(KEY_OWNED_FILES, owned)
                    .apply()
                deleteImages(app, keep = setOf(file.name, previous))
            } else {
                file.delete()
            }
            accepted
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            Log.e(TAG, "Sleep screen not updated", t)
            lastWrite.failed(app, "the image couldn't be made")
            false
        }
    }

    /** The image as it would look now, for the Settings preview. Null when it can't be drawn. */
    suspend fun preview(context: Context): Bitmap? = try {
        val app = context.applicationContext
        val (width, height, ppi) = panel(app)
        val sizeClass = SleepSizeClass.of(minOf(width, height), ppi)
        val loader = DayDigestLoader(app)
        val today = LocalDate.now()
        val digest = loader.load(today, nextDays = if (sizeClass == SleepSizeClass.LARGE) 3 else 0)
        val choice = settings(app).sleepScreenContent
        val memo = if (sizeClass != SleepSizeClass.COMPACT && choice.memo) memoBitmap(app, loader, today) else null
        SleepAgendaRenderer(SleepAgendaStyle.forClass(sizeClass, ppi)).render(
            SleepAgendaRenderer.Input(
                digest = digest, widthPx = width, heightPx = height, nowMs = System.currentTimeMillis(),
                use24Hour = settings(app).timeFormat == AppSettings.TimeFormat.TwentyFourHour, memo = memo,
                firstDayOfWeek = settings(app).firstDayOfWeek.dayOfWeek,
                choice = choice,
            )
        ).also { memo?.recycle() }
    } catch (t: Throwable) {
        Log.e(TAG, "Preview not drawn", t)
        null
    }

    /**
     * The setting was turned off: the image files go, BSPlan's in Pictures/ and any legacy folders,
     * so the sleep screen no longer shows a day that is over.
     */
    fun withdraw(context: Context) {
        val app = context.applicationContext
        val owned = ownedFiles(app)
        prefs(app).edit().clear().apply()
        deleteImages(app, keep = emptySet(), extraOwned = owned)
        legacyFolders().forEach { dir ->
            runCatching { File(dir, "$NAME_PREFIX.tmp").delete() }
            runCatching { File(dir, "$LEGACY_NAME_PREFIX.tmp").delete() }
        }
    }

    /**
     * The setting went off and the user picked an image to go back to ([SleepBackImage]): BOOX gets it
     * under a new name (it ignores a name it already has). After a publish still running, so that
     * can't land on top. False when BOOX wouldn't take it.
     */
    suspend fun handBack(context: Context): Boolean = mutex.withLock {
        val app = context.applicationContext
        try {
            val target = File(folder().apply { mkdirs() }, "$BACK_PREFIX-${System.currentTimeMillis()}-v2.jpg")
            val receipt = writeImage(target) { out ->
                SleepBackImage.file(app).inputStream().use { it.copyTo(out) }
            }
            val accepted = ScreenResourceManager.setScreensaver(app, target.absolutePath, false)
            Log.i(TAG, "Own image ${if (accepted) "handed back" else "refused"}")
            if (accepted) {
                val owned = ownedFiles(app) + receipt
                prefs(app).edit().putStringSet(KEY_OWNED_FILES, owned).apply()
                deleteImages(app, keep = setOf(target.name))
            } else {
                target.delete()
            }
            accepted
        } catch (t: Throwable) {
            Log.e(TAG, "Own image not handed back", t)
            false
        }
    }

    /**
     * Deletes BSPlan's sleep images in Pictures/ and legacy subfolders except [keep].
     * New v2 files are verified against their recorded SHA-256 receipt before deletion so
     * a user file placed under the same name is never deleted.
     */
    private fun deleteImages(context: Context, keep: Set<String>, extraOwned: Set<String> = emptySet()) {
        val owned = ownedFiles(context) + extraOwned
        val stillPresent = mutableSetOf<String>()
        val receipts = owned.filter { '|' in it }.associateBy { it.substringBefore('|') }
        val primaryDir = folder()
        (listOf(primaryDir) + legacyFolders()).distinct().forEach { dir ->
            if (!dir.exists()) return@forEach
            runCatching {
                dir.listFiles { f -> f.name !in keep && (isOurImage(f.name, owned) || f.name in receipts) && f.isFile }
                    ?.forEach image@{
                        val receipt = receipts[it.name]
                        if (receipt != null) {
                            if (dir != primaryDir) return@image
                            val matches = runCatching { matchesReceipt(it, receipt) }.getOrElse { _ ->
                                stillPresent += it.name // retry an unreadable file on the next cleanup
                                return@image
                            }
                            if (!matches) return@image
                        }
                        if (!it.delete()) {
                            stillPresent += it.name
                            Log.w(TAG, "Could not delete ${it.absolutePath}")
                        }
                    }
            }.onFailure { Log.w(TAG, "Old sleep images not cleaned up in $dir: ${it.message}") }
        }
        legacyFolders().forEach { dir -> runCatching { dir.delete() } } // only removes when empty
        val remainingOwned = owned.filterTo(mutableSetOf()) {
            val name = it.substringBefore('|')
            name in keep || name in stillPresent
        }
        if (remainingOwned != owned || extraOwned.isNotEmpty()) {
            prefs(context).edit().putStringSet(KEY_OWNED_FILES, remainingOwned).apply()
        }
    }

    private fun ownedFiles(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_OWNED_FILES, emptySet())?.toSet() ?: emptySet()

    internal fun isOurImage(name: String, owned: Set<String> = emptySet()): Boolean =
        name in owned || name == OLD_FIXED_NAME || TODAY_FILE_PATTERN.matches(name) || BACK_FILE_PATTERN.matches(name)

    /** The panel's portrait size in pixels and its pixels per inch. */
    internal fun panel(context: Context): Triple<Int, Int, Int> {
        val size = runCatching { ScreenUtils.getScreenSize(context) }.getOrNull()
            ?: Resources.getSystem().displayMetrics.let { intArrayOf(it.widthPixels, it.heightPixels) }
        // Physical pixels per inch (BSPlan changes the app's density, not the panel's xdpi)
        val ppi = Resources.getSystem().displayMetrics.xdpi.toInt().takeIf { it in 150..500 } ?: 300
        return Triple(minOf(size[0], size[1]), maxOf(size[0], size[1]), ppi)
    }

    private suspend fun memoBitmap(context: Context, loader: DayDigestLoader, date: LocalDate): Bitmap? {
        val pageId = loader.memoPageId(date) ?: return null
        return MemoBitmapSource(context, DayPageRepository(context), PageRepository(context)).renderPage(date.toString(), pageId)
    }

    /**
     * What the image depends on: the day's content, which events are over or on (that changes
     * with the clock, not with the data), the size class, a sample of the memo page's pixels, and
     * what the user chose to show.
     */
    internal fun fingerprint(digest: DayDigest, nowMs: Long, sizeClass: SleepSizeClass, memo: Bitmap?, choice: SleepScreenContent): String {
        val timed = digest.events.filter { !it.allDay }
        val over = timed.count { (it.endMs ?: it.startMs) <= nowMs }
        val on = timed.filter { it.startMs <= nowMs && (it.endMs ?: it.startMs) > nowMs }.map { it.id }
        var memoHash = 0
        if (memo != null) {
            val stepX = maxOf(1, memo.width / 48)
            val stepY = maxOf(1, memo.height / 64)
            for (y in 0 until memo.height step stepY) for (x in 0 until memo.width step stepX) {
                memoHash = 31 * memoHash + memo.getPixel(x, y)
            }
        }
        return listOf(digest.hashCode(), over, on, sizeClass, memoHash, choice).joinToString("|")
    }

    /**
     * Saves the image under its own name from the first byte using CREATE_NEW and computes a
     * SHA-256 content receipt (`name|length|hex`). Without All Files Access Android allows only
     * image files in Pictures/ (no `.tmp` files).
     */
    internal fun writeImage(target: File, write: (OutputStream) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        // Fail without truncating or deleting a file already present under this name.
        val stream = Files.newOutputStream(target.toPath(), StandardOpenOption.CREATE_NEW)
        try {
            DigestOutputStream(stream, digest).use(write)
            return "${target.name}|${target.length()}|${digest.digest().toHex()}"
        } catch (t: Throwable) {
            runCatching { target.delete() }
            throw t
        }
    }

    // New v2 names deliberately do not match the legacy patterns. A replacement under
    // the same name belongs to the user, even when its size and timestamp match.
    internal fun matchesReceipt(file: File, receipt: String): Boolean {
        if (!receipt.startsWith("${file.name}|${file.length()}|")) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex() == receipt.substringAfterLast('|')
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun settings(context: Context): AppSettings = SleepAgenda.settings(context)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
