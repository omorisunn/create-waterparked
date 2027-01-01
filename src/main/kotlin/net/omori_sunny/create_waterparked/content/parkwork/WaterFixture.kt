package net.omori_sunny.create_waterparked.content.parkwork

import kotlin.math.sqrt

/** Shared outlet rules for the free-standing and grid-mounted versions.
 * A turn is clockwise from the arrow on the body. The rotor follows world
 * time so rows of sprinklers remain in step across a save or a dry interval. */
enum class WaterFixture(val catches: Boolean = false, val redstone: Boolean = false) {
    BRIDGE_SPOUT(catches = true),
    SWITCH_SPOUT(catches = true, redstone = true),
    PULSE_GEYSER,
    INDEX_SPRINKLER,
    RAFT_ARCH(redstone = true),
    DRENCH_TANK,
    ROCKING_TROUGH(catches = true),
    TIMED_CURTAIN(redstone = true),
    SURF_PAD,
    SPRAY_RING(redstone = true),
    DIVING_PLATFORM,
    BALL_SPOUT,
    LIFT_PLATFORM,
    WHIRLPOOL_JET(redstone = true),
    WAVE_MAKER(catches = true, redstone = true),
    POLO_GOAL,
    SWEEPER_JET(redstone = true),
    WATER_CANNON(redstone = true),
    BUBBLE_LIFT(redstone = true),
    MOORING_JET(redstone = true);

    val model = name.lowercase()
    val overhead get() = this == DRENCH_TANK || this == TIMED_CURTAIN
    val topInlet get() = overhead || this == SPRAY_RING || this == POLO_GOAL
    val manualRelease get() = overhead || this == SURF_PAD || this == DIVING_PLATFORM || this == BALL_SPOUT || this == WAVE_MAKER || this == POLO_GOAL || this == WATER_CANNON
    val metered get() = this == PULSE_GEYSER || manualRelease || this == ROCKING_TROUGH || this == LIFT_PLATFORM

    fun turn(power: Int, ticks: Long, tipRight: Boolean = false): Int = when (this) {
        ROCKING_TROUGH -> if (tipRight) 1 else 3
        SWITCH_SPOUT -> if (power > 0) 1 else 3
        WHIRLPOOL_JET -> if (power > 0) 3 else 1
        INDEX_SPRINKLER -> ticks.floorDiv(10L).mod(4)
        else -> 0
    }

    // The packet always contains a slot per physical port. A closed port has cutoff zero.
    fun outlet(power: Int, ticks: Long, tipRight: Boolean = false) = when (this) {
        ROCKING_TROUGH -> if (tipRight) 1 else 0
        SWITCH_SPOUT, WHIRLPOOL_JET, BUBBLE_LIFT -> if (power > 0) 1 else 0
        SPRAY_RING -> SprayRing.first(ticks)
        INDEX_SPRINKLER -> turn(power,ticks)
        else -> 0
    }

