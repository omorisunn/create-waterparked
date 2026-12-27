package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.PonderPalette.*
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.game.water.micro.MicroNetworkSolver
import net.omori_sunny.create_waterparked.network.MicroStatePayload.Visual

/** An isolated copy of the exhibit. No Level, capability, live machine or inventory is retained. */
private class Exhibit(val bench: Boolean) {
    val origin = if (bench) BlockPos(2,1,3) else BlockPos(1,1,2)
    val original = if (bench) ShowcaseCircuit.bench.mapIndexed { i,word -> MicroCoord.of(i,1,1) to word }.toMap()
        else ShowcaseCircuit.layout
    private val hosts = original.keys.groupBy { it.host }
    val cells = mutableMapOf<MicroCoord,MicroCell>()
    private var solver = MicroNetworkSolver(emptyMap())
    private var steps = 0L
    private var wheel = 0.0
    fun pos(k: MicroCoord) = origin.offset(k.bx,k.by,k.bz)
    fun p(x: Int,y: Int = 1,z: Int = 1) = Vec3.atLowerCornerOf(origin).add((x+.5)/3,(y+.5)/3,(z+.5)/3)
    fun reset() {
        cells.clear();original.forEach { (k,w) -> cells[k] = MicroCell(w) }
        steps = 0;wheel = 0.0
    }
    fun cell(x: Int,y: Int = 1,z: Int = 1) = cells.getValue(MicroCoord.of(x,y,z))
    fun replace(x: Int,word: Int?) {
        val k = MicroCoord.of(x,1,1)
        if (word == null) cells.remove(k) else cells[k] = MicroCell(word)
    }
    fun advance() {
        val inlet = cell(0)
        if (inlet.part == FLUID_PORT) inlet.water += minOf(25,1000-inlet.water)
        if (bench && cell(5).mode) cell(5).water = 0
        solver.step(steps++)
        if (!bench) wheel += cell(6,3,2).speed/500.0
    }
    fun draw(level: PonderLevel,layout: Boolean) {
        if (layout) solver = MicroNetworkSolver(cells)
        val now = AnimationTickHolder.getTicks(level).toLong()
        for (keys in hosts.values) {
            val be = level.getBlockEntity(pos(keys.first())) as? MicroWaterparkBlockEntity ?: continue
            val grid = if (layout) MicroGrid() else be.grid
            val links = if (layout) IntArray(27) else be.connections
            val tag = if (layout) CompoundTag() else null
            for (k in keys) {
                val c = cells[k] ?: continue
                val i = k.index
                val path = c.path.map { MicroPoint(it.x-3*k.bx,it.y-3*k.by,it.z-3*k.bz) }
                val v = Visual(c.water,c.flowMask,c.speed,c.phase,now-c.phase.duration+c.remaining,
                    c.part == BRASS_PUMP && c.rate > 0,c.open,path)
                if (tag != null) {
                    grid.put(i,c.word)
                    grid[i]!!.water = c.water
                    links[i] = c.connectionMask(k, cells::get)
                    tag.putIntArray("V$i",v.packed())
                } else {
                    val angle = if (c.part == SPLASH_WHEEL) wheel else steps*24.0
                    be.frames[i] = MicroWaterparkBlockEntity.Frame(v,now,angle,if (c.open) 0.0 else 90.0)
                }
            }
            if (tag != null) {
                tag.putLong("Clock",now);tag.putInt("MicroVersion",1);tag.putInt("Revision",be.revision+1)
                tag.putInt("Occupied",grid.occupied);tag.putIntArray("Parts",grid.parts());tag.putIntArray("Water",grid.water())
                tag.putIntArray("Aux",grid.aux());tag.putIntArray("Links",links)
                be.handleUpdateTag(tag,level.registryAccess())
            }
        }
    }
}

