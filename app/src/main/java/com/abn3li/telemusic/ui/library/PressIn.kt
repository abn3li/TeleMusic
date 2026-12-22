package com.abn3li.telemusic.ui.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A cover or a tile pressing in to [to] of its size under the finger, like the player's buttons.
 * Put before its clip and background, so all of it shrinks. A shelf holds many of these, so one
 * that isn't pressed has no layer of its own and composes nothing.
 */
internal fun Modifier.pressIn(interaction: InteractionSource, to: Float = 0.95f): Modifier = this then PressInElement(interaction, to)

private data class PressInElement(val interaction: InteractionSource, val to: Float) : ModifierNodeElement<PressInNode>() {
    override fun create() = PressInNode(interaction, to)
    override fun update(node: PressInNode) = node.follow(interaction, to)
}

private class PressInNode(private var interaction: InteractionSource, private var to: Float) : Modifier.Node(), LayoutModifierNode {
    private val scale = Animatable(1f)
    private var layered by mutableStateOf(false)
    private var following: Job? = null
    private var moving: Job? = null

    override fun onAttach() = start()

    override fun onDetach() { layered = false }

    // A row used again for another card starts at rest, even if the last one left mid-press.
    override fun onReset() { layered = false }

    fun follow(interaction: InteractionSource, to: Float) {
        this.to = to
        if (this.interaction === interaction) return
        this.interaction = interaction
        if (isAttached) start()
    }

    private fun start() {
        following?.cancel()
        following = coroutineScope.launch {
            interaction.interactions.collect { change ->
                when (change) {
                    is PressInteraction.Press -> {
                        moving?.cancel()
                        moving = coroutineScope.launch {
                            if (!layered) scale.snapTo(1f)
                            layered = true
                            scale.animateTo(to, tween(110))
                        }
                    }
                    // A quick tap still presses all the way in before it comes back.
                    is PressInteraction.Release -> back(after = moving)
                    // The finger went on to scroll.
                    is PressInteraction.Cancel -> { moving?.cancel(); back(after = null) }
                }
            }
        }
    }

    private fun back(after: Job?) {
        moving = coroutineScope.launch {
            after?.join()
            scale.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 500f))
            layered = false
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            if (layered) placeable.placeWithLayer(0, 0) { scaleX = scale.value; scaleY = scale.value }
            else placeable.place(0, 0)
        }
    }
}
