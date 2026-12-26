package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllFluids
import net.createmod.ponder.api.PonderPalette.*
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.BaseFlowingFluid
import net.neoforged.neoforge.fluids.FluidStack
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.game.flow.api.FluidCategory
import net.omori_sunny.create_waterparked.game.flow.api.SlideFluidSpec
import net.omori_sunny.create_waterparked.ponder.PonderSlideHelper
import kotlin.math.*

internal fun Story.ring(p: Vec3,r: Double,vertical: Boolean,ticks: Int = 42) {
    fun sample(i: Int): Vec3 {
        val a = PI*i/10
        return if (vertical) p.add(0.0,r*cos(a),r*sin(a)) else p.add(r*cos(a),0.0,r*sin(a))
    }
    for (i in 0..19) line(sample(i),sample(i+1),BLUE,ticks)
}

private fun potion(quick: Boolean): SlideFluidSpec {
    val fluid = FluidStack(AllFluids.POTION.getSource<BaseFlowingFluid>(),1)
    fluid.set(DataComponents.POTION_CONTENTS,PotionContents(if (quick) Potions.SWIFTNESS else Potions.SLOWNESS))
    return SlideFluidSpec(fluid,FluidCategory.POTION)
}

internal fun Story.fluids() {
    val bends = lesson in listOf(F3,F4)
    val a = if (bends) BlockPos(3,1,4) else entry
    val b = if (bends) BlockPos(9,1,8) else exit
    val c = BlockPos(12,1,13)
    val mouth = if (bends) Vec3(3.5,5.65,4.5) else Vec3(4.5,4.05,6.5)
    val rim = Vec3(9.6,5.0,6.4);val turn = Vec3(10.4,4.0,12.2)
    val pool = Vec3(15.5,2.05,13.5)
    fun wet(speed: Float?,spec: SlideFluidSpec? = null) = at { PonderSlideHelper.wet(it,speed,spec) }
    fun spray(p: Vec3,velocity: Vec3,duration: Int) = scene.effects().emitParticles(p,
        scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH,velocity),1.5f,duration)
    show(a);show(b)
    if (bends) show(c) else show(BlockPos(1,1,5),BlockPos(3,3,7))
    waitFor(18)
    when (lesson) {
        F0 -> {
            val start = Vec3(2.0,4.0,6.5);val edge = Vec3(3.9,4.0,7.85)
            val guest = rider(start)
            beat(mouth) { ring(mouth.add(0.0,1.05,0.0),1.2,true);line(start,mouth);move(guest,start,edge,45) }
            beat(edge) { focus(edge,RED);move(guest,edge,start,26);move(guest,start,mouth,32,28) }
            beat(mouth) { ride(guest,a,b,0.0,.56,58,depth=1.03) }
            val landing = Vec3(8.0,1.0,8.5)
            beat(point(8,4,6)) { click(point(8,4,6),sneak=true);move(guest,Vec3(7.85,3.4,6.5),landing,36,arc=.52);focus(landing) }
            beat(mouth) { mount(bar,"grab_bar",a,b,0f);line(bar.center(),mouth);focus(mouth) }
        }
        F1 -> {
            val pump = BlockPos(4,1,4);val anchor = a.center();val drive = util.select().fromTo(pump,pump.west())
            beat(anchor) { click(anchor,Items.WATER_BUCKET);wet(2f);scene.effects().indicateSuccess(a) }
            beat(pump.center()) { show(BlockPos(3,1,2),BlockPos(4,1,5));world.setKineticSpeed(drive,32f);wet(6f);line(point(4,1,2),anchor) }
            beat(anchor) { world.setKineticSpeed(drive,0f);click(anchor,Items.HONEY_BOTTLE);focus(anchor,RED) }
            beat(anchor) { click(anchor,Items.BUCKET,true);wet(null);val full = stack(anchor,Items.WATER_BUCKET);move(full,anchor,anchor.add(1.4,.8,0.0));remove(full,62) }
            beat(anchor) { click(anchor,Items.POTION);wet(4f,potion(true));waitFor(35);click(anchor,Items.POTION);focus(anchor,RED) }
        }
        F2 -> {
            val guest = rider(mouth)
            fun burn(enabled: Boolean) = world.modifyEntity(guest) { it.setSharedFlagOnFire(enabled) }
            burn(true);waitFor(18)
            beat(mouth) { wet(6f);ride(guest,a,b,ticks=38,depth=1.0);burn(false);spray(mouth,Vec3(0.0,.1,.05),10) }
            wet(null);waitFor(8)
            beat(mouth) {
                wet(2f,SlideFluidSpec(FluidStack(AllFluids.HONEY.getSource<BaseFlowingFluid>(),1),FluidCategory.HONEY,4000))
                ride(guest,a,b,ticks=76,depth=1.0);line(mouth,mouth.add(3.0,-.6,0.0),SLOW,38)
            }
            wet(null);waitFor(8)
            beat(mouth) { wet(3f,SlideFluidSpec(FluidStack(Fluids.LAVA,1),FluidCategory.LAVA,6000,1300,15));burn(true);focus(mouth,RED);ride(guest,a,b,ticks=60,depth=1.0) }
            burn(false);wet(null);waitFor(8)
            beat(mouth,112) { wet(5f,potion(true));ride(guest,a,b,ticks=25,depth=1.0);waitFor(34);wet(null);waitFor(5);wet(2f,potion(false));ride(guest,a,b,ticks=64,depth=1.0) }
            wet(null);waitFor(8)
            beat(mouth) {
                wet(4f);val hull = boat(mouth);ride(hull,a,b,ticks=66,depth=.98);ride(guest,a,b,ticks=66,depth=.46)
                focus(mouth,BLUE,.65);focus(mouth.add(0.0,1.25,0.0),GREEN,.65)
            }
        }
        F3 -> {
            beat(mouth) { wet(1f);waitFor(32);wet(4f);line(mouth.add(0.0,0.0,-.85),mouth.add(0.0,0.0,.85)) }
            beat(rim) { wet(10f);line(rim,rim.add(0.0,1.4,0.0),FAST);focus(rim) }
            beat(turn) { line(rim,point(9,5,8));line(point(9,5,8),turn);focus(turn) }
            beat(turn) {
                at { level ->
                    for ((pos,peer) in listOf(b to c,c to b)) {
                        val be = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: continue
                        val cfg = be.sectorConfigFor(peer).copyOf()
                        cfg.startAngle += 145f
                        be.setSectorConfig(peer,cfg)
                    }
                }
                wet(7f);spray(turn,Vec3(.02,-.24,.01),54);line(turn,turn.add(.25,-2.7,.15))
            }
        }
        F4 -> {
            wet(8f)
            val guest = rider(mouth)
            beat(mouth) {
                spray(mouth,Vec3(.07,.16,.04),9);ride(guest,a,b,ticks=60,depth=1.65)
                for (side in listOf(-1,1)) spray(mouth.add(1.8,-.18,.33*side),Vec3(.12,.05,.09*side),14)
            }
            beat(rim) { focus(rim);spray(rim,Vec3(.15,.12,-.1),30);ride(guest,b,c,ticks=52,depth=1.65);remove(guest,58) }
            beat(turn,154) {
                for (wide in listOf(false,true)) {
                    val hull = boat(mouth,wide);ride(hull,a,b,ticks=50,depth=1.55);ride(hull,b,c,ticks=30,delay=50,depth=1.55)
                    val w = if (wide) 1.15 else .55
                    for (side in listOf(-1,1)) {
                        val wake = mouth.add(0.0,0.0,w*side)
                        spray(wake,Vec3(-.09,.1,.075*side),24);line(wake,wake.add(2.0,-.4,.25*side),BLUE,34)
                    }
                    remove(hull,81);waitFor(82)
                }
            }
            val lip = Vec3(12.5,2.95,13.5)
            beat(pool) {
                line(lip,pool);show(BlockPos(13,1,9),BlockPos(18,1,17));waitFor(16)
                spray(lip,Vec3(.21,-.05,0.0),48);spray(pool,Vec3(0.0,.12,.05),18)
                ring(pool,.55,false,14);waitFor(12);ring(pool,1.1,false,20);waitFor(14);ring(pool,1.6,false,25)
            }
        }
        else -> error(lesson)
    }
}
