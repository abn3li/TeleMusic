package com.abn3li.telemusic.ui.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.abn3li.telemusic.R

/** The icons TeleMusic can show on the home screen. Each is a launcher entry in the manifest
 * ([alias]); only the chosen one is turned on. */
internal enum class AppIcon(val label: String, val note: String, val alias: String,
    @DrawableRes val background: Int, @DrawableRes val foreground: Int) {
    ORIGINAL("Original", "The icon TeleMusic has now", ".MainActivity", R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground),
    GLOW("Glow", "Pink glow at the bottom", ".IconGlow", R.drawable.ic_icon_glow_bg, R.drawable.ic_icon_glow_fg),
    CLASSIC("Classic", "Plain black", ".IconClassic", R.drawable.ic_icon_classic_bg, R.drawable.ic_icon_classic_fg),
    LIGHT("Light", "White and pink", ".IconLight", R.drawable.ic_icon_light_bg, R.drawable.ic_icon_light_fg),
    NEON("Neon", "Glowing outline", ".IconNeon", R.drawable.ic_icon_neon_bg, R.drawable.ic_icon_neon_fg),
    MIDNIGHT("Midnight", "Deep blue", ".IconMidnight", R.drawable.ic_icon_midnight_bg, R.drawable.ic_icon_midnight_fg),
    SUNSET("Sunset", "Orange to pink", ".IconSunset", R.drawable.ic_icon_sunset_bg, R.drawable.ic_icon_sunset_fg),
    SILVER("Silver", "Black and silver", ".IconSilver", R.drawable.ic_icon_silver_bg, R.drawable.ic_icon_silver_fg);
}

internal object AppIcons {
    private fun component(context: Context, icon: AppIcon) = ComponentName(context.packageName, "com.abn3li.telemusic" + icon.alias)

    /** The icon on the home screen now: the one turned on, else the manifest's default (Original). */
    fun current(context: Context): AppIcon {
        val pm = context.packageManager
        return AppIcon.entries.firstOrNull {
            pm.getComponentEnabledSetting(component(context, it)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } ?: AppIcon.ORIGINAL
    }

    /** Turns [icon]'s entry on first, then the others off, so the app always has one. The app keeps running. */
    fun set(context: Context, icon: AppIcon) {
        val pm = context.packageManager
        pm.setComponentEnabledSetting(component(context, icon), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        AppIcon.entries.filter { it != icon }.forEach {
            pm.setComponentEnabledSetting(component(context, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}

/** An app icon as the launcher draws it: its two layers, the middle 72 of 108 dp shown, rounded. */
@Composable
internal fun AppIconImage(icon: AppIcon, size: Dp, outlined: Boolean = false) {
    val shape = RoundedCornerShape(size * 0.225f)
    Box(
        Modifier.size(size).clip(shape)
            .then(if (outlined) Modifier.border(0.5.dp, Color.Black.copy(alpha = 0.12f), shape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        val layer = size * 1.5f
        Image(painterResource(icon.background), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.requiredSize(layer))
        Image(painterResource(icon.foreground), contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.requiredSize(layer))
    }
}
