package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour
import net.createmod.ponder.api.PonderPalette.*
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.ponder.PonderDoorSweepInstruction
import net.omori_sunny.create_waterparked.ponder.PonderSlideHelper

internal val entry = BlockPos(4,1,6)
internal val exit = BlockPos(10,1,6)
internal val bar = BlockPos(4,1,9)
internal fun Story.mount(pos: BlockPos, name: String, a: BlockPos, b: BlockPos, t: Float, port: Boolean = false) {
    val type = SlideAttachmentTypes.byId(id(name)) ?: return
    val axis = if (port) Direction.Axis.X else Direction.Axis.Z
    world.setBlock(pos,type.block.get().defaultBlockState().setValue(RotatedPillarBlock.AXIS,axis),false)
    world.modifyBlockEntity(pos,SlideAttachmentBlockEntity::class.java) { be ->
        // Created after template restoration, so it did not go through Ponder's restore hook.
        be.markVirtual()
        be.bind(SlideAttachmentEntry(type.id.toString(),a,b,type.site,t,270f))
    }
    if (name == "slide_extractor") world.modifyBlockEntityNBT(util.select().position(pos),SlideAttachmentBlockEntity::class.java) {
        it.putInt("PortOutput",Direction.EAST.ordinal)
    }
    show(pos)
}

internal fun Story.attachments() {
    if (lesson == A12) return slidePortals()
    val grab = lesson == A4
    val a = if (grab) entry else BlockPos(1,1,13)
    val b = if (grab) exit else BlockPos(13,1,1)
    val hub = if (grab) bar else BlockPos(7,1,7)
    val signal = hub.east()
    val wall = if (grab) Vec3(4.5,4.0,6.5) else Vec3(8.0,3.2,7.8)
    val mouth = Vec3(3.6,4.0,6.5)
    show(a);show(b)
    if (grab) show(BlockPos(1,1,5),BlockPos(3,3,7))
    val name = component.removeSuffix("_attachment")
    fun bind() = mount(hub,name,a,b,if (grab) 0f else .5f,name == "slide_injector" || name == "slide_extractor")
    fun data(edit: CompoundTag.() -> Unit) = world.modifyBlockEntity(hub,SlideAttachmentBlockEntity::class.java) { it.entry?.data?.edit() }
    fun lamp(on: Boolean) {
        world.setBlock(signal,Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT,on),false)
        if (on) scene.effects().indicateRedstone(hub)
    }
    fun readout(number: Int) {
        val link = hub.west()
        world.setBlock(link,AllBlocks.DISPLAY_LINK.get().defaultBlockState().setValue(BlockStateProperties.FACING,Direction.WEST),false)
        show(link)
        val p = link.center().add(0.0,.9,0.0)
        // Seven-segment overlay remains readable when particles are disabled.
        val strokes = listOf(0 to 1,1 to 3,3 to 5,4 to 5,2 to 4,0 to 2,2 to 3)
        number.toString().forEachIndexed { i,digit ->
            val mask = intArrayOf(63,6,91,79,102,109,125,7,127,111)[digit.digitToInt()]
            fun end(k: Int) = p.add(.65*i+.45*(k%2),-.45*(k/2),0.0)
            for ((j,stroke) in strokes.withIndex()) if (mask and (1 shl j) != 0) line(end(stroke.first),end(stroke.second),GREEN,72)
        }
    }
    if (lesson !in listOf(A0,A4)) bind()
    if (lesson == A1 || lesson == A3) {
        world.setBlock(hub.south(),AllBlocks.SHAFT.get().defaultBlockState().setValue(RotatedPillarBlock.AXIS,Direction.Axis.Z),false)
        show(hub.south());world.setKineticSpeed(util.select().fromTo(hub,hub.south()),32f)
    }
    waitFor(18)
    when (lesson) {
        A0 -> {
            beat(wall) { click(wall,item(component));focus(wall) }
            beat(hub.center()) { line(wall,hub.center());click(hub.center(),item(component));bind() }
            beat(wall) { line(hub.center(),wall,GREEN);scene.effects().indicateSuccess(hub) }
        }
        A1 -> {
            beat(hub.south().center()) { scene.addInstruction(PonderDoorSweepInstruction(hub,0f,.65f,0,40)) }
            world.setKineticSpeed(util.select().fromTo(hub,hub.south()),0f);waitFor(16)
            beat(wall) { world.setKineticSpeed(util.select().fromTo(hub,hub.south()),-32f);scene.addInstruction(PonderDoorSweepInstruction(hub,.65f,0f,0,36)) }
            beat(hub.center(),100) {
                overlay.showScrollInput(hub.center(),Direction.EAST,45)
                world.setKineticSpeed(util.select().fromTo(hub,hub.south()),32f)
                scene.addInstruction(PonderDoorSweepInstruction(hub,0f,1f,1,32));waitFor(34)
                scene.addInstruction(PonderDoorSweepInstruction(hub,1f,0f,2,30));waitFor(31)
                scene.addInstruction(PonderDoorSweepInstruction(hub,0f,1f,2,30))
            }
            beat(signal.center()) { readout(100) }
        }
        A2 -> {
            lamp(false);show(signal)
            beat(wall) { data { putFloat("DetectorDistL",1f);putFloat("DetectorDistR",1.5f) };line(wall.add(-1.0,0.0,.7),wall.add(1.0,0.0,-.7)) }
            val rider = rider(wall)
            beat(signal.center()) { ride(rider,a,b,.4,.5,24);lamp(true);data { putInt("DetectorCount",1) } }
            beat(signal.center(),143) {
                readout(1);ride(rider,a,b,.5,.84);waitFor(40);lamp(false);waitFor(35)
                ride(rider,a,b,.84,.37,58);waitFor(35);lamp(true);data { putInt("DetectorCount",2) };readout(2)
            }
            remove(rider);lamp(false)
        }
        A3 -> {
            val rider = rider(wall)
            beat(wall) { data { putFloat("AccelRate",4f) };ride(rider,a,b,.23,.8,66) }
            beat(hub.center()) { world.setKineticSpeed(util.select().fromTo(hub,hub.south()),-64f);data { putFloat("AccelRate",-8f) };ride(rider,a,b,.8,.23,34) }
            beat(wall) { data { putFloat("AccelDir",35f) };line(wall,wall.add(1.5,.8,-.5),GREEN);remove(rider) }
        }
        A5, A6, A7, A8, A9, A10 -> instrument(a, b, hub, wall)
        A11 -> refill(a, b, hub, wall)
        A4 -> {
            beat(wall) { click(wall,item("grab_bar_attachment"));bind();line(wall,hub.center());lamp(false);show(signal) }
            val player = rider(mouth.add(-1.2,0.0,0.0))
            beat(mouth) { move(player,mouth.add(-1.2,0.0,0.0),mouth,25);lamp(true);data { putInt("GrabBarGrabs",1) } }
            beat(mouth) { move(player,mouth,mouth.add(-1.2,0.0,0.0));lamp(false) }
            beat(mouth) { move(player,mouth.add(-1.2,0.0,0.0),mouth,16);data { putInt("GrabBarGrabs",2) };lamp(true);ride(player,a,b,ticks=35,delay=38,depth=1.0) }
            lamp(false);remove(player);beat(hub.center()) { readout(2) }
        }
        else -> error(lesson)
    }
}

