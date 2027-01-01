package net.omori_sunny.create_waterparked.content.court

import net.omori_sunny.create_waterparked.content.pool.ConnectingPanelBlock

/** A single row can be jumped. Stack panels to form a backstop. */
internal class BeachNetBlock(properties: Properties) : ConnectingPanelBlock(properties, 1.5f) {
    override fun codec() = CODEC

    companion object {
        private val CODEC = simpleCodec(::BeachNetBlock)
    }
}
