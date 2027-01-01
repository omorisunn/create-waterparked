package net.omori_sunny.create_waterparked.client.ponder.catalog

import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture
import net.omori_sunny.create_waterparked.content.parkwork.WaterFixture.*
import net.omori_sunny.create_waterparked.content.parkwork.WorkSize

internal fun fixtureRoutes() = buildMap {
    for (fixture in WaterFixture.entries) {
        val lesson = when (fixture) {
            BRIDGE_SPOUT, SWITCH_SPOUT -> H0
            INDEX_SPRINKLER, PULSE_GEYSER -> H1
            RAFT_ARCH -> H2
            DRENCH_TANK -> H3
            ROCKING_TROUGH -> H6
            TIMED_CURTAIN -> H8
            SURF_PAD -> H10
            SPRAY_RING -> H12
            DIVING_PLATFORM -> H14
            BALL_SPOUT -> H16
            LIFT_PLATFORM -> H18
            WHIRLPOOL_JET -> H20
            WAVE_MAKER -> H22
            POLO_GOAL -> H24
            SWEEPER_JET -> H26
            WATER_CANNON -> H28
            BUBBLE_LIFT -> H30
            MOORING_JET -> H32
        }
        val micro = when (lesson) {
            H0, H1 -> H4
            H6 -> H7
            H8 -> H9
            H10 -> H11
            H12 -> H13
            H14 -> H15
            H16 -> H17
            H18 -> H19
            H20 -> H21
            H22 -> H23
            H24 -> H25
            H26 -> H27
            H28 -> H29
            H30 -> H31
            H32 -> H33
            else -> H5
        }
        put("micro_${fixture.model}",Route(listOf(Topic.M,Topic.H),listOf(micro,M1,M3,lesson)))
        for (size in WorkSize.entries)
            put("${fixture.model}_${size.name.lowercase()}",Route(listOf(Topic.H),listOf(lesson,micro)))
    }
    for (size in WorkSize.entries)
        put("return_drain_${size.name.lowercase()}",Route(listOf(Topic.H),listOf(H0,H2,H3,H6)))
}
