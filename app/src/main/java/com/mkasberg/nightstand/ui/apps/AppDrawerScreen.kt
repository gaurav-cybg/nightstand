package com.mkasberg.nightstand.ui.apps

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mkasberg.nightstand.apps.AppListRepository
import com.mkasberg.nightstand.ui.components.NsButton
import com.mkasberg.nightstand.ui.components.NsIcon
import com.mkasberg.nightstand.ui.components.NsText
import com.mkasberg.nightstand.ui.theme.NsInk
import com.mkasberg.nightstand.ui.theme.NsMuted
import com.mkasberg.nightstand.ui.theme.NsSurface
import com.mkasberg.nightstand.ui.theme.pd

/**
 * Lightweight in-app launcher drawer showing cached launchable apps immediately with a manual
 * refresh button (no polling or loading flash on open) and a quick Clear RAM action.
 */
@Composable
fun AppDrawerScreen(
    appListRepository: AppListRepository,
    onBack: () -> Unit,
    onClearRam: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val apps by appListRepository.apps.collectAsStateWithLifecycle()
    val isRefreshing by appListRepository.isRefreshing.collectAsStateWithLifecycle()
    val hasLoaded by appListRepository.hasLoaded.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 26.pd, vertical = 18.pd),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            NsText("Apps", size = 24.0, weight = FontWeight.SemiBold, color = NsInk)
            Row(horizontalArrangement = Arrangement.spacedBy(8.pd), verticalAlignment = Alignment.CenterVertically) {
                NsButton(
                    text = if (isRefreshing) "Refreshing…" else "Refresh",
                    onClick = { appListRepository.refresh() },
                    primary = false,
                    icon = NsIcon.REFRESH,
                )
                NsButton(
                    text = "Clear RAM",
                    onClick = onClearRam,
                    primary = false,
                    icon = NsIcon.CLEAN,
                )
                NsButton("Back to clock", onClick = onBack, primary = false)
            }
        }
        Spacer(Modifier.height(14.pd))
        when {
            apps.isEmpty() && hasLoaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                NsText("No apps found. Tap Refresh to check again.", size = 16.0, color = NsMuted)
            }
            apps.isEmpty() -> Box(Modifier.fillMaxSize())
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 112.dp),
                contentPadding = PaddingValues(bottom = 16.pd),
                horizontalArrangement = Arrangement.spacedBy(14.pd),
                verticalArrangement = Arrangement.spacedBy(14.pd),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(apps, key = { "${it.packageName}/${it.activityName}" }) { app ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.pd))
                            .background(NsSurface)
                            .clickable {
                                val launch = Intent(Intent.ACTION_MAIN)
                                    .addCategory(Intent.CATEGORY_LAUNCHER)
                                    .setClassName(app.packageName, app.activityName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                                try {
                                    context.startActivity(launch)
                                } catch (_: ActivityNotFoundException) {
                                    // App may have just been disabled or removed; user can tap Refresh.
                                }
                            }
                            .padding(horizontal = 10.pd, vertical = 14.pd),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (app.icon != null) {
                            Image(
                                bitmap = app.icon,
                                contentDescription = app.label,
                                modifier = Modifier.size(52.dp),
                            )
                        } else {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color.DarkGray))
                        }
                        Spacer(Modifier.height(8.pd))
                        NsText(
                            text = app.label,
                            size = 13.0,
                            color = NsInk,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}
