package net.omori_sunny.create_waterparked.content.parkwork

import com.simibubi.create.AllItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerPlayer
import net.omori_sunny.create_waterparked.network.SpringboardEndPayload
import net.omori_sunny.create_waterparked.network.SpringboardPosePayload
import net.neoforged.neoforge.common.util.FakePlayer
import net.neoforged.neoforge.network.PacketDistributor
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.BucketItem
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.properties.BedPart
import net.minecraft.world.level.block.state.properties.BlockStateProperties.BED_PART
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.gameevent.GameEvent
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.tick.PlayerTickEvent
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.pool.BrassSpringboardBlock
import net.omori_sunny.create_waterparked.content.pool.SpringboardFlight
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Three points on a continuous power curve. The old pool dimensions are
 * useful for sizing the Ponder examples, never for deciding who may jump. */
internal data class DiveArc(val forward: Double, val lift: Double, val rows: Int, val height: Int) {
    companion object {
        private val arcs = arrayOf(
            arrayOf(DiveArc(.352,.40,4,4),DiveArc(.4455,.49,5,5),DiveArc(.539,.60,6,5)),
            arrayOf(DiveArc(.374,.47,4,4),DiveArc(.4785,.59,5,5),DiveArc(.616,.71,6,6)),
            arrayOf(DiveArc(.517,.55,4,4),DiveArc(.649,.67,5,5),DiveArc(.770,.79,7,6)),
            arrayOf(DiveArc(.550,.59,4,5),DiveArc(.726,.72,6,6),DiveArc(.869,.85,8,7))
        )
        fun dryRows(span: Int) = if (span < 2) 1 else 2
        fun of(span: Int, band: Int) = arcs[span][band-1]

        fun charged(span: Int, power: Double): DiveArc {
            val t = power.coerceIn(.0,1.0)*2
            val i = t.toInt()
            val a = arcs[span][i]
            if (t == i.toDouble()) return a
            val b = arcs[span][i+1]
            return b.copy(forward = a.forward+(b.forward-a.forward)*(t-i), lift = a.lift+(b.lift-a.lift)*(t-i))
        }
    }
}

/** Server-only, non-persistent visual state. The deck shows the leading
 * rider. Every rider has a separate release time, including in multiplayer. */
internal class DiveAim {
    private val riders = WeakHashMap<Player,Long>()
    var start: Long? = null
        private set

    fun set(player: Player, time: Long?): Boolean {
        val before = start
        if (time == null) riders.remove(player) else riders[player] = time
        start = riders.values.minOrNull()
        return before != start
    }

    companion object {
        const val FULL = 20
        // The existing control field uses zero for idle and one for a held full charge.
        const val LIMIT = FULL+1
        fun marker(age: Double) = (age/FULL).coerceIn(.0,1.0)
        fun remaining(age: Long) = (LIMIT-age).coerceIn(1L,LIMIT.toLong()).toInt()
    }
}

internal object DivingPlatform {
    private const val EPS = .001
    private const val BRASS = -1

    // The transient gauge identifies the exact hydraulic mechanism. Replacing,
    // reloading or turning it between press and release invalidates the charge.
    private data class Deck(val root: BlockPos, val face: Direction, val span: Int,
                            val slot: Int = -1, val gauge: DiveAim? = null)
    enum class Action { ENTER, CHARGE, RELEASE, CANCEL }
    private class Charge(level: Level, val deck: Deck, val id: Int) {
        val world = WeakReference(level)
        var start: Long? = null
    }

    // Each map belongs to exactly one logical thread, even on an integrated server.
    private val serverCharges = WeakHashMap<Player,Charge>()
    private val localCharges = WeakHashMap<Player,Charge>()

