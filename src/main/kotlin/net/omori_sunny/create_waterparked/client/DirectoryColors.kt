package net.omori_sunny.create_waterparked.client

import net.minecraft.core.component.DataComponents
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent
import net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardEntity
import net.omori_sunny.create_waterparked.content.pool.DirectoryEnamel
import net.omori_sunny.create_waterparked.content.registry.ModBlocks

internal object DirectoryColors {
    fun blocks(event: RegisterColorHandlersEvent.Block) {
        event.register({ _, view, pos, layer ->
            val board = if (view == null || pos == null) null else view.getBlockEntity(pos) as? BrassDirectoryBoardEntity
            DirectoryEnamel.tint(board?.enamel ?: DirectoryEnamel.DEFAULT, layer)
        }, ModBlocks.BRASS_DIRECTORY_BOARD.get())
    }

    fun items(event: RegisterColorHandlersEvent.Item) {
        event.register({ stack, layer ->
            DirectoryEnamel.tint(stack.getOrDefault(DataComponents.BASE_COLOR, DirectoryEnamel.DEFAULT), layer)
        }, ModBlocks.BRASS_DIRECTORY_BOARD.get())
    }
}
