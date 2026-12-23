package com.abn3li.telemusic.ui.library

import com.abn3li.telemusic.ui.theme.appFontFamily
import androidx.compose.runtime.ReadOnlyComposable
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.onFocusedBoundsChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// Centered alert, used for every confirmation/input dialog in the app.
internal val AlertColor: Color
    @Composable @ReadOnlyComposable get() = LocalPalette.current.alert
private val AlertHairline: Color
    @Composable @ReadOnlyComposable get() = LocalPalette.current.hairline

internal class AlertAction(
    val label: String,
    val bold: Boolean = false,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val loading: Boolean = false,
    /** What the choice does, a line each, under its name. */
    val detail: String? = null,
    val onClick: () -> Unit
)

/**
 * Title, optional message and [content] (text fields, notes), then the [actions]: side by side
 * when there are two, stacked otherwise - like UIAlertController.
 */
@Composable
internal fun AppAlert(
    title: String,
    onDismiss: () -> Unit,
    actions: List<AlertAction>,
    message: String? = null,
    width: Dp = 290.dp,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    // Drawn in the app's own window: a window of its own cost a stutter on every open and close.
    ContextMenuLayer(onDismissRequest = onDismiss, motion = AlertMotion) {
        AlertLayer(onDismiss) {
        Column(
            Modifier
                .width(width)
                .clip(RoundedCornerShape(14.dp))
                .background(AlertColor)
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(title, color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 22.sp)
                if (message != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(message, color = ink.copy(alpha = 0.85f), fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 17.sp)
                }
                if (content != null) {
                    Spacer(Modifier.height(16.dp))
                    content()
                }
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(AlertHairline))
            if (actions.size == 2) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    AlertButton(actions[0], Modifier.weight(1f))
                    Box(Modifier.width(0.5.dp).fillMaxHeight().background(AlertHairline))
                    AlertButton(actions[1], Modifier.weight(1f))
                }
            } else {
                actions.forEachIndexed { index, action ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(0.5.dp).background(AlertHairline))
                    AlertButton(action, Modifier.fillMaxWidth())
                }
            }
        }
        }
    }
}

private class AlertPlace {
    var card: LayoutCoordinates? = null
    var bounds = Rect.Zero
}

/**
 * Centres [card] between the system bars, like the alert window it replaces: a tap outside it
 * dismisses, and nothing under it takes touches. When the keyboard would cover the field being
 * typed in, the card moves up just enough to show it - never up under the status bar: a card
 * too tall for the room left above the keyboard scrolls inside instead.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlertLayer(onDismiss: () -> Unit, card: @Composable () -> Unit) {
    val leaving = LocalLayerLeaving.current
    val latestDismiss by rememberUpdatedState(onDismiss)
    val ime = WindowInsets.ime
    val bars = WindowInsets.systemBars
    val place = remember { AlertPlace() }
    var focused by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Layout(
        content = {
            Box(Modifier.onPlaced { place.card = it }.onFocusedBoundsChanged { focused = it }
                .verticalScroll(rememberScrollState())) { card() }
        },
        modifier = Modifier.fillMaxSize().then(
            if (leaving) Modifier
            else Modifier.pointerInput(Unit) {
                detectTapGestures { if (!place.bounds.contains(it)) latestDismiss() }
            }
        )
    ) { measurables, constraints ->
        val top = bars.getTop(this)
        val bottom = constraints.maxHeight - bars.getBottom(this)
        // The room between the status bar and the keyboard (or the navigation bar).
        val room = (minOf(bottom, constraints.maxHeight - ime.getBottom(this)) - top).coerceAtLeast(0)
        val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = room))
        layout(constraints.maxWidth, constraints.maxHeight) {
            var y = top + (bottom - top - placeable.height) / 2
            val field = focused
            val inCard = place.card
            if (field != null && inCard != null && field.isAttached && inCard.isAttached) {
                val fieldBottom = y + inCard.localBoundingBoxOf(field, clipBounds = false).bottom.roundToInt()
                val visible = constraints.maxHeight - ime.getBottom(this@Layout)
                if (fieldBottom > visible) y = maxOf(top, y - (fieldBottom - visible))
            }
            val x = (constraints.maxWidth - placeable.width) / 2
            place.bounds = Rect(x.toFloat(), y.toFloat(), (x + placeable.width).toFloat(), (y + placeable.height).toFloat())
            placeable.place(x, y)
        }
    }
}

@Composable
private fun AlertButton(action: AlertAction, modifier: Modifier) {
    val color = if (action.destructive) DestructiveRed else AppAccent
    if (action.detail != null) {
        Column(
            modifier
                .clickable(enabled = action.enabled && !LocalLayerLeaving.current, onClick = action.onClick)
                .padding(horizontal = 12.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(action.label, color = color, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(action.detail, color = ink.copy(alpha = 0.7f), fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
        }
        return
    }
    Box(
        modifier
            .height(46.dp)
            .clickable(enabled = action.enabled && !action.loading && !LocalLayerLeaving.current, onClick = action.onClick)
            .alpha(if (action.enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center
    ) {
        if (action.loading) {
            CalmSpinner(color = color, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        } else {
            Text(
                action.label,
                color = color,
                fontSize = 17.sp,
                fontWeight = if (action.bold) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}

/** Compact text field for inside an [AppAlert]. */
@Composable
internal fun AlertTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    isError: Boolean = false,
    /** A key or password: shown as dots, and the keyboard neither corrects nor learns it. */
    secret: Boolean = false,
    /** Text the keyboard shouldn't correct (a link, which may carry a key). */
    noCorrection: Boolean = secret
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(LocalPalette.current.field)
            .then(if (isError) Modifier.background(DestructiveRed.copy(alpha = 0.12f)) else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = ink.copy(alpha = 0.3f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = ink, fontSize = 15.sp, fontFamily = appFontFamily),
            cursorBrush = SolidColor(AppAccent),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (!secret) keyboardType else if (keyboardType == KeyboardType.Number) KeyboardType.NumberPassword else KeyboardType.Password,
                autoCorrectEnabled = !noCorrection
            ),
            visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation()
                else androidx.compose.ui.text.input.VisualTransformation.None,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** Small note under alert fields (errors, hints). */
@Composable
internal fun AlertNote(text: String, color: Color = ink.copy(alpha = 0.6f)) {
    Text(text, color = color, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
}
