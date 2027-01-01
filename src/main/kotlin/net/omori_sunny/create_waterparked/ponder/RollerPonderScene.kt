package net.omori_sunny.create_waterparked.ponder

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.*
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.client.ponder.scenes.*
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerHinge

internal object RollerPonderScene {
    fun rollers(story: Story) = with(story) {
        val dinghy = ModItems.INFLATABLE_BOAT_1X2
        when (lesson) {
            R0 -> {
                val head = BlockPos(3,2,5);val depot = BlockPos(3,2,1)
                val feed = point(3,3,5)
                show(BlockPos(3,1,1),BlockPos(3,1,6));show(depot)
                beat(head.center()) {
                    for (i in 0..3) { show(head.north(i));waitFor(5) }
                    show(head.west());world.setKineticSpeed(util.select().fromTo(head.west(),head),32f)
                    at { PonderRollerHelper.seedSpeed(it,head,32f) }
                }
                beat(feed) {
                    show(head.south(),head.south().above());show(head.above());waitFor(14)
                    val piece = stack(point(3,3,6),Items.COPPER_INGOT)
                    move(piece,point(3,3,6),feed,22);remove(piece,23);waitFor(24)
                    at { PonderRollerHelper.dropLoad(it,head,ItemStack(Items.COPPER_INGOT),.5f) }
                }
                beat(depot.center()) {
                    scene.addInstruction(PonderRollerLoadInstruction(head,52));waitFor(53)
                    world.modifyBlockEntity(head,RollerConveyorBlockEntity::class.java) { it.inventory?.transportedItems?.clear() }
                    world.createItemOnBeltLike(depot,Direction.NORTH,ItemStack(Items.COPPER_INGOT));scene.effects().indicateSuccess(depot)
                }
            }
            R1 -> {
                val head = BlockPos(3, 3, 5)
                val drive = head.east()
                val motor = head.east(2)
                val rail = head.center().add(.46, .0, .0)
                val shaft = AllBlocks.SHAFT.get()
                val run = world.showIndependentSection(util.select().fromTo(head, head.north(2)), Direction.DOWN)
                world.configureCenterOfRotation(run, head.center())
                waitFor(15)

                beat(rail) {
                    click(rail, shaft)
                    world.modifyBlock(head, { it.setValue(RollerConveyorBlock.HINGE, RollerHinge.Side.RIGHT) }, false)
                }
                beat(drive.center()) {
                    show(motor.below(2), motor)
                    // The hinge is on the roller. The builder supplies a separate Create shaft next to it.
                    world.setBlock(drive, shaft.defaultBlockState().setValue(BlockStateProperties.AXIS, Direction.Axis.X), false)
                    show(drive)
                    line(head.center(), motor.center())
                }
                beat(rail) {
                    world.setKineticSpeed(util.select().fromTo(drive, motor), 16f)
                    world.rotateSection(run, 18.0, .0, .0, 45)
                }
                beat(head.center(), 118) {
                    click(head.center(), AllItems.WRENCH.get())
                    world.rotateSection(run, -47.0, .0, .0, 32)
                    waitFor(32)
                    world.rotateSection(run, 12.0, .0, .0, 18)
                    waitFor(18)
                    val top = Vec3(3.5, 4.03, 5.32)
                    val bottom = Vec3(3.5, 3.33, 3.05)
                    val load = stack(top, Items.COPPER_INGOT)
                    move(load, top, bottom, 46)
                    remove(load, 50)
                }

                fun collectShaft(pos: BlockPos) {
                    val start = pos.center().add(.0, .22, .0)
                    val item = stack(start, shaft)
                    move(item, start, start.add(.7, .85, .65), 22, arc = .28)
                    remove(item, 23)
                }
                beat(drive.center()) {
                    world.setKineticSpeed(util.select().fromTo(drive, motor), 0f)
                    focus(drive.center(), BLUE, .94, 35)
                    click(drive.center(), AllItems.WRENCH.get(), sneak = true)
                    waitFor(15)
                    world.setBlock(drive, Blocks.AIR.defaultBlockState(), false)
                    collectShaft(drive)
                }
                beat(head.center()) {
                    focus(head.center(), GREEN, .94, 42)
                    click(head.center(), AllItems.WRENCH.get(), sneak = true)
                    waitFor(15)
                    world.modifyBlock(head, { it.setValue(RollerConveyorBlock.HINGE, RollerHinge.Side.NONE) }, false)
                    world.rotateSection(run, 17.0, .0, .0, 22)
                    collectShaft(head)
                    waitFor(23)
                    scene.effects().indicateSuccess(head)
                }
            }
            R2 -> {
                val a = BlockPos(6,1,7);val b = BlockPos(12,1,7)
                val deck = util.select().fromTo(1,3,7,5,3,7)
                show(a);show(b);show(BlockPos(1,1,6),BlockPos(5,3,7));waitFor(18)
                val start = Vec3(2.5,4.04,7.5);val lip = Vec3(6.5,4.04,7.5)
                beat(lip) {
                    world.setKineticSpeed(deck,-32f);line(lip,start,RED,24);waitFor(28)
                    world.setKineticSpeed(deck,32f);line(start,lip,GREEN);ring(lip.add(0.0,1.76,0.0),1.9,true)
                }
                val first = stack(start,dinghy)
                beat(start,100) {
                    click(start);waitFor(15);remove(first);val boat = boat(start);val seat = start.add(0.0,.42,0.0);val driver = rider(seat)
                    move(boat,start,lip,38);move(driver,seat,lip.add(0.0,.42,0.0),38)
                    ride(boat,a,b,ticks=38,delay=38,depth=1.76);ride(driver,a,b,ticks=38,delay=38,depth=1.34)
                    remove(boat,79);remove(driver,79)
                }
                val spare = stack(start,dinghy)
                beat(start) { click(start,sneak=true);move(spare,start,start.add(-1.0,1.0,1.0),26);remove(spare,27) }
                beat(lip,105) {
                    val cargo = stack(start,dinghy);move(cargo,start,lip,48);remove(cargo,48);waitFor(49)
                    val empty = boat(lip);ride(empty,a,b,ticks=48,depth=1.76)
                }
            }
            R3 -> {
                show(BlockPos(1,1,1),BlockPos(11,2,11));waitFor(18)
                val p = Vec3(4.0,3.0,3.7);val q = Vec3(6.4,3.0,7.0)
                val small = boat(p);boat(q,true)
                beat(q) {
                    for (x in listOf(-.55,.55)) {
                        focus(p.add(x,.45,0.0));for (z in listOf(-.55,.55)) focus(q.add(x,.45,z))
                    }
                }
                beat(p) {
                    val dye = stack(p.add(0.0,1.4,0.0),Items.BLUE_DYE);val base = stack(p.add(-1.0,1.4,0.0),dinghy)
                    move(dye,p.add(0.0,1.4,0.0),p,24);remove(dye,24);remove(base,24);waitFor(25)
                    world.modifyEntity(small) { (it as? InflatableBoat1x2Entity)?.color = 0x3c44aa }
                }
                val front = p.add(.52,.45,0.0);val rear = p.add(-.52,.45,0.0);val step = Vec3(3.2,0.0,0.0)
                beat(front) {
                    val driver = rider(front);focus(front,GREEN);waitFor(12);val other = rider(rear)
                    line(front,front.add(step));move(small,p,p.add(step),52);move(driver,front,front.add(step),52);move(other,rear,rear.add(step),52)
                }
                beat(front.add(step)) { ring(p.add(step).add(0.0,1.25,0.0),.9,true);waitFor(35);ring(p.add(step).add(0.0,1.25,0.0),1.75,true) }
            }
            else -> error(lesson)
        }
    }
}