    // These other fixtures still use a hand interaction.
    fun freeHand(player: Player): Boolean {
        if (!player.mainHandItem.isEmpty && !player.offhandItem.isEmpty) return false
        val other = if (player.mainHandItem.isEmpty) player.offhandItem else player.mainHandItem
        return other.isEmpty || (other.item !is BlockItem && other.item !is BucketItem &&
            other.item !is MicroPartItem && !AllItems.WRENCH.isIn(other))
    }

    private fun charges(player: Player) = if (player.level().isClientSide) localCharges else serverCharges

    fun session(player: Player): Int? = charges(player)[player]?.id

    /** Capture the supporting head once when a pose starts. Its companion
     * foot is a valid start as well. No per-frame block or player scan. */
    fun brassTip(player: Player): BlockPos? =
        (charges(player)[player]?.deck ?: supportingDeck(player))?.takeIf { it.span == BRASS }?.root

    // Both halves of a board operate the same tip. An eight-tick contact
    // check cannot see a charged rider standing on the fixed half.
    fun chargingTip(level: ServerLevel, tip: BlockPos): Boolean = serverCharges.values.any {
        it.start != null && it.deck.span == BRASS && it.deck.root == tip && it.world.get() === level
    }

    data class Target(val feet: Vec3, val yaw: Float)

    /** Center the rider on the front lane of the actual support. Micro
     * mechanisms sharing a host have nine distinct horizontal targets. */
    fun target(player: Player): Target? {
        val deck = charges(player)[player]?.deck ?: return null
        val root = deck.root
        val forward = maxOf(0, deck.span - 1) * .5
        val x = if (deck.slot >= 0) (deck.slot % 3 + .5) / 3 else .5 + deck.face.stepX * forward
        val z = if (deck.slot >= 0) (deck.slot / 3 % 3 + .5) / 3 else .5 + deck.face.stepZ * forward
        return Target(Vec3(root.x + x, player.y, root.z + z), deck.face.toYRot())
    }

    private fun deck(player: Player): Deck? = if (player.isAlive && !player.isRemoved && !player.isSpectator &&
        !player.isPassenger && player.onGround()) supportingDeck(player) else null

    private fun Charge.matches(player: Player) = world.get() === player.level() && deck == deck(player)

