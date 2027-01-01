package net.omori_sunny.create_waterparked.flow

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.water.WaterAnchorVersions
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation as Store
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideSurfaceField
import net.omori_sunny.create_waterparked.network.flow.ReplicatedEdge

internal object WaterAnchorVersionsTest {
    fun run() {
        dryPublication()
        val space = FlowSpaceKey.Ponder.fresh()
        fun key(a: Long,b: Long) = SlideEdgeKey(space,a,b)
        val trunk = key(0,1)
        val left = key(1,-2)
        val right = key(1,3)
        val spare = key(4,5)
        data class Curve(val value: Int)
        val a = Curve(1)
        val b = Curve(2)
        val initial = mapOf(trunk to a,left to b)
        val first = checkNotNull(WaterAnchorVersions.update(null,emptyMap(),initial,7))
        check(first[0]==7 && first[1]==7 && first[-2]==7 && first[4]==0)
        check(WaterAnchorVersions.update(first,initial,initial,8)==null)

        // Same edge count, one branch detached and a new one added at another anchor.
        val detached = mapOf(trunk to a,spare to b)
        val second = checkNotNull(WaterAnchorVersions.update(first,initial,detached,8))
        check(second[0]==7 && second[1]==8 && second[-2]==0 && second[4]==8)
        val changed = mapOf(right to b,trunk to a,spare to b)
        val third = checkNotNull(WaterAnchorVersions.update(second,detached,changed,9))
        check(third[0]==7 && third[1]==9 && third[3]==9 && third[4]==8)
        // A delayed reader can still compare with the first snapshot, including the old lip.
        check(first[1]!=third[1] && first[-2]!=third[-2] && first[0]==third[0])
        val fourth = checkNotNull(WaterAnchorVersions.update(third,changed,initial,10))
        check(fourth[0]==7 && fourth[1]==10 && fourth[-2]==10 && fourth[3]==0 && fourth[4]==0)
        check(first[1]==7 && first[-2]==7)

        val replaced = mapOf(trunk to a.copy(),left to b)
        val fifth = checkNotNull(WaterAnchorVersions.update(fourth,initial,replaced,11))
        check(fifth[0]==11 && fifth[1]==11 && fifth[-2]==10)
    }

    /** No client world is required to publish dry, fully replicated geometry. */
    private fun dryPublication() {
        val space = FlowSpaceKey.Ponder.fresh()
        val trunk = SlideEdgeKey(space,0,1)
        val branch = SlideEdgeKey(space,1,2)
        val x = Vec3(1.0,.0,.0); val y = Vec3(.0,1.0,.0); val z = Vec3(.0,.0,1.0)
        fun data(edge: SlideEdgeKey, generation: Long = 1, radius: Float = 1f): ReplicatedEdge {
            val first = Frame(0f,Vec3.ZERO,z,x,y,1f,FloatArray(SlideProfile.SAMPLES) { radius })
            val last = first.copy(t=1f,center=z.scale(4.0))
            return ReplicatedEdge(SlideSurfaceField(edge,4.0,generation,emptyList()),listOf(first,last),null)
        }
        fun record() = checkNotNull(Store.record(trunk))
        try {
            Store.publish(space,listOf(data(trunk),data(branch)))
            val original = record()
            val version = Store.version()
            Store.publish(space,listOf(data(branch),data(trunk)))
            check(Store.version() == version && record() === original)

            Store.publish(space,listOf(data(trunk,2),data(branch)))
            val refreshed = record()
            check(refreshed !== original && refreshed.field.generation == 2L)
            check(refreshed.geometry === original.geometry && refreshed.bounds === original.bounds)
            check(Store.versionAt(space,BlockPos.of(2L)) == version)

            Store.publish(space,listOf(data(trunk,2,1.5f),data(branch)))
            val widened = record()
            check(widened.geometry !== refreshed.geometry && widened.bounds != refreshed.bounds)
            // A repeated scene entry can hide a removed branch without changing
            // the list size. The absent endpoint must still lose its version.
            Store.publish(space,listOf(data(trunk,2,1.5f),data(trunk,2,1.5f)))
            check(Store.record(branch) == null && Store.versionAt(space,BlockPos.of(2L)) == 0)
            val reversed = SlideEdgeKey(space,1,0)
            Store.publish(space,listOf(data(reversed,2,1.5f)))
            check(record().field.primaryDirection == -1 && record().geometry !== widened.geometry)
            check(Store.versionAt(space,BlockPos.of(2L)) == 0)
        } finally {
            Store.publish(space,emptyList())
        }
        check(Store.record(trunk) == null && Store.versionAt(space,BlockPos.ZERO) == 0)
    }
}
