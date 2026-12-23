package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.playback.SignalPath
import java.util.Locale
import com.abn3li.telemusic.ui.theme.SmallIcons

private val Ok = Color(0xFF30D158)
private val Warn = Color(0xFFFFB800)
private val Neutral = Color.White.copy(alpha = 0.35f)

private enum class Step { OK, WARN, NEUTRAL }

private fun Step.color() = when (this) { Step.OK -> Ok; Step.WARN -> Warn; Step.NEUTRAL -> Neutral }

/**
 * Where the current song's sound goes, top to bottom. Green: passed on unchanged. Amber:
 * changed, or may be. Everything shown is read from playback, except Android's mixer, whose
 * actual rate apps can't see; that step only says it may resample.
 */
@Composable
internal fun SignalPathView(path: SignalPath?) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (path == null) {
            Text("Play a song to see its path.", color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp, modifier = Modifier.padding(vertical = 24.dp))
            return
        }
        val bitPerfectRoute = path.route != SignalPath.Route.MIXER
        val clean = bitPerfectRoute && path.exact != false
        val (badge, badgeStep) = when {
            path.exact == false -> "Not exact · something changed the sound" to Step.WARN
            bitPerfectRoute && path.lossless -> "Bit-perfect" to Step.OK
            bitPerfectRoute -> "Unchanged after decoding · lossy source" to Step.NEUTRAL
            path.equalizer != null -> "Changed by the equalizer" to Step.WARN
            path.songLevel != null -> "Changed by Volume Normalization" to Step.WARN
            path.mixerRateHz != null -> "Android may resample" to Step.WARN
            !path.lossless -> "Lossy source · normal path" to Step.NEUTRAL
            else -> "Android mixer" to Step.NEUTRAL
        }
        Text(
            badge, color = badgeStep.color().takeIf { badgeStep != Step.NEUTRAL } ?: Color.White.copy(alpha = 0.75f),
            fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(15.dp))
                .background((if (badgeStep == Step.NEUTRAL) Color.White else badgeStep.color()).copy(alpha = 0.13f))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        )
        Spacer(Modifier.height(16.dp))

        val routeStep = when {
            path.exact == false -> Step.WARN
            bitPerfectRoute -> Step.OK
            path.mixerRateHz != null -> Step.WARN
            else -> Step.NEUTRAL
        }
        val (routeIcon, routeDetail) = when (path.route) {
            SignalPath.Route.DIRECT -> SmallIcons.Bolt to "TeleMusic drives the DAC · no mixer"
            SignalPath.Route.EXCLUSIVE -> SmallIcons.Lock to "Output opened exclusively · no mixer"
            SignalPath.Route.ANDROID_BIT_PERFECT -> SmallIcons.Sliders to "Android passes it through unchanged"
            SignalPath.Route.MIXER -> SmallIcons.Sliders to "Shared with other apps"
        }
        val routeNote = when {
            path.exact == false -> "Volume, a narrower output or processing changed samples"
            bitPerfectRoute -> "Unchanged"
            path.mixerRateHz != null -> "May resample to ${String.format(Locale.US, "%.1f", path.mixerRateHz / 1000.0).removeSuffix(".0")} kHz"
            else -> null
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f)).padding(16.dp)
        ) {
            PathNode(SmallIcons.Note, "Source", path.source, path.sourceDetail, if (path.lossless) Step.OK else Step.NEUTRAL)
            PathNode(SmallIcons.Quality, "Decoded", path.decoded, null, if (clean) Step.OK else Step.NEUTRAL)
            if (path.equalizer != null) PathNode(SmallIcons.Sliders, "Equalizer", path.equalizer, null, Step.WARN, note = "Changes the sound")
            if (path.songLevel != null) PathNode(SmallIcons.EvenVolume, "Volume Normalization",
                String.format(Locale.US, "%+.1f dB", path.songLevel), null, Step.WARN, note = "Changes the volume")
            PathNode(routeIcon, "Path", path.route.label, routeDetail, routeStep, note = routeNote)
            PathNode(SmallIcons.Headphones, "Output", path.output, path.outputDetail, routeStep, last = true)
        }
    }
}

@Composable
private fun PathNode(
    icon: ImageVector, label: String, title: String, detail: String?, step: Step,
    note: String? = null, last: Boolean = false
) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(34.dp).fillMaxHeight()) {
            Box(
                Modifier.size(34.dp).clip(CircleShape)
                    .background(if (step == Step.NEUTRAL) Color.White.copy(alpha = 0.08f) else step.color().copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = step.color().takeIf { step != Step.NEUTRAL } ?: Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp))
            }
            if (!last) Box(Modifier.padding(vertical = 4.dp).width(2.dp).weight(1f).clip(CircleShape).background(step.color().copy(alpha = if (step == Step.NEUTRAL) 0.15f else 0.7f)))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, lineHeight = 15.sp)
            Text(title, color = Color.White, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
            if (!detail.isNullOrBlank()) Text(detail, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp, lineHeight = 17.sp)
            if (note != null) Text(note, color = if (step == Step.NEUTRAL) Color.White.copy(alpha = 0.6f) else step.color(),
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
        }
    }
}
