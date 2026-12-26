package io.github.omegadestroyer.pairfree.wear

import android.content.ComponentName
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture

/**
 * The tile of the approved preview: brand, earbuds name, left, case and right
 * battery with orange bars, and one big button that cycles the noise mode on
 * the phone. State comes from the data layer the phone publishes; no polling.
 * Vertical rhythm is compact on purpose: on a real Watch6 Classic the hint
 * line sat half outside the round screen's lower chord and clipped.
 */
class SoninTileService : TileService() {

    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> {
        val future = SettableFuture.create<TileBuilders.Tile>()
        Wearable.getDataClient(this).dataItems
            .addOnSuccessListener { items ->
                var state = WearState()
                for (item in items) {
                    if (item.uri.path == WearLink.STATE_PATH) {
                        state = WearLink.read(DataMapItem.fromDataItem(item).dataMap)
                    }
                }
                items.release()
                future.set(tile(request, state))
            }
            .addOnFailureListener { future.set(tile(request, WearState())) }
        return future
    }

    override fun onTileResourcesRequest(
        request: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> =
        Futures.immediateFuture(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())

    private fun tile(request: RequestBuilders.TileRequest, state: WearState): TileBuilders.Tile {
        val deviceParameters = request.deviceConfiguration
        val noiseLabel = getString(
            when (state.noise) {
                "anc" -> R.string.anc_on
                "transparency" -> R.string.transparency
                "off" -> R.string.noise_off
                else -> R.string.tap_cycle_noise
            },
        )
        val clickable = ModifiersBuilders.Clickable.Builder()
            .setId("cycle")
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(packageName)
                            .setClassName(ComponentName(this, TileTapActivity::class.java).className)
                            .build(),
                    )
                    .build(),
            )
            .build()

        val batteries = LayoutElementBuilders.Row.Builder().apply {
            val parts = listOfNotNull(
                state.left.takeIf { it >= 0 }?.let { it to getString(R.string.left_short) },
                state.caseLevel.takeIf { it >= 0 }?.let { it to getString(R.string.case_label) },
                state.right.takeIf { it >= 0 }?.let { it to getString(R.string.right_short) },
                state.single.takeIf { it >= 0 }?.let { it to "" },
            )
            parts.forEachIndexed { index, (percent, label) ->
                if (index > 0) addContent(LayoutElementBuilders.Spacer.Builder().setWidth(dp(14f)).build())
                addContent(batteryColumn(percent, label))
            }
        }.build()

        val content = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                Text.Builder(this, "SONIN.")
                    .setTypography(Typography.TYPOGRAPHY_CAPTION1)
                    .setColor(argb(0xFFC8CDD6.toInt()))
                    .build(),
            )
            .addContent(spacer(2f))
            .addContent(
                Text.Builder(
                    this,
                    if (state.hasEarbuds) state.name else getString(R.string.no_earbuds),
                )
                    .setTypography(Typography.TYPOGRAPHY_TITLE3)
                    .setColor(argb(0xFFF2F3F5.toInt()))
                    .setMaxLines(1)
                    .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE)
                    .build(),
            )
            .apply {
                if (!state.hasEarbuds) {
                    // Never dress a stale data item as live earbuds: no name,
                    // battery, noise button or hint until the phone confirms.
                    addContent(spacer(6f))
                    addContent(
                        Text.Builder(this@SoninTileService, getString(R.string.open_phone))
                            .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                            .setMaxLines(1)
                            .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE)
                            .setColor(argb(0xFF767E8B.toInt()))
                            .build(),
                    )
                } else {
                    addContent(spacer(4f))
                    addContent(batteries)
                    addContent(spacer(6f))
                    addContent(
                        LayoutElementBuilders.Box.Builder()
                            .setModifiers(
                                ModifiersBuilders.Modifiers.Builder()
                                    .setClickable(clickable)
                                    .setBackground(
                                        ModifiersBuilders.Background.Builder()
                                            .setColor(argb(if (state.noise == "anc") ORANGE else 0xFF1C1F25.toInt()))
                                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(999f)).build())
                                            .build(),
                                    )
                                    .setPadding(
                                        ModifiersBuilders.Padding.Builder()
                                            .setStart(dp(16f)).setEnd(dp(16f)).setTop(dp(7f)).setBottom(dp(7f))
                                            .build(),
                                    )
                                    .build(),
                            )
                            .addContent(
                                Text.Builder(this@SoninTileService, noiseLabel)
                                    .setTypography(Typography.TYPOGRAPHY_BUTTON)
                                    .setColor(argb(if (state.noise == "anc") 0xFF1A1206.toInt() else 0xFFF2F3F5.toInt()))
                                    .build(),
                            )
                            .build(),
                    )
                    addContent(spacer(4f))
                    addContent(
                        Text.Builder(this@SoninTileService, getString(R.string.tap_cycle_noise))
                            .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                            .setMaxLines(1)
                            .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE)
                            .setColor(argb(0xFF767E8B.toInt()))
                            .build(),
                    )
                }
            }
            .build()

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            // Safety net behind SoninDataListenerService: after a minute the
            // system treats the tile as stale and re-requests it when shown,
            // instead of keeping the first drawing forever. This is not
            // polling; the listener above is what updates it on change.
            .setFreshnessIntervalMillis(FRESHNESS_MS)
            .setTileTimeline(
                androidx.wear.protolayout.TimelineBuilders.Timeline.Builder()
                    .addTimelineEntry(
                        androidx.wear.protolayout.TimelineBuilders.TimelineEntry.Builder()
                            .setLayout(
                                LayoutElementBuilders.Layout.Builder()
                                    .setRoot(
                                        PrimaryLayout.Builder(deviceParameters)
                                            .setContent(content)
                                            .build(),
                                    )
                                    .build(),
                            )
                            .build(),
                    )
                    .build(),
            )
            .build()
    }

    private fun batteryColumn(percent: Int, label: String): LayoutElementBuilders.LayoutElement {
        val barWidth = 34f * percent.coerceIn(0, 100) / 100f
        return LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(
                Text.Builder(this, "$percent%")
                    .setTypography(Typography.TYPOGRAPHY_TITLE2)
                    .setColor(argb(0xFFF2F3F5.toInt()))
                    .build(),
            )
            .addContent(
                Text.Builder(this, label.uppercase())
                    .setTypography(Typography.TYPOGRAPHY_CAPTION2)
                    .setColor(argb(0xFF9AA1AD.toInt()))
                    .build(),
            )
            .addContent(spacer(3f))
            .addContent(
                LayoutElementBuilders.Box.Builder()
                    .setWidth(dp(34f)).setHeight(dp(4f))
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder()
                            .setBackground(
                                ModifiersBuilders.Background.Builder()
                                    .setColor(argb(0xFF2B2F37.toInt()))
                                    .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(2f)).build())
                                    .build(),
                            )
                            .build(),
                    )
                    .addContent(
                        LayoutElementBuilders.Box.Builder()
                            .setWidth(dp(barWidth)).setHeight(dp(4f))
                            .setModifiers(
                                ModifiersBuilders.Modifiers.Builder()
                                    .setBackground(
                                        ModifiersBuilders.Background.Builder()
                                            .setColor(argb(ORANGE))
                                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(2f)).build())
                                            .build(),
                                    )
                                    .build(),
                            )
                            .build(),
                    )
                    .build(),
            )
            .build()
    }

    private fun spacer(height: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(height)).build()

    private companion object {
        const val RESOURCES_VERSION = "1"
        const val FRESHNESS_MS = 60_000L
        const val ORANGE = 0xFFFF7A1A.toInt()
    }
}
