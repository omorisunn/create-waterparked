package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalAttachmentBlock
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalConnection

/** Use the straight cutaway. Two equal-length sweeps meet on one frame,
 * without moving the raft through the intervening four blocks. */
internal fun Story.slidePortals() {
    val a = BlockPos(2,1,5)
    val b = BlockPos(12,1,5)
    val left = BlockPos(6,1,8)
    val right = left.east()
    val inlet = Vec3(5.5,3.94,5.5)
    val outlet = Vec3(9.5,3.26,5.5)
    val portal = item("portal_attachment")
    show(a)
    show(b)
    waitFor(18)
    fun base(pos: BlockPos, wall: Vec3, t: Float) {
        click(wall,portal)
        focus(wall,BLUE)
        waitFor(30)
        line(wall,pos.center())
        click(pos.center(),portal)
        mount(pos,"portal",a,b,t,true)
    }
    fun display(mode: PortalConnection) {
        for (base in listOf(left,right))
            world.modifyBlock(base, { it.setValue(PortalAttachmentBlock.CONNECTION,mode) }, false)
    }
    beat(inlet) { base(left,inlet,.3f) }
    beat(right.center()) {
        base(right,outlet,.7f)
        display(PortalConnection.FORWARD)
        line(inlet,left.center(),GREEN)
        focus(left.center().add(.5,.0,.0),GREEN,2.05,46)
    }
    fun sail(reverse: Boolean) {
        val raft = boat(Vec3(2.5,4.35,5.5))
        ride(raft,a,b,.0,.3,30)
        ride(raft,a,b,.7,if (reverse) .4 else 1.0,30,30,snapStart = true)
        remove(raft,66)
    }
    beat(null,96) {
        line(inlet,left.center(),BLUE,70)
        line(outlet,right.center(),GREEN,70)
        sail(false)
    }
    val end = left.center().add(-.5,.0,.0)
    fun entrance(direction: Int) {
        click(end, AllItems.WRENCH.get())
        focus(end, GREEN, .66, 28)
        if (direction == 0) return
        val tip = inlet.add(.0,.6,.0)
        line(tip.add(-2.1 * direction,.0,.0), tip, GREEN, 39)
        for (dz in listOf(-.34,.34))
            line(tip.add(-.55 * direction,.0,dz), tip, GREEN, 39)
    }
    beat(end,110) {
        entrance(1)
        waitFor(17)
        sail(false)
    }
    beat(end,108) {
        entrance(-1)
        waitFor(50)
        entrance(0)
        line(inlet,left.center(),BLUE,46)
        line(outlet,right.center(),BLUE,46)
    }
    beat(right.center(),110) {
        click(right.center())
        display(PortalConnection.REVERSE)
        waitFor(24)
        line(outlet,outlet.add(-2.5,.0,.0),GREEN,62)
        sail(true)
    }
}
