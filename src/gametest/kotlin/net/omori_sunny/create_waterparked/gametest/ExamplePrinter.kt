package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllDataComponents
import com.simibubi.create.AllItems
import com.simibubi.create.content.schematics.SchematicItem
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity
import com.simibubi.create.content.schematics.cannon.SchematicannonBlockEntity.State
import com.simibubi.create.foundation.utility.CreatePaths
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.entity.BarrelBlockEntity
import net.minecraft.world.level.block.Rotation
import java.nio.file.Files

/** Let Create read the distributed bytes through the same upload, transform
 * and material checklist path as a Survival print. Never touch user files. */
internal fun SchematicannonBlockEntity.loadExample(
    name: String, origin: BlockPos, mirror: Mirror = Mirror.NONE, turn: Rotation = Rotation.NONE, powder: Int = 1
) {
    val level = this.level as ServerLevel
    val root = Files.createDirectories(CreatePaths.UPLOADED_SCHEMATICS_DIR)
    val dir = Files.createTempDirectory(root, "pool-test-")
    val file = dir.resolve(name)
    try {
        val id = ResourceLocation.fromNamespaceAndPath("create_waterparked", "structure/$name")
        level.server.resourceManager.open(id).use { Files.copy(it, file) }
        val stack = SchematicItem.create(level, name, dir.fileName.toString())
        stack.set(AllDataComponents.SCHEMATIC_DEPLOYED, true)
        stack.set(AllDataComponents.SCHEMATIC_ANCHOR, origin)
        stack.set(AllDataComponents.SCHEMATIC_MIRROR, mirror)
        stack.set(AllDataComponents.SCHEMATIC_ROTATION, turn)
        inventory.setStackInSlot(0, stack)
        inventory.setStackInSlot(4, ItemStack(Items.GUNPOWDER,powder))
        state = State.RUNNING
        tick()
        check(printer.isLoaded && statusMsg == "ready") { statusMsg }
    } finally {
        Files.deleteIfExists(file)
        Files.delete(dir)
    }
}


/** Supply only the checklist amounts, with no creative crate. Advancing
 * just the printer and projectiles avoids racing an unfinished pipe run. */
internal fun GameTestHelper.printFromBarrels(
    name: String, origin: BlockPos, gun: BlockPos, items: Int,
    audit: (SchematicannonBlockEntity) -> Unit = {}
) {
    val stock = listOf(gun.west(),gun.north())
    val barrels = stock.map {
        check(level.setBlockAndUpdate(it,Blocks.BARREL.defaultBlockState()))
        level.getBlockEntity(it) as BarrelBlockEntity
    }
    check(level.setBlockAndUpdate(gun,AllBlocks.SCHEMATICANNON.defaultState))
    try {
        val cannon = level.getBlockEntity(gun) as SchematicannonBlockEntity
        val fuel = (items+cannon.shotsPerGunpowder-1)/cannon.shotsPerGunpowder
        cannon.loadExample(name,origin,powder = fuel)
        val bill = cannon.checklist.required
        check(!cannon.hasCreativeCrate && bill.values.sum() == items) {
            "$name expected $items items. The Schematicannon requested ${bill.values.sum()}: $bill"
        }
        audit(cannon)
        var slot = 0
        for ((part,count) in bill) {
            val stack = ItemStack(part,count)
            while (!stack.isEmpty) {
                val width = barrels.first().containerSize
                barrels[slot/width].setItem(slot%width,stack.split(stack.maxStackSize))
                slot++
            }
        }
        cannon.state = State.RUNNING
        var ticks = 0
        while (cannon.state != State.STOPPED || cannon.flyingBlocks.isNotEmpty()) {
            check(++ticks <= 20*items) { "$name stuck at ${cannon.statusMsg}" }
            cannon.tick()
            check(cannon.state != State.PAUSED) { "$name stopped at ${cannon.statusMsg}: ${cannon.missingItem}" }
        }
        check(barrels.all { it.isEmpty } && AllItems.EMPTY_SCHEMATIC.isIn(cannon.inventory.getStackInSlot(1))) {
            "$name printed with unpaid parts or leftover stock"
        }
    } finally {
        level.removeBlock(gun,false)
        stock.forEach { level.removeBlock(it,false) }
    }
}