internal fun Story.cargo() {
    val a = BlockPos(2,1,5);val b = BlockPos(12,1,5)
    val input = BlockPos(4,1,8);val output = BlockPos(9,1,8)
    val start = Vec3(4.5,4.0,5.5);val tap = Vec3(9.5,3.1,5.5)
    show(a);show(b);waitFor(14)
    fun supply(speed: Float?) = at { PonderSlideHelper.wet(it,speed) }
    fun incoming() { show(BlockPos(1,1,8),BlockPos(3,2,8)) }
    fun inject() = mount(input,"slide_injector",a,b,.2f,true)
    fun extract() = mount(output,"slide_extractor",a,b,.7f,true)
    if (lesson == L0) {
        beat(start) { click(start,item("slide_injector_attachment"));line(start,input.center());inject() }
        val load = stack(point(2,2,8),Items.IRON_INGOT,4)
        beat(input.center()) { incoming();move(load,point(2,2,8),input.center());focus(input.center(),RED) }
        beat(start) { supply(5f);move(load,input.center(),start,18);ride(load,a,b,.2,.46,30,20) }
        supply(null);waitFor(18)
        beat(point(7,3,5),110) { focus(point(7,3,5),RED);waitFor(28);supply(5f);ride(load,a,b,.46,1.0,42);remove(load,48) }
        beat(input.center()) { val boat = stack(input.center(),ModItems.INFLATABLE_BOAT_1X2);move(boat,input.center(),start,18);ride(boat,a,b,.2,.98,52,19) }
    } else {
        incoming();inject();supply(5f)
        beat(tap) { extract();show(BlockPos(10,1,8),BlockPos(12,1,8));line(tap,output.center());line(output.center(),point(12,1,8),GREEN) }
        val panel = output.center().add(0.0,0.0,.45)
        beat(panel) {
            overlay.showFilterSlotInput(panel,Direction.SOUTH,45);click(panel,Items.IRON_INGOT)
            world.modifyBlockEntity(output,SlideAttachmentBlockEntity::class.java) { it.getBehaviour(FilteringBehaviour.TYPE)?.setFilter(ItemStack(Items.IRON_INGOT)) }
        }
        beat(tap,116) {
            val copper = stack(start,Items.COPPER_INGOT);ride(copper,a,b,.2,1.0,50);remove(copper,52)
            val iron = stack(start,Items.IRON_INGOT,4);ride(iron,a,b,.2,.7,39,40);move(iron,tap,output.center(),18,80);remove(iron,100)
        }
        beat(output.center(),140) {
            val partial = stack(start,Items.IRON_INGOT,4);ride(partial,a,b,.2,.7,32);remove(partial,32)
            waitFor(33)
            val accepted = stack(tap,Items.IRON_INGOT,2);move(accepted,tap,output.center(),18);remove(accepted,20)
            val excess = stack(tap,Items.IRON_INGOT,2);ride(excess,a,b,.7,1.0,26);remove(excess,28)
            waitFor(32);focus(output.center(),RED,1.0,65)
            val bypass = stack(start,Items.IRON_INGOT,4);ride(bypass,a,b,.2,1.0,60);remove(bypass,62)
        }
        beat(output.center(),105) {
            val iron = stack(start,Items.IRON_INGOT,4);ride(iron,a,b,.2,.7,34);move(iron,tap,output.center(),18,35)
            move(iron,output.center(),point(12,1,8),31,54,.6);remove(iron,88);focus(point(12,1,8),GREEN)
        }
    }
}
