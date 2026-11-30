package com.bsplan.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun PagePreview(modifier: Modifier, pageId: String) {
    val context = LocalContext.current
    var imgBitmap by remember(pageId) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(pageId) {
        imgBitmap = withContext(Dispatchers.IO) {
            val imgFile = File(context.filesDir, "pages/previews/thumbs/$pageId")
            if (imgFile.exists()) BitmapFactory.decodeFile(imgFile.absolutePath) else null
        }
    }

    val bmp = imgBitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Image",
            contentScale = ContentScale.FillWidth,
            modifier = modifier.then(Modifier.background(Color.LightGray))
        )
    } else {
        Box(modifier = modifier.then(Modifier.background(Color.LightGray)))
    }
}