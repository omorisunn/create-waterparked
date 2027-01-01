package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.gallery.BrassSplashTargetBlock
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.BeachBallMotion
import net.omori_sunny.create_waterparked.content.parkwork.CannonJet
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes

internal class CannonScene(private val root: BlockPos, private val span: Int) {
    private val face = if (span == 0) Direction.EAST else Direction.SOUTH
    private val target = root.relative(face,CannonJet.high(span)).above(CannonJet.rise(span))
    private val button = Vec3.atBottomCenterOf(root).add(.0,if (span == 0) .8 else .4,.0)
    private val end = if (span == 0) 4 else 8
    private val base = Vec3.atBottomCenterOf(root).add(.0,-1.0/9,.0)

    fun pool(story: Story) = with(story) {
        for (i in 1..end) {
            val tile = root.relative(face,i).below()
            world.setBlock(tile,if (i == end) Blocks.GLASS.defaultBlockState() else Blocks.WATER.defaultBlockState(),false)
            show(tile)
        }
    }

    fun push(story: Story) = with(story) {
        val water = base.relative(face,CannonJet.low(span).toDouble())
        val start = water.add(.0,-BeachBallMotion.RADIUS,.0)
        val actor = world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL,level).apply {
                setPos(start)
                setNoGravity(true)
                isSilent = true
            }
        }
        focus(water,PonderPalette.GREEN,.83,28)
        waitFor(16)
        click(button)
        var pos = start
        var v = Vec3(.42*face.stepX,.08,.42*face.stepZ)
        val wall = end-.5-BeachBallMotion.RADIUS
        val path = Array(44) {
            v = BeachBallMotion.step(v,true,base.y-pos.y)
            pos = pos.add(v)
            val distance = (pos.x-base.x)*face.stepX+(pos.z-base.z)*face.stepZ
            if (distance > wall) {
                pos = pos.relative(face,wall-distance)
                v = v.multiply(-.72,1.0,-.72)
            }
            pos
        }
        animate(path.size) { scene,t ->
            scene.resolve(actor)?.ifPresent { it.setPos(path[t-1]); it.deltaMovement = Vec3.ZERO }
        }
        remove(actor,path.size+1)
    }

    fun raise(story: Story) = with(story) {
        val lever = root.north()
        place(lever,Blocks.REDSTONE_BLOCK)
        scene.effects().indicateRedstone(lever)
        val panel = BuiltInRegistries.BLOCK.get(id("brass_splash_target")).defaultBlockState()
            .setValue(HORIZONTAL_FACING,face.opposite)
        world.setBlock(target,panel,false)
        show(target)
        focus(Vec3.atCenterOf(target),PonderPalette.GREEN,1.05)
    }

    fun score(story: Story) = with(story) {
        click(button)
        animate(1,3) { scene,_ ->
            val state = scene.world.getBlockState(target)
            if (state.block is BrassSplashTargetBlock)
                scene.world.setBlock(target,state.setValue(BrassSplashTargetBlock.RING,3),2)
        }
        scene.effects().indicateSuccess(target)
        animate(1,11) { scene,_ ->
            val state = scene.world.getBlockState(target)
            if (state.block is BrassSplashTargetBlock)
                scene.world.setBlock(target,state.setValue(BrassSplashTargetBlock.RING,0),2)
        }
    }
}
