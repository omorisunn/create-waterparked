package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.refill.RefillSize
import net.omori_sunny.create_waterparked.content.attachment.refill.RefillStation
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.registry.ModParticles

internal fun Story.refill(a: BlockPos, b: BlockPos, hub: BlockPos, wall: Vec3) {
    val size = checkNotNull(RefillSize.byId(component.removeSuffix("_attachment")))
    val pipe = hub.east()
    val pump = pipe.east()
    val tank = pump.east()
    fun amount(value: Int) = world.modifyBlockEntity(hub,SlideAttachmentBlockEntity::class.java) {
        it.entry?.data?.putInt(RefillStation.WATER_KEY,value)
    }
    fun pass(shower: Boolean) {
        val person = rider(wall,if (shower) null else ModItems.BRASS_WATER_BLASTER)
        val from = if (shower) .79 else .21
        ride(person,a,b,from,1-from,60)
        if (shower) animate(27) { s,t ->
            if (t%3==0) s.resolve(person)?.ifPresent {
                s.world.addParticle(ParticleTypes.SMALL_FLAME,it.x,it.y+.7,it.z,.0,.022,.0)
            }
        }
        animate(1,29) { s,_ ->
            val ctx = SlideAttachmentGeometry.resolve(s.world,a,b,.5f,270f,hub)?.context ?: return@animate
            val nozzle = ctx.position.subtract(ctx.radialOut.scale(size.inset(ctx)))
            s.resolve(person)?.ifPresent { rider ->
                val end = rider.boundingBox.center
                for (i in 0 until size.outlets) {
                    val start = nozzle.add(ctx.tangent.scale(size.outlet(i)))
                    val ray = end.subtract(start)
                    s.world.addParticle(ModParticles.BLASTER_HIT,start.x,start.y,start.z,ray.x,ray.y,ray.z)
                }
                if (rider is LivingEntity && !shower)
                    rider.offhandItem.set(ModDataComponents.BLASTER_WATER,size.quota)
            }
        }
        waitFor(30)
        amount(size.capacity - size.quota - if (shower) size.rinseCost else 0)
        focus(wall,PonderPalette.BLUE,.52,24)
        remove(person,35)
    }
    beat {
        place(tank,AllBlocks.FLUID_TANK.get())
        world.setBlock(pipe,AllBlocks.FLUID_PIPE.get().getAxisState(Direction.Axis.X),false)
        world.setBlock(pump,AllBlocks.MECHANICAL_PUMP.get().defaultBlockState()
            .setValue(BlockStateProperties.FACING,Direction.WEST),false)
        show(pipe)
        show(pump)
        world.setKineticSpeed(util.select().position(pump),64f)
        line(tank.center(),hub.center())
        waitFor(30)
        amount(size.capacity)
        scene.effects().indicateSuccess(hub)
        world.setKineticSpeed(util.select().position(pump),0f)
    }
    beat { pass(false) }
    beat {
        click(hub.center())
        waitFor(18)
        pass(true)
    }
    val comparator = hub.west()
    beat {
        world.setBlock(comparator,Blocks.COMPARATOR.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.EAST)
            .setValue(BlockStateProperties.POWERED,true),false)
        show(comparator)
        place(hub.south(),Blocks.REDSTONE_BLOCK)
        scene.effects().indicateRedstone(comparator)
        val visitor = rider(wall,ModItems.BRASS_WATER_BLASTER)
        ride(visitor,a,b,.2,.8,60)
        remove(visitor,66)
    }
}
