package com.bsplan.app.io

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.bsplan.app.SCREEN_WIDTH
import com.bsplan.app.TAG
import com.bsplan.app.data.datastore.GlobalAppSettings
import com.bsplan.app.utils.Timing
import com.bsplan.app.utils.ensureNotMainThread
import android.util.Log
import com.bsplan.app.utils.TaggedLog
import java.io.File


private val log = TaggedLog("renderFromFile")

/**
 * Resolves a legacy `/booxdaydb/` path to `/bsplandb/` if the original file no longer exists
 * after upgrading from v1.0.79 or earlier.
 */
fun resolveLegacyDbPath(path: String): String {
    if (path.isEmpty() || !path.contains("/booxdaydb/")) return path
    if (File(path).exists()) return path
    val migrated = path.replace("/booxdaydb/", "/bsplandb/")
    return if (File(migrated).exists()) migrated else path
}

/**
 * Converts a URI to a Bitmap using the provided [context] and [uri].
 * Robust implementation that handles large images by downsampling.
 *
 * @param context The context used to access the content resolver.
 * @param uri The URI of the image to be converted to a Bitmap.
 * @return The Bitmap representation of the image, or null if conversion fails.
 */
fun uriToBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val resolvedUri = if (uri.scheme == "file" && uri.path?.contains("/booxdaydb/") == true) {
            val resolvedPath = resolveLegacyDbPath(uri.path!!)
            if (resolvedPath != uri.path) Uri.fromFile(File(resolvedPath)) else uri
        } else {
            uri
        }
        val resolver = context.contentResolver

        // 1. Decode bounds first to check size
        val options = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        val boundsStream = resolver.openInputStream(resolvedUri)
        if (boundsStream == null) {
            Log.e(TAG, "uriToBitmap: Failed to open stream for $resolvedUri")
            return null
        }
        // A bounds-only decode returns null even on success; dimensions are populated in options.
        boundsStream.use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, options)
        }

        if (options.outWidth <= 0 || options.outHeight <= 0) {
            Log.e(TAG, "uriToBitmap: Failed to decode bounds for $resolvedUri")
            return null
        }

        // 2. Calculate inSampleSize to avoid OOM
        // Max dimension: 2500px (enough for Note Air 3 C 2480px height)
        val maxDim = 2500
        options.inSampleSize = calculateInSampleSize(options, maxDim, maxDim)
        options.inJustDecodeBounds = false
        // Ensure the bitmap is mutable so we can draw on it later if needed
        options.inMutable = true
        // Prefer ARGB_8888 for quality
        options.inPreferredConfig = Bitmap.Config.ARGB_8888

        // 3. Decode actual bitmap
        val bitmap = resolver.openInputStream(resolvedUri)?.use { inputStream ->
            BitmapFactory.decodeStream(inputStream, null, options)
        }

        if (bitmap == null) {
            Log.e(TAG, "uriToBitmap: BitmapFactory returned null for $resolvedUri")
        }
        bitmap
    } catch (e: SecurityException) {
        Log.e(TAG, "SecurityException: ${e.message}", e)
        null
    } catch (e: Exception) {
        Log.e(TAG, "Unexpected error in uriToBitmap: ${e.message}", e)
        null
    }
}

/**
 * Calculate inSampleSize for scaling down images
 */
private fun calculateInSampleSize(options: BitmapFactory.Options, reqWidth: Int, reqHeight: Int): Int {
    val (height: Int, width: Int) = options.run { outHeight to outWidth }
    var inSampleSize = 1

    if (height > reqHeight || width > reqWidth) {
        val halfHeight: Int = height / 2
        val halfWidth: Int = width / 2

        while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
            inSampleSize *= 2
        }
    }
    return inSampleSize
}


fun loadBackgroundBitmap(filePath: String, pageNumber: Int, scale: Float): Bitmap? {
    if (filePath.isEmpty()) return null
    ensureNotMainThread("loadBackgroundBitmap")
    val resolvedPath = resolveLegacyDbPath(filePath)
    log.v("Reloading background, path: $resolvedPath, scale: $scale")
    val file = File(resolvedPath)
    if (!file.exists()) {
        log.v("getOrLoadBackground: File does not exist at path: $resolvedPath")
        return null
    }
    val timer = Timing("loadBackgroundBitmap")
    if (!resolvedPath.endsWith(".pdf", ignoreCase = true)) {
        try {
            timer.step("decode bitmap image")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = (SCREEN_WIDTH * scale.coerceIn(1f, 2f)).toInt().coerceAtLeast(1860)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    calculateInSampleSize(bounds, maxDim, maxDim * 2)
                } else 1
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val result = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            if (result == null)
                log.e("loadBackgroundBitmap: result is null, couldn't decode image, file name ends with ${resolvedPath.takeLast(4)}")
            timer.end("loaded background")
            return result
        } catch (e: Exception) {
            Log.e(TAG, "getOrLoadBackground: Error loading background - ${e.message}", e)
            return null
        }
    }
    val targetWidth = SCREEN_WIDTH * (scale.coerceAtMost(2f))
    timer.step("start android Pdf")
    val newBitmap: Bitmap? = renderPdfPageAndroid(file, pageNumber, targetWidth.toInt(), resolutionModifier = 1.2f)
    timer.end("loaded background")
    return newBitmap
}