package net.omori_sunny.create_waterparked.parkwork

import net.omori_sunny.create_waterparked.content.parkwork.*
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.phys.AABB
import net.omori_sunny.create_waterparked.content.goggleCalls

object FlumeTest {
    private fun extensions() {
        for (spec in WorkSpec.all.filter { it.flume || it.kind == WorkKind.RETURN_DRAIN }) {
            val tank = WorkCycle(spec)
            val base = checkNotNull(tank.layout) { "${spec.id} needs an editable footprint" }
            check(base.capacity == spec.capacity && base.rate == 0)
            check(base.tiles.map { it.offset(0) }.toSet() == spec.cells.toSet())
            for (turn in 0..3) {
                val layout = base.oriented(turn)
                check(layout.tiles.map { it.offset(turn) }.toSet() == spec.cells.toSet())
                check(layout.mirror().mirror() == layout)
                check(!layout.joinedTo(SpillwayLayout(spec.size),Cell(spec.size.span,0,0),turn,turn,true))
                for (sign in listOf(-1,1)) {
                    val preview = layout.previewTiles(sign)
                    check(preview.sumOf { it.width * (it.z1-it.z0) } == 256*spec.size.span)
                    val newPixels = layout.added(sign)
                    check(preview.all { it.i*16+it.x0 in newPixels && it.i*16+it.x1-1 in newPixels })
                    if (spec.size == WorkSize.MEDIUM) continue
                    val wider = checkNotNull(layout.extend(sign))
                    check(wider.tiles.size-layout.tiles.size == layout.rows.count())
                    check(wider.tiles.all { wider.tileAt(it.offset(turn),turn) == it })
                    check(wider.cut(newPixels.last) == SpillwayLayout.Cut(layout,1))
                    check(wider.mirror() == layout.mirror().extend(-sign))
                    val face=Direction.Plane.HORIZONTAL.first { it.turn==turn }
                    val full=checkNotNull(wider.waterBox(face,0,wider.capacity))
                    val span=spec.size.span
                    val tag=CompoundTag()
                    wider.writeFootprint(tag)
                    val restored=WorkCycle(spec)
                    restored.layout=spec.readFootprint(tag,emptySet())
                    restored.restore(wider.capacity-1,0,0,0)
                    check(restored.layout==wider && restored.water==wider.capacity-1)
                    tag.putInt("Right",65)
                    check(spec.readFootprint(tag,emptySet())==null)
                    val side=if (sign<0) face.counterClockWise else face.clockWise
                    val edge=wider.basinBox(face).center
                    val inside=edge.relative(side,wider.width/32.0-.125)
                    check(wider.wall(face,inside,side.opposite)==side)
                    check(full.xsize == span-.25+(if (turn%2==0) 1 else 0))
                    check(full.zsize == span-.25+(if (turn%2==1) 1 else 0))
                    check((0..3).map { side -> wider.tiles.count { wider.onSide(it,side) } } ==
                        listOf(wider.columns.count(),wider.rows.count(),wider.columns.count(),wider.rows.count()))
                    var volume=0.0
                    for (t in wider.tiles) {
                        val c=t.offset(turn)
                        val shell=wider.basinShell(t,face,0)
                        check(shell.kind==spec.kind && shell.root==(c==Cell.ORIGIN))
                        for (a in shell.basinShape().toAabbs()) {
                            volume+=a.xsize*a.ysize*a.zsize
                            if (spec.flume) check(!full.intersects(a.move(c.x.toDouble(),0.0,c.z.toDouble())))
                        }
                    }
                    check(volume==span*(span+1)-full.xsize*full.zsize*(if (spec.flume) .75 else 1.0/16))
                    if (spec.flume) check(wider.bridge(sign) == null)
                    else if (spec.size == WorkSize.LARGE) {
                        val bridge = checkNotNull(layout.bridge(sign))
                        check(bridge.capacity-layout.capacity == spec.kind.baseCapacityMb)
                    }
                }
                val both=layout.waterBox(Direction.NORTH,3,1)!!
                check(both.xsize==spec.size.span.toDouble())
                check(layout.tiles.all { t -> layout.edges(t,3) and 3==0 })
            }
            for (sign in listOf(-1,1)) {
                if (spec.size == WorkSize.MEDIUM) {
                    check(base.extend(sign) == null && base.joinedTo(base,Cell(1,0,0),0,0,true))
                    val join=if (sign<0) 1 else 2
                    fun rim(joins: Int) = base.basinShell(base.tiles.single(),Direction.NORTH,joins)
                        .basinShape().toAabbs().any { it.contains(.5+sign*.45,.99,.5) }
                    check(!rim(join) && rim(0))
                    check(base.waterBox(Direction.NORTH,join,1)!!.xsize-base.waterBox(Direction.NORTH,0,1)!!.xsize==.125)
                    continue
                }
                val wider = checkNotNull(base.extend(sign))
                check(wider.width == base.width + 16 && wider.rows == base.rows)
                check(wider.capacity == spec.capacity + spec.kind.baseCapacityMb * spec.size.span)
                tank.layout = wider
                tank.restore(wider.capacity,0,0,0)
                check(tank.tick() == 0 && tank.water == wider.capacity)
                check(wider.cut(base.added(sign).first) == SpillwayLayout.Cut(base,1))
                check(wider.cut(8) == SpillwayLayout.Cut(null,2))
            }
        }
        check(SpillwayTransaction::class.java.goggleCalls("preview").any { it.name == "previewTiles" }) {
            "Ghost preview must use the same one-column plan as placement"
        }
        val refresh=SpillwayTransaction::class.java.goggleCalls("refresh").map { it.name }
        check("relative" in refresh && "refreshBasin" in refresh && "refresh" !in refresh) {
            "Removing a joined basin must immediately refresh the adjacent rim without recursion"
        }
        check(FlumeNetwork::class.java.goggleCalls("neighbours").any { it.name == "getTiles" }) {
            "Outlets must follow the extended footprint"
        }
        println("PASS: six basin footprints, both flanks, four rotations, clipped previews, collisions, cuts, NBT and routed outlets")
    }