    private fun Charge.pose(player: Player, action: Action, self: Boolean = false) {
        if (player !is ServerPlayer || player is FakePlayer || player.connection == null) return
        val packet = snapshot(player, action)
        if (self) PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, packet)
        else PacketDistributor.sendToPlayersTrackingEntity(player, packet)
    }

    private fun Charge.snapshot(player: Player, action: Action): SpringboardPosePayload {
        val age = start?.let { player.level().gameTime - it } ?: 0L
        return SpringboardPosePayload(player.id, id, action, age.coerceIn(0L, DiveAim.FULL.toLong()).toInt())
    }

    fun beginTracking(event: PlayerEvent.StartTracking) {
        val target = event.target as? ServerPlayer ?: return
        val viewer = event.entity as? ServerPlayer ?: return
        val charge = serverCharges[target] ?: return
        val action = if (charge.start == null) Action.ENTER else Action.CHARGE
        PacketDistributor.sendToPlayer(viewer, charge.snapshot(target, action))
    }

    fun tick(event: PlayerTickEvent.Post) {
        val player = event.entity
        if (player !is ServerPlayer) return
        val charge = serverCharges[player] ?: return
        if (charge.matches(player)) return
        serverCharges.remove(player)
        charge.visual(player,null)
        charge.pose(player, Action.CANCEL)
        PacketDistributor.sendToPlayer(player,SpringboardEndPayload(charge.id))
    }

    fun logout(event: PlayerEvent.PlayerLoggedOutEvent) {
        val player = event.entity
        serverCharges.remove(player)?.visual(player,null)
    }

    fun localProgress(player: Player, partialTick: Float): Float? {
        val charge = localCharges[player] ?: return null
        if (charge.world.get() !== player.level()) return null
        val start = charge.start ?: return 0f
        return DiveAim.marker((player.level().gameTime-start).toDouble()+partialTick).toFloat()
    }

    /** ENTER and CANCEL are the two edges of the sneak toggle. Only CHARGE
     * starts the clock. The server independently resolves the player's support
     * and measures elapsed ticks. No coordinates or power come from a packet. */
    @JvmStatic
    fun input(player: Player, id: Int, action: Action, now: Long): Boolean {
        val charges = charges(player)
        val old = charges[player]
        val level = player.level()
        if (action == Action.ENTER && old?.id != id) {
            charges.remove(player)?.let {
                it.visual(player,null)
                it.pose(player, Action.CANCEL)
            }
            val support = deck(player) ?: return false
            charges[player] = Charge(level,support,id).also { it.pose(player, Action.ENTER) }
            return true
        }
        if (old == null || old.id != id) return false
        if (action == Action.CANCEL || !old.matches(player)) {
            charges.remove(player)
            old.visual(player,null)
            old.pose(player, Action.CANCEL, self = action == Action.RELEASE)
            return action == Action.CANCEL
        }
        when (action) {
            Action.CHARGE -> if (old.start == null) {
                old.start = now
                old.visual(player,now)
                old.pose(player, Action.CHARGE)
            }
            Action.RELEASE -> {
                // Remove before writing any block state. A repeated release
                // cannot spend water twice or fire a subsequent session.
                charges.remove(player)
                old.visual(player,null)
                val start = old.start
                if (start == null || now < start) {
                    old.pose(player, Action.CANCEL, self = true)
                    return false
                }
                if (level is ServerLevel) {
                    val fired = launch(level,player,old.deck,DiveAim.marker((now-start).toDouble()))
                    old.pose(player, if (fired) Action.RELEASE else Action.CANCEL, self = true)
                }
            }
            else -> Unit
        }
        return true
    }

    private fun Charge.visual(player: Player, time: Long?) {
        val level = world.get() as? ServerLevel ?: return
        if (deck.span == BRASS) {
            if (time != null && level.isLoaded(deck.root))
                (level.getBlockState(deck.root).block as? BrassSpringboardBlock)?.press(level,deck.root,deck.face)
            return
        }
        val gauge = deck.gauge ?: return
        if (!gauge.set(player,time) || !level.isLoaded(deck.root)) return
        if (deck.slot < 0) {
            level.machine(deck.root)?.takeIf { it.cycle.dive === gauge }?.syncDive(level)
        } else {
            val host = level.getBlockEntity(deck.root) as? MicroWaterparkBlockEntity ?: return
            if (!host.isRemoved && host.grid[deck.slot]?.dive === gauge) host.sync(level,true)
        }
    }

    /** A short vertical collision query covers heels over an edge, the two
     * halves of a springboard, outer fixture cells and individual micro parts.
     * Never scan the flight path, the landing pool or the space overhead. */
    private fun supportingDeck(player: Player): Deck? {
        val level = player.level()
        val box = player.boundingBox
        val y = Mth.floor(box.minY-EPS)
        var best: Deck? = null
        var distance = Double.POSITIVE_INFINITY
        fun nearer(x: Double, z: Double): Boolean {
            val dx = player.x-x
            val dz = player.z-z
            val d = dx*dx+dz*dz
            if (d >= distance) return false
            distance = d
            return true
        }
        for (x in Mth.floor(box.minX)..Mth.floor(box.maxX)) for (z in Mth.floor(box.minZ)..Mth.floor(box.maxZ)) {
            val pos = BlockPos(x,y,z)
            if (!level.isLoaded(pos)) continue
            val state = level.getBlockState(pos)
            val block = state.block
            if (block !is BrassSpringboardBlock && block !is FixtureBlock && block !is FixtureFrame &&
                block !is MicroWaterparkBlock) continue
            val probe = box.move(-x.toDouble(),EPS-y,-z.toDouble())
            fun touched(shape: VoxelShape) = shape.collide(Direction.Axis.Y,probe,-2*EPS) > -2*EPS
            when (block) {
                is MicroWaterparkBlock -> {
                    val host = level.getBlockEntity(pos) as? MicroWaterparkBlockEntity ?: continue
                    if (host.isRemoved || host.readOnly) continue
                    val layer = Mth.floor((box.minY-EPS-y)*3).coerceIn(0,2)
                    for (slot in layer*9 until layer*9+9) {
                        val cell = host.grid[slot] ?: continue
                        if (cell.part != MicroPartDef.DIVING_PLATFORM ||
                            !touched(MicroFixtureCollision.cellShape(slot,cell)) ||
                            !nearer(x+(slot%3+.5)/3,z+(slot/3%3+.5)/3)) continue
                        val gauge = if (level.isClientSide) null else cell.dive ?: DiveAim().also { cell.dive = it }
                        best = Deck(pos,cell.face.direction,0,slot,gauge)
                    }
                }
                is BrassSpringboardBlock -> {
                    if (!touched(state.getCollisionShape(level,pos))) continue
                    val face = state.getValue(HORIZONTAL_FACING)
                    val tip = if (state.getValue(BED_PART) == BedPart.HEAD) pos else pos.relative(face)
                    if (nearer(x+.5,z+.5)) best = Deck(tip,face,BRASS)
                }
                else -> {
                    val root = if (block is FixtureFrame) block.owner(level,pos,state) ?: continue else pos
                    val work = level.machine(root) ?: continue
                    if (work.spec.kind != WorkKind.DIVING_PLATFORM || !touched(state.getCollisionShape(level,pos)) ||
                        !nearer(x+.5,z+.5)) continue
                    val cycle = work.cycle
                    val gauge = if (level.isClientSide) null else cycle.dive ?: DiveAim().also { cycle.dive = it }
                    best = Deck(root,work.facing,work.spec.size.span,gauge=gauge)
                }
            }
        }
        return best
    }

    private fun launch(world: ServerLevel, player: Player, deck: Deck, power: Double): Boolean {
        val root = deck.root
        if (!world.isLoaded(root)) return false
        val face = deck.face
        val velocity = if (deck.span == BRASS) {
            val board = world.getBlockState(root).block as? BrassSpringboardBlock ?: return false
            if (!board.rebound(world,root,face)) return false
            SpringboardFlight.impulse(face,power)
        } else {
            if (!discharge(world,deck)) return false
            val arc = DiveArc.charged(deck.span,power)
            net.minecraft.world.phys.Vec3(face.stepX*arc.forward,arc.lift,face.stepZ*arc.forward)
        }
        player.deltaMovement = velocity
        player.hasImpulse = true
        player.hurtMarked = true
        if (deck.span == BRASS) world.playSound(null,root,SoundEvents.SLIME_BLOCK_FALL,SoundSource.BLOCKS,.8f,1.6f)
        else world.playSound(null,root,SoundEvents.GENERIC_SPLASH,SoundSource.BLOCKS,.65f,1.28f-.24f*power.toFloat())
        world.gameEvent(player,GameEvent.ENTITY_ACTION,root)
        return true
    }

    private fun discharge(world: ServerLevel, deck: Deck): Boolean {
        if (deck.slot < 0) {
            val work = world.machine(deck.root) ?: return false
            val cycle = work.cycle
            if (cycle.dive !== deck.gauge || work.facing != deck.face) return false
            if (!cycle.launchDive()) return false
            work.changed()
        } else {
            val host = world.getBlockEntity(deck.root) as? MicroWaterparkBlockEntity ?: return false
            val cell = host.grid[deck.slot] ?: return false
            if (host.isRemoved || host.readOnly || cell.dive !== deck.gauge || cell.face.direction != deck.face) return false
            if (!cell.launchDive()) return false
            host.setChanged()
            MicroWaterWorld.wake(world,deck.root)
        }
        return true
    }
}
