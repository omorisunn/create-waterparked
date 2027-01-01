package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.common.util.FakePlayer
import net.minecraft.gametest.framework.GameTest
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.network.SlideBodyPortalPayload
import java.util.UUID
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.RegistryFriendlyByteBuf
import io.netty.buffer.Unpooled
import net.omori_sunny.create_waterparked.game.physics.*
import net.omori_sunny.create_waterparked.network.SlideSampleWire
import net.omori_sunny.create_waterparked.network.readSamples
import net.omori_sunny.create_waterparked.network.writeSamples
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.network.connection.ConnectionType
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.content.attachment.portal.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.random.Random

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object PortalGameTests {
    private val type get() = ModSlideAttachments.PORTAL
    private fun lane(test: GameTestHelper, exercise: InstrumentGameTests.Lane.() -> Unit) {
        val lane = InstrumentGameTests.Lane(test)
        try { lane.exercise() } finally { lane.close() }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun distanceOverrideAppliesToBothAttachmentRangesAndResets(test: GameTestHelper) = lane(test) {
        val config = ModConfig.MAX_SLIDE_ATTACHMENT_DISTANCE
        val original = config.get()
        val short = ModSlideAttachments.SLIDE_INJECTOR
        val point = SlideAttachmentPos(a, b, type.site, .5f, 270f)
        val landing = a.east(2).south(3)
        fun allowed(kind: SlideAttachmentType) = AttachmentAccess.resolve(level, kind, point, landing) != null
        try {
            config.set(0)
            check(type.maxHostDistance == 16.0 && short.maxHostDistance == 8.0)
            check(allowed(type) && allowed(short))
            config.set(1)
            check(!allowed(type) && !allowed(short))
            for (limit in listOf(64, 1024)) {
                config.set(limit)
                for (kind in listOf(type, short)) {
                    check(kind.maxHostDistance == limit.toDouble() && allowed(kind))
                    val boundary = landing.center.add(limit.toDouble(), .0, .0)
                    check(AttachmentAccess.withinRange(kind, landing, boundary))
                    check(!AttachmentAccess.withinRange(kind, landing, boundary.add(.0, .001, .0)))
                    check(!AttachmentAccess.withinRange(kind, landing, boundary.add(1.0, .0, .0)))
                    check(!AttachmentAccess.withinRange(kind, landing, landing.center.add(Double.NaN, .0, .0)))
                }
            }
            config.set(0)
            check(type.maxHostDistance == 16.0 && short.maxHostDistance == 8.0)
        } finally {
            config.set(original)
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun selectAndPlaceAPairAgainstTheFirstBase(test: GameTestHelper) = lane(test) {
        val player = FakePlayer(level, GameProfile(UUID.randomUUID(),"PortalBuilder"))
        val first = start.offset(1,1,-1)
        val second = first.east()
        val stack = ItemStack(type.item.get(),2)
        player.setItemInHand(MAIN_HAND,stack)
        test.setBlock(first.below(),Blocks.STONE)

        fun use(seq: Long, t: Float, clicked: BlockPos, side: Direction): SlideAttachmentBlockEntity {
            val point = SlideAttachmentPos(a,b,type.site,t,270f)
            val target = checkNotNull(AttachmentAccess.resolve(level,type,point))
            player.setPos(target.context.position.add(.0,2.0-player.eyeHeight,.0))
            player.xRot = 90f
            AttachmentAccess.select(player,MAIN_HAND,type,point,seq,t,AttachmentAccess.stamp(target.curve),false)
            check(type.item.get().isFoil(stack)) { "Portal selection rejected at t=$t" }
            val support = test.absolutePos(clicked)
            val face = support.center.add(Vec3.atLowerCornerOf(side.normal).scale(.5))
            test.useBlock(clicked,player,BlockHitResult(face,side,support,false))
            val host = level.getBlockEntity(support.relative(side)) as SlideAttachmentBlockEntity
            check(host.entry?.t == t && !type.item.get().isFoil(stack))
            host.attachment()!!.serverTick(level,host)
            return host
        }
        try {
            val left = use(1,.25f,first.below(),Direction.UP)
            check(stack.count == 1 && SlidePortal.peer(left) == null)
            val right = use(2,.75f,first,Direction.EAST)
            check(stack.isEmpty && SlidePortal.resolve(right)?.target?.host === left)
        } finally {
            AttachmentAccess.forget(player)
            for (pos in listOf(first,second,first.below())) level.removeBlock(test.absolutePos(pos),false)
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun adjacentPortalBasesPersistAndDisconnect(test: GameTestHelper) = lane(test) {
        fun shows(mode: PortalConnection, vararg hosts: SlideAttachmentBlockEntity) {
            for (host in hosts) {
                check(level.getBlockEntity(host.blockPos) === host)
                check(host.blockState.getValue(PortalAttachmentBlock.CONNECTION) == mode) {
                    "Expected $mode on " + host.blockState
                }
            }
        }
        val left = add(type,1,.25f)
        left.attachment()!!.serverTick(level,left)
        check(SlidePortal.resolve(left) == null)
        shows(PortalConnection.UNPAIRED,left)
        val right = add(type,2,.75f)
        right.attachment()!!.serverTick(level,right)
        check(SlideAttachmentManager.hasPortals(level))
        check(SlidePortal.peer(left) === right && SlidePortal.peer(right) === left)
        shows(PortalConnection.FORWARD,left,right)
        val link = checkNotNull(SlidePortal.resolve(left))
        val velocity = Vec3(12.0,.5,-1.0)
        check(link.transform.vector(velocity).distanceTo(velocity) < 1e-6)
        check(link.transform.point(link.source.frame.center).distanceTo(link.target.frame.center) < 1e-6)
        val rev = SlideAttachmentManager.portalRevision(level)
        press(right)
        check(SlideAttachmentManager.portalRevision(level) > rev)
        shows(PortalConnection.REVERSE,left,right)
        val reversed = checkNotNull(SlidePortal.resolve(left))
        check(reversed.transform.vector(velocity).distanceTo(Vec3(-12.0,.5,1.0)) < 1e-6)
        val tag = CompoundTag()
        right.entry!!.write(tag)
        right.bind(checkNotNull(SlideAttachmentEntry.read(tag)))
        check(SlidePortal.resolve(left)?.transform?.flipped == true)
        level.setBlockAndUpdate(right.blockPos,right.blockState.setValue(PortalAttachmentBlock.CONNECTION,PortalConnection.UNPAIRED))
        right.attachment()!!.serverTick(level,right)
        shows(PortalConnection.REVERSE,left,right)
        val third = add(type,3,.50f)
        third.attachment()!!.serverTick(level,third)
        check(SlidePortal.resolve(third) == null && SlidePortal.peer(right) === left)
        fun valid(t: Float) = AttachmentAccess.resolve(level,type,SlideAttachmentPos(a,b,type.site,t,270f)) != null
        check(!valid(.0f) && !valid(1f) && !valid(.5f) && !valid(.51f) && valid(.11f))
        level.setBlockAndUpdate(right.blockPos,Blocks.AIR.defaultBlockState())
        check(SlidePortal.resolve(left) == null && SlidePortal.resolve(right) == null)
        shows(PortalConnection.UNPAIRED,left,third)
        check(SlidePortal.resolve(third) == null)
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun oneWayWrenchPersistsAndInvalidatesReverseTravel(test: GameTestHelper) = lane(test) {
        // Put the entrance on the later base. Host sorting must not select the entrance.
        val first = add(type,2,.25f,-2)
        val second = add(type,1,.75f,-2)
        second.attachment()!!.serverTick(level,second)
        fun link() = checkNotNull(SlidePortal.resolve(first))
        fun wrench(host: SlideAttachmentBlockEntity) {
            val pos = host.blockPos
            val state = host.blockState
            val axis = state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS)
            val cap = Direction.values().first { it.axis == axis }
            check(PortalAttachmentBlock.modePeer(host,Direction.values().first { it.axis != axis }) == null)
            val rev = SlideAttachmentManager.portalRevision(level)
            val stack = com.simibubi.create.AllItems.WRENCH.asStack()
            rider.setItemInHand(MAIN_HAND,stack)
            val hit = BlockHitResult(pos.center,cap,pos,false)
            check(state.useItemOn(stack,level,rider,MAIN_HAND,hit).consumesAction())
            rider.setItemInHand(MAIN_HAND,ItemStack.EMPTY)
            check(SlideAttachmentManager.portalRevision(level) > rev)
        }
        fun ride(reverse: Boolean): SlideTrajectory {
            val end = if (reverse) link().target else link().source
            val sign = if (reverse) -1.0 else 1.0
            return checkNotNull(PhysicsSlideTrajectoryBuilder.build(access,end.curve,!reverse,end.t,
                end.frame.center.add(-.55*sign,.0,.0),Vec3(22.0*sign,.0,.0),.22,.24,.11))
        }
        fun clear(path: SlideTrajectory) =
            PhysicsSlideTrajectoryBuilder.passagesClear(access,path,0,path.passages.single(),.22,.24,.11)
        val old = ride(true)
        check(clear(old))
        wrench(first)
        check(!clear(old) && ride(true).passages.isEmpty())
        check(link().transform.access == PortalAccess.FORWARD)
        check(SlidePortal.resolve(second)?.transform?.exitOnly == true)
        val forward = ride(false)
        check(clear(forward))
        val tag = CompoundTag()
        first.entry!!.write(tag)
        check(tag.getCompound("Data").getByte("PortalOneWay").toInt() == 1)
        first.bind(checkNotNull(SlideAttachmentEntry.read(tag)))
        check(clear(forward) && !clear(old))
        press(second)
        check(link().transform.flipped && link().transform.access == PortalAccess.FORWARD)
        val flipped = ride(false)
        check(clear(flipped) && flipped.samples[flipped.passages.single()].tangent.x < -.99)
        press(second)
        wrench(first)
        check(link().transform.access == PortalAccess.BACKWARD && !clear(forward))
        check(ride(false).passages.isEmpty())
        wrench(first)
        check(!link().transform.isOneWay && clear(old) && clear(forward))
        wrench(first)
        wrench(second)
        check(link().transform.exitOnly && !clear(forward))
        level.setBlockAndUpdate(first.blockPos,Blocks.AIR.defaultBlockState())
        check(!second.entry!!.data.contains("PortalOneWay"))
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun oneWayBrakeAtTheLipKeepsTheApproachSide(test: GameTestHelper) = lane(test) {
        val first = add(type,2,.25f,-2)
        val second = add(type,1,.75f,-2)
        first.entry!!.data.putByte("PortalOneWay",1)
        second.attachment()!!.serverTick(level,second)
        val entrance = checkNotNull(SlidePortal.resolve(first)).source
        // The leading edge of the drive sits 4 mm before the crossing.
        val brake = add(ModSlideAttachments.SLIDE_ACCELERATOR,2,.5f,-1)
        brake.entry!!.data.putFloat("AccelDistL",1.004f)
        brake.network = 317L
        brake.speed = -192f
        val path = checkNotNull(PhysicsSlideTrajectoryBuilder.build(access,entrance.curve,true,entrance.t,
            entrance.frame.center.add(-.55,.0,.0),Vec3(22.0,.0,.0),.22,.24,.11))
        val i = path.passages.single()
        val after = path.samples[i]
        check(after.tangent.x < .0)
        check(checkNotNull(after.passage).departure.x > .99)
        check(PhysicsSlideTrajectoryBuilder.passagesClear(access,path,0,i,.22,.24,.11))
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun oneWayCurveOrderSurvivesReload(test: GameTestHelper) = lane(test) {
        val west = Vec3(-1.0,.0,.0)
        val up = Vec3(.0,1.0,.0)
        val top = b.center.add(.0,1.5,.0)
        val curve = BezierConnection(Couple.create(b,a),Couple.create(top,top.add(west.scale(4.0))),
            Couple.create(west,west.reverse()),Couple.create(up,up),true,false,WaterslideTrackMaterials.WATERSLIDE)
        fun anchors(p: BlockPos) = (level.getBlockEntity(p) as AnchorPeerCurveDataAccess).`waterparked$anchorPeerCurves`()
        anchors(b)[a] = curve
        anchors(a)[b] = curve.secondary()
        val entrance = add(type,1,.25f,-2)
        val exit = add(type,2,.75f,-2)
        for (host in listOf(entrance,exit)) {
            val data = CompoundTag()
            if (host === entrance) data.putByte("PortalOneWay",1)
            host.bind(SlideAttachmentEntry(type.id.toString(),b,a,type.site,host.entry!!.t,270f,data))
        }
        exit.attachment()!!.serverTick(level,exit)
        for (host in listOf(exit,entrance)) {
            val tag = CompoundTag()
            host.entry!!.write(tag)
            host.bind(checkNotNull(SlideAttachmentEntry.read(tag)))
        }
        val link = checkNotNull(SlidePortal.resolve(entrance))
        check(link.source.a == b && link.source.frame.normal.dot(west) > .9999)
        check(checkNotNull(SlidePortal.resolve(exit)).transform.inverse().access == PortalAccess.FORWARD)
        for (reverse in listOf(false,true)) {
            val start = if (reverse) link.target else link.source
            val dir = if (reverse) west.reverse() else west
            val path = checkNotNull(PhysicsSlideTrajectoryBuilder.build(access,start.curve,!reverse,start.t,
                start.frame.center.subtract(dir.scale(.55)),dir.scale(22.0),.22,.24,.11))
            check(path.passages.size == if (reverse) 0 else 1)
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun rideContinuesThroughPortalWithinATick(test: GameTestHelper) = lane(test) {
        val left = add(type,1,.25f)
        val right = add(type,2,.75f)
        right.attachment()!!.serverTick(level,right)
        val link = checkNotNull(SlidePortal.resolve(left))
        for (reverse in listOf(false,true)) {
            val sign = if (reverse) -1.0 else 1.0
            val source = if (reverse) link.target else link.source
            val departure = source.frame.center.add(-.55*sign,.0,.0)
            val speed = Vec3(22.0*sign,.0,.35)
            val path = checkNotNull(PhysicsSlideTrajectoryBuilder.build(access,source.curve,!reverse,source.t,
                departure,speed,.22,.24,.11))
            val i = path.passages.single()
            val before = path.samples[i-1]
            val after = path.samples[i]
            check(before.time == after.time && before.time in .01.. .04) { "passage took simulation time (reverse=$reverse)" }
            check(abs(before.speed-after.speed)<1e-7) { "speed changed across the plane (reverse=$reverse)" }
            check(before.tangent.distanceTo(after.tangent) < 1e-7) { "direction changed on aligned tubes (reverse=$reverse)" }
            val expected = if (reverse) link.transform.inverse() else link.transform
            check(expected.point(before.center).distanceTo(after.center) < 1e-5) { "jump $before -> $after" }
            check(path.sampleAt(after.time).index == i) { "exact timestamp selected departure (reverse=$reverse)" }
            check(path.sampleAt(after.time-1e-5).sample.center.distanceTo(before.center) < .001) { "interpolated across the gap (reverse=$reverse)" }
            check(path.sampleAt(.05).sample.center.subtract(after.center).x*sign > .35) { "unused fraction of the step was lost (reverse=$reverse)" }
            check(path.affectedByPortals(level,0)) { "planned passage was not tracked (reverse=$reverse)" }
            val wire = RegistryFriendlyByteBuf(Unpooled.buffer(),level.registryAccess(),ConnectionType.NEOFORGE)
            try {
                wire.writeSamples(path.samples.map { SlideSampleWire.from(it) })
                val playback = SlideTrajectory(wire.readSamples().map { it.toSample() },path.endReason,false)
                check(wire.readableBytes()==0 && playback.passages == path.passages) { "wire packet lost a passage (reverse=$reverse)" }
                check(playback.samples[i].passage!!.arrival.distanceTo(after.passage!!.arrival) < 1e-6) { "wire packet changed the exit axis (reverse=$reverse)" }
                val error = playback.sampleAt(playback.samples[i].time).sample.center.distanceTo(after.center)
                check(error < .001) { "lost $error blocks at ${after.center}" }
            } finally { wire.release() }
        }
        // No trigger can sweep the two skipped metres, including when the
        // game tick ends at the exact timestamp shared by both samples.
        val arrival = SlidePassage(link.source.frame.normal,link.target.frame.normal)
        val route = SlideTrajectory(listOf(sample(.0,.0),sample(1.0,.025),
            sample(3.0,.025).copy(passage=arrival),sample(4.0,.05)),SlideEndReason.EXITED,true)
        for (end in listOf(.025,.05)) {
            val spans = mutableListOf<Pair<Double,Double>>()
            SlideSweep.walk(route,.0,end) { a,b -> spans += a.arc to b.arc; false }
            check(spans == listOf(.0 to 1.0,3.0 to 4.0).take(if (end == .025) 1 else 2)) { spans }
        }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun angledExitAndBlockedLanding(test: GameTestHelper) = lane(test) {
        val start2 = BlockPos(4,1,0)
        val c = test.absolutePos(start2)
        val d = c.south(4)
        val z = Vec3(.0,.0,1.0)
        val up = Vec3(.0,1.0,.0)
        val top = c.center.add(.0,1.5,.0)
        val curve = BezierConnection(Couple.create(c,d),Couple.create(top,top.add(z.scale(4.0))),
            Couple.create(z,z.reverse()),Couple.create(up,up),true,false,WaterslideTrackMaterials.WATERSLIDE)
        for (p in listOf(start2,start2.south(4))) {
            test.setBlock(p.below(),Blocks.STONE)
            test.setBlock(p,ModBlocks.WATERSLIDE_ANCHOR)
        }
        fun anchors(p: BlockPos) = (level.getBlockEntity(p) as AnchorPeerCurveDataAccess).`waterparked$anchorPeerCurves`()
        anchors(c)[d] = curve
        anchors(d)[c] = curve.secondary()
        val source = add(type,1,.25f)
        val exit = add(type,2,.75f)
        exit.bind(SlideAttachmentEntry(type.id.toString(),c,d,type.site,.50f,270f))
        exit.attachment()!!.serverTick(level,exit)
        // A solid wall occupies the gap. The endpoint check must test both
        // openings but must never sweep across the skipped space.
        for (h in 1..2) test.setBlock(start.offset(2,h,0),Blocks.STONE)
        fun path(link: PortalLink) = PhysicsSlideTrajectoryBuilder.build(access,link.source.curve,true,.25f,
            link.source.frame.center.add(-.55,.0,.0),Vec3(22.0,.0,.31),.22,.24,.11)
        repeat(2) { flip ->
            val link = checkNotNull(SlidePortal.resolve(source))
            val ride = checkNotNull(path(link))
            val i = ride.passages.single()
            val before = ride.samples[i-1]
            val after = ride.samples[i]
            check(abs(before.speed-after.speed)<1e-7)
            check(link.transform.vector(before.tangent).distanceTo(after.tangent)<1e-7)
            check(after.tangent.z * (if (flip==0) 1 else -1) > .99)
            fun clear() = PhysicsSlideTrajectoryBuilder.passagesClear(access,ride,i-1,i,.22,.24,.12)
            check(clear())
            val gateBlock = BlockPos.containing(after.center)
            level.setBlockAndUpdate(gateBlock,Blocks.STONE.defaultBlockState())
            check(!clear()) { "A new obstruction was ignored by an existing trajectory" }
            check(PhysicsSlideTrajectoryBuilder.passagesClear(access,ride,i-2,i-1,.22,.24,.12))
            level.setBlockAndUpdate(gateBlock,Blocks.AIR.defaultBlockState())
            check(clear())
            val projection = checkNotNull(PortalPlayback.of(ride))
            check(projection.direction(before.tangent,.0,after.time).distanceTo(after.tangent)<1e-7)
            val packet = SlideBodyPortalPayload(713,link.source.frame.center,link.target.frame.center,
                link.transform.rotation(),List(6) { UUID(551L,it.toLong()) })
            val buf = RegistryFriendlyByteBuf(Unpooled.buffer(),level.registryAccess(),ConnectionType.NEOFORGE)
            try {
                SlideBodyPortalPayload.STREAM_CODEC.encode(buf,packet)
                val seen = SlideBodyPortalPayload.STREAM_CODEC.decode(buf)
                check(buf.readableBytes()==0 && seen.tick == packet.tick && seen.bodies == packet.bodies)
                check(seen.source == packet.source && seen.exit == packet.exit)
                check(abs(seen.rotation.dot(packet.rotation)-1.0)<1e-8)
            } finally { buf.release() }
            press(exit)
            check(!clear()) { "An old trajectory survived a reversed exit" }
        }
        val link = checkNotNull(SlidePortal.resolve(source))
        val blocked = BlockPos.containing(link.target.frame.center)
        level.setBlockAndUpdate(blocked,Blocks.STONE.defaultBlockState())
        check(path(link)?.passages.isNullOrEmpty()) { "An occupied exit let a rider enter a block" }
        level.setBlockAndUpdate(blocked,Blocks.AIR.defaultBlockState())
        level.setBlockAndUpdate(exit.blockPos,Blocks.AIR.defaultBlockState())
        check(path(link)?.passages.isNullOrEmpty()) { "Removed exit remained routable" }
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun linkedRaftAndMobSweeps(test: GameTestHelper) = lane(test) {
        val first = add(type,1,.25f,-2)
        val second = add(type,2,.75f,-2)
        second.attachment()!!.serverTick(level,second)
        val link = checkNotNull(SlidePortal.resolve(first))
        val point = link.source.frame.center.add(-.43,.0,.0)
        val velocity = Vec3(18.0,.0,.0)
        val builder = PhysicsSlideTrajectoryBuilder
        check(builder.prepareBuild(access,link.source.curve,true,.25f,point,velocity,.4,.5,worldChecks=false) == null)
        val vessel = checkNotNull(ModEntityTypes.INFLATABLE_BOAT_1X2.create(level))
        val hull = RaftClearance(vessel)
        val raft = checkNotNull(builder.build(access,link.source.curve,true,.25f,point,velocity,
            vessel.bbWidth.toDouble(),vessel.bbHeight.toDouble(),.45,feetOffset=vessel.slideCentreOffsetY(),raft=hull))
        val mob = checkNotNull(builder.build(access,link.source.curve,true,.25f,point,velocity,.4,.55,mob=true))
        for (path in listOf(raft,mob)) {
            val i = path.passages.single()
            val before = path.samples[i-1]
            val after = path.samples[i]
            check(after.time < .05 && abs(before.speed-after.speed)<1e-7)
            check(after.center.distanceTo(link.transform.point(before.center))<1e-6)
            check(builder.passagesClear(access,path,i-1,i,.4,.55,.275,if (path===raft) hull else null))
        }
        // A beam above an empty seat is safe, but it blocks a rider.
        val i = raft.passages.single()
        val roof = BlockPos.containing(raft.samples[i].center.add(.0,1.3,.0))
        level.setBlockAndUpdate(roof,Blocks.STONE.defaultBlockState())
        val occupied = RaftClearance(.5,listOf(RaftClearance.Head(Vec3(.0,1.5,.0),.28)))
        check(builder.passagesClear(access,raft,i-1,i,.4,.55,.275,hull))
        check(!builder.passagesClear(access,raft,i-1,i,.4,.55,.275,occupied))
        vessel.discard()
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun twoPortalsWithinOneGameTick(test: GameTestHelper) = lane(test) {
        val first = add(type,1,.2f,-2)
        val second = add(type,2,.45f,-2)
        val third = add(type,1,.55f,2)
        val fourth = add(type,2,.8f,2)
        second.attachment()!!.serverTick(level,second)
        third.attachment()!!.serverTick(level,third)
        val link = checkNotNull(SlidePortal.resolve(first))
        val start = link.source.frame.center.add(-.29,.0,.0)
        val ride = checkNotNull(PhysicsSlideTrajectoryBuilder.build(access,link.source.curve,true,.2f,
            start,Vec3(24.0,.0,.0),.28,.28))
        check(ride.passages.size == 2) { "Passages ${ride.passages}" }
        val (one,two) = ride.passages
        val t = ride.samples[two].time
        check(t < .05 && t > ride.samples[one].time)
        check(ride.sampleAt(t).index == two)
        check(PhysicsSlideTrajectoryBuilder.passagesClear(access,ride,0,two,.28,.28,.14))
        level.setBlockAndUpdate(fourth.blockPos,Blocks.AIR.defaultBlockState())
        check(PhysicsSlideTrajectoryBuilder.passagesClear(access,ride,0,one,.28,.28,.14))
        check(!PhysicsSlideTrajectoryBuilder.passagesClear(access,ride,0,two,.28,.28,.14))
    }

    @JvmStatic
    @GameTest(template = "pool_test", batch = "portals")
    fun rigidPortalMappingAndSweptApertures(test: GameTestHelper) {
        val random = Random(517384)
        fun v() = Vec3(random.nextDouble(-1.0,1.0),random.nextDouble(-1.0,1.0),random.nextDouble(-1.0,1.0))
        fun end(r: Double): PortalFrame {
            val n = v().normalize()
            val (lat,up) = SlideCurveGeometry.stableFrame(n)
            return PortalFrame(v().scale(2.8e7),lat,up,n,r)
        }
        repeat(256) {
            val a = end(2.0)
            val b = end(1.0)
            val tx = PortalTransform(a,b,it % 2 == 0)
            val spin = v().scale(22.0)
            val out = tx.vector(spin)
            check(abs(spin.length()-out.length()) < 1e-8)
            check(tx.rotation().transform(Vector3d(spin.x,spin.y,spin.z)).distance(out.x,out.y,out.z) < 1e-7)
            val p = a.center.add(a.offset(.55,-.4))
            check(tx.inverse().point(tx.point(p)).distanceTo(p) < 1e-7)
            val start = p.subtract(a.normal.scale(5.0))
            val finish = p.add(a.normal.scale(15.0))
            check(abs(tx.crossing(start,finish)!!-.25) < 1e-8)
            check(abs(tx.crossing(finish,start)!!-.75) < 1e-8)
            check(tx.crossing(start,finish,.4) == null)
            check(tx.crossing(p,finish) == null)
            check(tx.crossing(start,start.add(a.normal)) == null)
            check(!tx.contains(a.center.add(a.lateral.scale(1.1))))
        }
        test.succeed()
    }
}