    fun run() {
        extensions()
        val troughs = WorkSpec.all.filter { it.kind == WorkKind.FLUME }
        check(troughs.map { it.id } == listOf("flume_medium", "flume_large", "flume_jumbo"))
        for (spec in troughs) {
            val tank = WorkCycle(spec)
            check(spec.jets.isEmpty() && tank.capacity == 1000 * spec.size.span * spec.size.span)
            check(spec.cells.all(spec::hasConnection))
            check(tank.fill(tank.capacity, true) == tank.capacity)
            repeat(100) { check(tank.tick() == 0 && tank.water == tank.capacity) }
            val b = FlumeBasin(spec.size)
            val full = b.water(tank.water, tank.capacity)!!
            val shallow = b.water(1, tank.capacity)!!
            check(b.water(0, tank.capacity) == null && full.maxY > shallow.maxY)
            val n = spec.size.span
            check(spec.cells.size == n*n)
            var solidVolume = 0.0
            for (c in spec.cells) {
                val shape = b.shape(c)
                val body = AABB(.2, .25, .2, .8, 2.05, .8)
                check(shape.toAabbs().none { it.intersects(body) })
                check(shape.toAabbs().any { it.intersects(body.move(0.0,-.01,0.0)) })
                val feet = body.move(c.x.toDouble(),0.0,c.z.toDouble())
                check(shallow.intersects(feet) && !shallow.intersects(feet.move(0.0,.01,0.0)))
                check(full.intersects(feet.move(0.0,.5,0.0)) && !full.intersects(feet.move(0.0,.75,0.0)))
                for (box in shape.toAabbs()) check(!full.intersects(box.move(c.x.toDouble(),0.0,c.z.toDouble())))
                solidVolume += shape.toAabbs().sumOf { a -> a.xsize*a.ysize*a.zsize }
            }
            check(full.xsize == n-.25 && full.zsize == n-.25)
            check(solidVolume == n*n - (n-.25)*(n-.25)*.75)
            check(FlumeWater.canDive(full,.25) && !FlumeWater.canDive(shallow,.25))
        }
        check(FlumeWater.entryVelocity(-3.0) in -.3..0.0 && FlumeWater.entryVelocity(.2) == .2)
        check(FlumeWater.splashCount(3.0) > FlumeWater.splashCount(.1))
        val calls = FlumeWater::class.java.goggleCalls("touch").map { it.name }
        check(listOf("resetFallDistance", "clearFire", "setDeltaMovement", "splash").all { it in calls })
        val mixin = Class.forName("net.omori_sunny.create_waterparked.mixin.EntityFlumeWaterMixin",false,javaClass.classLoader)
        check(mixin.goggleCalls("waterparked\$flumeHeight").any { it.name == "put" })
        check(mixin.goggleCalls("waterparked\$beforeLanding").any { it.name == "touch" })
        check(mixin.goggleCalls("waterparked\$flumeSwim").any { it.name == "canStartSwimming" })
        check(FlumeWater::class.java.goggleCalls("splash").count { it.name == "sendParticles" } == 3)
        check(FlumeWater::class.java.goggleCalls("splash").any { it.name == "playSound" })
        check(FlumeNetwork.balance(1000,1000,0,4000) == 800)
        check(FlumeNetwork.balance(500,1000,2000,4000) == 0)
        check(FlumeNetwork.balance(1,1000,0,1000) == 0)
        println("PASS: 3 flume sizes, 14 hollow cells, wet/dry contact, swimming threshold, water hooks and splash layers")
    }

    @JvmStatic fun main(args: Array<String>) = run()
}
