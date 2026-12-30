package com.mkasberg.nightstand.apps

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LaunchableApp(
    val label: String,
    val packageName: String,
    val activityName: String,
    val icon: ImageBitmap?,
)

/**
 * Preloads and caches launchable apps in memory so opening the app drawer is instant.
 * Never polls for package changes; apps are fetched once at startup and updated only when
 * the user taps Refresh.
 */
class AppListRepository(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val loader: () -> List<LaunchableApp>,
) {
    private val _apps = MutableStateFlow<List<LaunchableApp>>(emptyList())
    val apps: StateFlow<List<LaunchableApp>> = _apps.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _hasLoaded = MutableStateFlow(false)
    val hasLoaded: StateFlow<Boolean> = _hasLoaded.asStateFlow()

    private var loadJob: Job? = null

    /** Fetches the app list once if it has not been loaded yet. */
    fun preload() {
        if (_hasLoaded.value || loadJob?.isActive == true) return
        startLoad()
    }

    /** Manually refreshes the cached app list while keeping the existing list visible. */
    fun refresh() {
        if (loadJob?.isActive == true) return
        startLoad()
    }

    private fun startLoad() {
        _isRefreshing.value = true
        loadJob = scope.launch {
            try {
                val loaded = withContext(ioDispatcher) { loader() }
                _apps.value = loaded
                _hasLoaded.value = true
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    companion object {
        fun forContext(context: Context, scope: CoroutineScope): AppListRepository =
            AppListRepository(scope = scope) { loadLaunchableApps(context) }

        private fun loadLaunchableApps(context: Context): List<LaunchableApp> {
            val pm = context.packageManager
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            return pm.queryIntentActivities(query, 0)
                .filter { it.activityInfo.packageName != context.packageName }
                .map { info ->
                    val label = info.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                        ?: info.activityInfo.packageName
                    val icon = runCatching { drawableToBitmap(info.loadIcon(pm), 96).asImageBitmap() }.getOrNull()
                    LaunchableApp(
                        label = label,
                        packageName = info.activityInfo.packageName,
                        activityName = info.activityInfo.name,
                        icon = icon,
                    )
                }
                .distinctBy { it.packageName to it.activityName }
                .sortedBy { it.label.lowercase() }
        }

        private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            drawable.setBounds(0, 0, sizePx, sizePx)
            drawable.draw(canvas)
            return bmp
        }
    }
}