    fun jets(span: Int): List<Jet> {
        // Start at the centre of the inclined rim. Solve the descending
        // intersection with the top face of a same-level receiver.
        fun arc(x: Int, z: Int, radius: Int, distance: Int, dy: Double): Jet {
            val lip = radius * span + span-1
            val height = 14.5 - .5*span
            val flight = .5*(dy + sqrt(dy*dy - 4*(16-height)))
            val throwSpeed = (16.0 * distance - lip) / flight
            return Jet(x * lip.toDouble(),height,z * lip.toDouble(),
                x * throwSpeed,dy,z * throwSpeed,1.5 + span)
        }
        return when (this) {
            BRIDGE_SPOUT -> listOf(arc(0,-1,4,span+2,10.0+2*span))
            SWITCH_SPOUT -> listOf(arc(-1,0,5,span+1,8.0),arc(1,0,5,span+1,8.0))
            PULSE_GEYSER -> listOf(Jet(0.0,16.0,0.0,0.0,12.0+2*span,0.0,3.0+2*span))
            // The centre of each catch tray lies one span sideways and two blocks lower.
            // A horizontal stream from y=4 falls 20 pixels to the top of that block.
            ROCKING_TROUGH -> listOf(-1,1).map { side ->
                Jet(side*7.0*span,4.0,0.0,side*9.0*span/sqrt(20.0),0.0,0.0,2.5+span)
            }
            SPRAY_RING -> SprayRing.jets(span)
            LIFT_PLATFORM -> listOf(LiftPlatform.jet(span))
            SWEEPER_JET -> SweeperJet.jets(span,0)
            WATER_CANNON -> CannonJet.jets(span)
            BUBBLE_LIFT -> BubbleRise.outlets(span)
            MOORING_JET -> Mooring.jets(span)
            POLO_GOAL -> {
                // The whistle sends a short pulse back along the scoring lane.
                // Drop to the surface of an exposed source at 8/9 height.
                val time = sqrt(12.25+16.0/9)-.5
                listOf(Jet(0.0,12.0,-7.0,0.0,-1.0,-(16*(1+.5*span)-7)/time,3.0,drop=2))
            }
            WAVE_MAKER -> {
                // The displacement slot fires at the first exposed source,
                // at 8/9 surface height, after 7/3 flight units.
                val lip = 8.0*span-1
                val run = 16*(1+span/2)-lip
                listOf(Jet(0.0,15.0,-lip,0.0,2.0,-run*3/7,8.0*span,sheet=true))
            }
            WHIRLPOOL_JET -> {
                // Two offset outlets. The right-hand port feeds a clockwise
                // current. The opposite nozzle opens on a redstone signal.
                val lip = span*8.0-1
                val time = 1+sqrt(7.0+16.0/9)
                listOf(1,-1).map { side ->
                    Jet(side*lip,6.0,2.0-6*span,side*(16*(span+1)-lip)/time,2.0,0.0,3.0,drop=2)
                }
            }
            BALL_SPOUT -> {
                // The first unobstructed source beyond the reserved footprint.
                val lip = 8.0*span-if (span == 1) 3 else 4
                val time = 1.5+sqrt(2.25+12+16.0/9)
                val reach = if (span == 1) 16.0 else 32.0
                listOf(Jet(0.0,12.0,-lip,0.0,3.0,-(reach-lip)/time,3.0+span))
            }
            DIVING_PLATFORM -> {
                // Two pressure outlets just ahead of the hinged launch plate.
                val lip = 8.0*span-2
                val y = 14.0
                val lift = 8.0
                val time = .5*(lift+sqrt(lift*lift-4*(16-y)))
                listOf(-1,1).map { Jet(it*(8.0*span-3),y,-lip,0.0,lift,-(16*(span+1)-lip)/time,2.5) }
            }
            SURF_PAD -> {
                val y = 14.5
                val lift = 7.5
                val time = .5*(lift+sqrt(lift*lift-4*(16-y)))
                val lip = 6.0*span
                List(span) { Jet((it-(span-1)*.5)*8,y,-lip,0.0,lift,-(16*(span+2)-lip)/time,3.0) }
            }
            DRENCH_TANK, TIMED_CURTAIN -> {
                // A contiguous lip, metered and clipped separately across its width.
                val width = (if (this == TIMED_CURTAIN) 15.5 else 12.0)*span/(2*span+1)
                List(2*span+1) { Jet((it-span)*width,4.0,0.0,0.0,-1.0,0.0,width,sheet=true) }
            }
            RAFT_ARCH -> {
                val arc = arc(0,-1,5,raftReach(span),12.0+2*span)
                List(span+1) { arc.copy(x=(it-.5*span)*8) }
            }
            INDEX_SPRINKLER -> listOf(arc(0,-1,5,span+1,10.0),arc(1,0,5,span+1,10.0),
                arc(0,1,5,span+1,10.0),arc(-1,0,5,span+1,10.0))
        }
    }
}
