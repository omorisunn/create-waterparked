package net.omori_sunny.create_waterparked.content.micro

import net.omori_sunny.create_waterparked.content.micro.MicroFace.*
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*

/** One authoritative set of local micro coordinates shared by the in-game exhibit and JVM tests. */
object ShowcaseCircuit {
    val bench = listOf(FLUID_PORT.word(W),GLASS_PIPE.word(E),BRASS_PUMP.word(E),
        COPPER_PIPE.word(E),GLASS_PIPE.word(E),FLUID_PORT.word(E) or MicroPartDef.MODE)

    val layout: Map<MicroCoord,Int> = buildMap {
        fun add(x: Int, y: Int, z: Int, p: MicroPartDef = COPPER_PIPE, f: MicroFace = N) {
            check(put(MicroCoord.of(x,y,z),p.word(f)) == null) { "Duplicate showcase slot $x $y $z" }
        }
        add(0,1,1,FLUID_PORT,W); add(1,1,1); add(2,1,1,BRASS_PUMP,E)
        for (y in 1..8) if (y == 5) add(3,y,1,GLASS_PIPE,U) else add(3,y,1)
        add(4,8,1); add(5,8,1,COPPER_VALVE,E); add(6,8,1)
        add(6,7,1,SHOWERHEAD); add(6,5,1,TIPPING_BUCKET,S); add(6,3,2,SPLASH_WHEEL,S)
        for (x in 4..10) if (x == 8) add(x,3,1,GLASS_PIPE,E) else add(x,3,1)
        add(10,4,1,FOUNTAIN_NOZZLE,S)
        add(6,1,2,FLUME); add(6,1,3,FLUME_SPILLWAY,S); add(10,0,3,FLUME)
        for (x in 2..10) add(x,0,4,FLUME)
        add(6,0,5,FLUME); add(1,0,4,RETURN_DRAIN,W)
        for (z in 1..4) add(0,0,z)
        add(1,0,1)
    }
}