internal fun Story.micro() {
    val demo = Exhibit(lesson == M0 || lesson == M1)
    val wrench = AllItems.WRENCH.get()
    val lamp = BlockPos(3,2,1)
    fun update(action: Exhibit.() -> Unit) = at { demo.action();demo.draw(it,true) }
    fun run(ticks: Int,signal: Boolean = false) = animate(ticks) { s,t ->
        if (t % 2 == 0) {
            demo.advance();demo.draw(s.world,false)
            if (signal) {
                val lit = demo.cell(6,3,2).speed < -1200
                val old = s.world.getBlockState(lamp)
                if (old.`is`(Blocks.REDSTONE_LAMP) && old.getValue(BlockStateProperties.LIT) != lit)
                    s.world.setBlock(lamp,old.setValue(BlockStateProperties.LIT,lit),2)
            }
        }
    }
    fun grid() {
        val p = Vec3.atLowerCornerOf(demo.origin)
        for (i in 0..3) for (j in 0..3) {
            val u = i/3.0;val v = j/3.0
            line(p.add(u,v,0.0),p.add(u,v,1.0));line(p.add(u,0.0,v),p.add(u,1.0,v));line(p.add(0.0,u,v),p.add(1.0,u,v))
        }
    }
    val inlet = demo.p(0);val pump = demo.p(2);val joint = demo.p(3,3);val valve = demo.p(5,8)
    val shower = demo.p(6,7);val nozzle = demo.p(10,4);val bucket = demo.p(6,5)
    val rotor = demo.p(6,3,2);val lip = demo.p(6,1,3);val drain = demo.p(1,0,4)
    update {
        reset()
        when (lesson) {
            M0 -> { cells.clear();replace(2,COPPER_PIPE.word(E)) }
            M1 -> replace(5,FLUID_PORT.word(E))
            else -> { cell(0).water = 1000;cell(2).power = 15 }
        }
    }
    demo.original.keys.map(demo::pos).distinct().forEach { show(it) };waitFor(18)
    when (lesson) {
        M0 -> {
            beat(pump) { grid();focus(pump,GREEN,.33);click(pump,item(COPPER_PIPE.itemId)) }
            val next = demo.p(3);val glass = demo.p(4)
            beat(next) {
                update { replace(3,COPPER_PIPE.word(E)) };waitFor(18);click(next,wrench)
                update { cell(3).word = cell(3).word or (W.bit shl 11) };waitFor(28);update { replace(3,COPPER_PIPE.word(E)) }
            }
            beat(glass) {
                update { replace(4,GLASS_PIPE.word(N)) };focus(glass,RED,.33);waitFor(26);click(glass,wrench)
                update { replace(4,GLASS_PIPE.word(E));cell(4).water = 36 };line(pump,glass)
            }
            beat(next) { click(next,wrench,true);update { replace(3,null) };waitFor(32);update { replace(3,COPPER_PIPE.word(E)) };line(pump,glass,GREEN) }
        }
        M1 -> {
            val out = demo.p(5);val shaft = BlockPos(2,1,2)
            beat(inlet) { focus(inlet.add(0.0,.33,.33),RED,.31,24);waitFor(24);focus(inlet,GREEN,.33);show(BlockPos(0,1,3),BlockPos(1,1,3)) }
            beat(out) { click(out);update { replace(5,FLUID_PORT.word(E) or MicroPartDef.MODE) };show(BlockPos(4,1,3));line(inlet,out) }
            beat(pump) { click(pump);update { cell(2).manual = 200 };run(74) }
            beat(shaft.center()) { show(shaft);world.setKineticSpeed(util.select().position(shaft),48f);update { cell(2).manual = 0;cell(2).shaft = 6 };run(78);line(pump,out,GREEN) }
        }
        M2 -> {
            show(BlockPos(0,1,2))
            beat(joint) { line(joint,demo.p(3,8));line(demo.p(3,8),valve);line(joint,nozzle,GREEN);run(78) }
            beat(valve,106) {
                click(valve);update { cell(5,8).word = COPPER_VALVE.word(E) xor MicroPartDef.OPEN };run(32);waitFor(34)
                update { cell(5,8).word = COPPER_VALVE.word(E) };run(24);waitFor(26)
                scene.effects().indicateRedstone(BlockPos(2,3,2));update { cell(5,8).power = 15 };run(44);focus(nozzle)
            }
            beat(shower) {
                update { cell(5,8).power = 0 };run(30);waitFor(32);click(shower)
                update { cell(6,7).word = SHOWERHEAD.word(S) or MicroPartDef.SLANT };run(40);waitFor(42)
                update { cell(6,7).word = SHOWERHEAD.word(N) }
            }
            beat(nozzle) { line(demo.p(10,3),nozzle);click(nozzle,wrench);update { cell(10,4).word = FOUNTAIN_NOZZLE.word(W) };run(78) }
        }
        M3 -> {
            show(BlockPos(0,1,2));place(lamp,Blocks.REDSTONE_LAMP)
            beat(bucket,132) { focus(bucket,GREEN,.33);run(132,true) }
            beat(rotor,90) { line(bucket,rotor);run(90,true);focus(lamp.center(),GREEN) }
            beat(lip) { line(rotor,demo.p(6,1,2));line(demo.p(6,1,2),lip);run(78,true) }
            beat(lip) {
                update { cell(6,1,3).word = FLUME_SPILLWAY.word(E) };waitFor(18);click(lip,wrench)
                update { cell(6,1,3).word = FLUME_SPILLWAY.word(S) };line(lip,demo.p(6,0,4));run(60,true)
            }
            beat(drain) { line(drain,demo.p(0,0,4));line(demo.p(0,0,4),demo.p(0,0,1));line(demo.p(0,0,1),pump);run(78,true) }
        }
        else -> error(lesson)
    }
}
