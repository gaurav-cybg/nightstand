package com.mkasberg.nightstand.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import coil3.compose.rememberAsyncImagePainter
import com.mkasberg.nightstand.background.BackgroundChoice
import com.mkasberg.nightstand.background.DeviceFolderImages
import com.mkasberg.nightstand.background.UnsplashClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Painter for a bundled picture (kept as stub after removing local assets). */
@Composable
fun rememberBundledPainter(name: String): Painter =
    rememberAsyncImagePainter(model = "file:///android_asset/backgrounds/$name.jpg")

/**
 * Painter for the resolved background. For Unsplash, keeps showing the last successfully resolved
 * model while a new wallpaper loads so switching categories or swiping never flashes a black screen.
 */
@Composable
fun rememberBackgroundPainter(choice: BackgroundChoice?): Painter? {
    val context = LocalContext.current
    var lastUnsplashModel by remember { mutableStateOf<Any?>(null) }
    return when (choice) {
        null -> null
        is BackgroundChoice.Bundled -> rememberBundledPainter(choice.name)
        is BackgroundChoice.ForHoliday ->
            rememberAsyncImagePainter(model = "file:///android_asset/holidays/${choice.holiday.image}.jpg")
        is BackgroundChoice.DeviceFolder -> {
            val uri by produceState<Uri?>(null, choice) {
                value = withContext(Dispatchers.IO) { DeviceFolderImages.pick(context, choice.treeUri, choice.slot, choice.shift) }
            }
            uri?.let { rememberAsyncImagePainter(model = it) }
        }
        is BackgroundChoice.Unsplash -> {
            LaunchedEffect(choice) {
                val picked = withContext(Dispatchers.IO) {
                    UnsplashClient.pick(choice.accessKey, choice.query, choice.slot, choice.shift)
                }
                if (picked != null) lastUnsplashModel = picked
            }
            lastUnsplashModel?.let { rememberAsyncImagePainter(model = it) }
        }
    }
}
