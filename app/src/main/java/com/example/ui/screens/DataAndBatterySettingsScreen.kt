package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.EfficiencyPolicy
import com.example.data.LocalAppPrefs
import com.example.ui.components.WeAppOutlinedButton
import com.example.ui.components.WeSecondaryTopBar
import com.example.ui.theme.*

@Composable
fun DataAndBatterySettingsScreen(
    localPrefs: LocalAppPrefs,
    isOnWifi: Boolean,
    onToggleDataSaver: (Boolean) -> Unit,
    onToggleBatterySaver: (Boolean) -> Unit,
    onSwitchToAmoledDark: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val dataSaver = localPrefs.dataSaver
    val batterySaver = localPrefs.batterySaver
    val bothOn = EfficiencyPolicy.isCombinedUltraMode(dataSaver, batterySaver)
    val imageQuality = EfficiencyPolicy.imageQuality(dataSaver, batterySaver)
    val syncMode = EfficiencyPolicy.backgroundSyncMode(dataSaver, batterySaver)
    val canAutoPlay = EfficiencyPolicy.canAutoPlayReels(
        dataSaver = dataSaver,
        batterySaver = batterySaver,
        userAutoPlayPref = localPrefs.autoPlayVideos,
        isOnWifi = isOnWifi
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
    ) {
        WeSecondaryTopBar(title = "Data & Battery", onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Efficiency Status Card
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = if (bothOn) WeEmerald.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (bothOn) WeEmerald.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        if (bothOn) listOf(WeEmerald, WeCyan) else listOf(WePurple, WePink)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (bothOn) Icons.Filled.Eco else Icons.Filled.Speed,
                                contentDescription = "Efficiency Status",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    bothOn -> "Ultra Saver Active"
                                    dataSaver -> "Data Saver Active"
                                    batterySaver -> "Battery Saver Active"
                                    else -> "Balanced Mode"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = when {
                                    bothOn -> "Lowest quality • No auto-play • No background work"
                                    dataSaver -> "Low image quality • No auto-download • Wi-Fi play gated"
                                    batterySaver -> "Reduced animations • 30m sync cap • Low power playback"
                                    else -> if (isOnWifi) "On Wi-Fi • Reels auto-play enabled" else "On Mobile Data • Reels auto-play paused"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EfficiencyMetricChip(
                            label = "Network",
                            value = if (isOnWifi) "Wi-Fi" else "Mobile Data",
                            active = isOnWifi,
                            modifier = Modifier.weight(1f)
                        )
                        EfficiencyMetricChip(
                            label = "Quality",
                            value = imageQuality.name.lowercase().replaceFirstChar { it.uppercase() },
                            active = !dataSaver && !batterySaver,
                            modifier = Modifier.weight(1f)
                        )
                        EfficiencyMetricChip(
                            label = "Auto-Play",
                            value = if (canAutoPlay) "On (Wi-Fi)" else "Tap Only",
                            active = canAutoPlay,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Toggle 1: Data Saver
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, if (dataSaver) WePurple.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DataSaverOn,
                                contentDescription = "Data Saver",
                                tint = WePurple,
                                modifier = Modifier.size(28.dp)
                            )
                            Column {
                                Text(
                                    text = "Data Saver",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (dataSaver) {
                                        "ON • Low-quality images, no auto-play, no auto-download"
                                    } else {
                                        "OFF • WebP compression & Wi-Fi-only Reels active"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = dataSaver,
                            onCheckedChange = onToggleDataSaver,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_data_saver")
                        )
                    }

                    EfficiencyBullet(
                        icon = Icons.Outlined.PhotoSizeSelectSmall,
                        text = "Compresses photo uploads to max 800px / 200KB WebP & optimizes Cloudinary delivery."
                    )
                    EfficiencyBullet(
                        icon = Icons.Outlined.Movie,
                        text = "Compresses Reels to 720p low bitrate & caches feed images locally."
                    )
                    EfficiencyBullet(
                        icon = Icons.Outlined.Wifi,
                        text = "Never auto-plays Reels on mobile data; disables auto-download when ON."
                    )
                }
            }

            // Toggle 2: Battery Saver
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, if (batterySaver) WeEmerald.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BatterySaver,
                                contentDescription = "Battery Saver",
                                tint = WeEmerald,
                                modifier = Modifier.size(28.dp)
                            )
                            Column {
                                Text(
                                    text = "Battery Saver",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        bothOn -> "ON • Sync disabled (push only), lowest quality"
                                        batterySaver -> "ON • No auto-play, 30m sync limit, reduced motion"
                                        else -> "OFF • FCM push active, auto-pause on Camera & Reels"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = batterySaver,
                            onCheckedChange = onToggleBatterySaver,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("toggle_battery_saver")
                        )
                    }

                    EfficiencyBullet(
                        icon = Icons.Outlined.LocationOff,
                        text = "Zero background location tracking; Reels & CameraX pause immediately on exit."
                    )
                    EfficiencyBullet(
                        icon = Icons.Outlined.NotificationsActive,
                        text = "Uses FCM Push Notifications; limits background sync to 30m (off when both ON)."
                    )
                    EfficiencyBullet(
                        icon = Icons.Outlined.Animation,
                        text = "Reduces UI animations and supports AMOLED True Black (#000000) Dark Mode."
                    )

                    if (localPrefs.themeMode != "dark") {
                        WeAppOutlinedButton(
                            onClick = onSwitchToAmoledDark,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("enable_amoled_dark_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DarkMode,
                                contentDescription = null,
                                tint = WePurple,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Enable AMOLED True Black Dark Mode")
                        }
                    } else {
                        Surface(
                            color = WeEmerald.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "AMOLED Black Active",
                                    tint = WeEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "AMOLED True Black Dark Mode is active",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = WeEmerald,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Combined Rule Summary
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Background Sync Status: " + when (syncMode) {
                            com.example.data.BackgroundSyncMode.DISABLED -> "Disabled (Both savers ON — manual refresh or push only)"
                            com.example.data.BackgroundSyncMode.BATTERY_30_MIN -> "Limited to every 30 minutes (Battery Saver)"
                            com.example.data.BackgroundSyncMode.NORMAL -> "Push-driven active sync"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun EfficiencyMetricChip(
    label: String,
    value: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (active) WePurple.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun EfficiencyBullet(
    icon: ImageVector,
    text: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
