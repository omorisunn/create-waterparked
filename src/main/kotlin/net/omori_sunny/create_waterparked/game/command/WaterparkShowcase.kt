package net.omori_sunny.create_waterparked.game.command

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.coordinates.BlockPosArgument
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.GlowItemFrame
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.ChestBlockEntity
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.BlockSnapshot
import net.neoforged.neoforge.event.EventHooks
import net.neoforged.neoforge.event.level.BlockEvent
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.micro.MicroPartDef.*
import net.omori_sunny.create_waterparked.content.micro.MicroWaterparkBlockEntity
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModItems
import java.util.UUID

/** All operations run synchronously on the command's server thread. No chunk tickets or delayed fills. */
internal object WaterparkShowcase {
    private const val INITIAL = 2000
    private val console = UUID(0,0)
    private class Stop(val reason: String,val pos: BlockPos) : RuntimeException()
    private fun stop(reason: String,p: BlockPos): Nothing = throw Stop(reason,p.immutable())
    private fun xyz(p: BlockPos) = "${p.x} ${p.y} ${p.z}"
    private fun text(key: String,vararg args: Any) = Component.translatable("showcase.create_waterparked.$key",*args)

    fun command() = branch("showcase").apply {
        for (sub in listOf("check","status","remove")) then(branch(sub))
    }

    private fun branch(action: String) = Commands.literal(action).executes {
        execute(it.source,BlockPos.containing(it.source.position).offset(3,0,-6),action)
    }.then(Commands.argument("pos",BlockPosArgument.blockPos()).executes {
        execute(it.source,BlockPosArgument.getLoadedBlockPos(it,"pos"),action)
    })

    private fun execute(src: CommandSourceStack,origin: BlockPos,action: String): Int = try {
        val level = src.level
        val player = src.player
        if (player == null && src.source !== src.server || player != null &&
            (src.source !== player || !player.mayBuild() || player.isSpectator)) stop("denied",origin)
        val plan = ShowcasePlan(origin)
        val data = ShowcaseData.inLevel(level)
        val record = data[origin]
        if (record == null && (action == "status" || action == "remove")) stop("absent",origin)
        if (record != null && action == "remove" && player != null && record.getUUID("Owner") != player.uuid)
            stop("denied",origin)
        val inspect = record != null && action != "remove"
        preflight(src,plan,record == null,inspect)
        when {
            inspect -> status(src,plan)
            action == "remove" -> {
                val entities = verifyRemoval(src,plan,requireNotNull(record))
                clear(level,plan,plan.blocks.keys.toList(),entities,record.getUUID("Token"),rollback = false)
                data[origin] = null
                src.sendSuccess({ text("removed",xyz(origin)) },false)
            }
            action == "check" -> src.sendSuccess({ text("ready",xyz(origin)) },false)
            else -> {
                data[origin] = create(src,plan)
                src.sendSuccess({ text("created",xyz(origin)) },false)
                status(src,plan)
            }
        }
        1
    } catch (ex: Stop) {
        src.sendFailure(text(ex.reason,xyz(ex.pos))); 0
    } catch (ex: Exception) {
        CreateWaterparked.LOGGER.error("Showcase $action failed at $origin",ex)
        src.sendFailure(text("failed",xyz(origin))); 0
    }

    private fun preflight(src: CommandSourceStack,plan: ShowcasePlan,creating: Boolean,inspect: Boolean) {
        val level = src.level
        val player = src.player
        if (creating && level.dimensionType().ultraWarm()) stop("dry",plan.origin)
        for (p in BlockPos.betweenClosed(plan.origin,plan.at(19,8,12))) {
            if (!level.isLoaded(p) || !level.worldBorder.isWithinBounds(p)) stop("bounds",p)
            if (inspect) continue
            if (player != null && !level.mayInteract(player,p)) stop("denied",p)
            if ((creating || p !in plan.blocks) && (!level.getBlockState(p).`is`(Blocks.AIR) ||
                    !level.getFluidState(p).isEmpty || level.getBlockEntity(p) != null)) stop("occupied",p)
        }
        if (inspect) return
        for (p in plan.blocks.keys) for (d in Direction.entries) {
            val q = p.relative(d)
            if (plan.box.contains(q.x+.5,q.y+.5,q.z+.5)) continue
            if (!level.isLoaded(q)) stop("bounds",q)
            val neighbour = level.getBlockState(q)
            if (neighbour.hasBlockEntity() || neighbour.isSignalSource || neighbour.hasAnalogOutputSignal() ||
                !neighbour.fluidState.isEmpty || neighbour.`is`(Blocks.PISTON) || neighbour.`is`(Blocks.STICKY_PISTON))
                stop("occupied",q)
        }
        if (creating) level.getEntities(null,plan.box) { true }.firstOrNull()?.let { stop("occupied",it.blockPosition()) }
    }

    private fun handler(level: ServerLevel,pos: BlockPos) =
        level.getCapability(Capabilities.FluidHandler.BLOCK,pos,Direction.EAST) ?: stop("changed",pos)
    private fun host(level: ServerLevel,pos: BlockPos) =
        level.getBlockEntity(pos) as? MicroWaterparkBlockEntity ?: stop("changed",pos)
    private fun chest(level: ServerLevel,pos: BlockPos) =
        level.getBlockEntity(pos) as? ChestBlockEntity ?: stop("changed",pos)

    private fun create(src: CommandSourceStack,plan: ShowcasePlan): CompoundTag {
        val level = src.level
        val record = CompoundTag()
        val written = mutableListOf<BlockPos>()
        val placed = mutableListOf<Entity>()
        val token = UUID.randomUUID()
        record.putUUID("Owner",src.player?.uuid ?: console)
        record.putUUID("Token",token)
        record.putLong("Origin",plan.origin.asLong())
        val snapshots = plan.blocks.keys.map { BlockSnapshot.create(level.dimension(),level,it) }
        val items = plan.contents()
        try {
            for ((p,state) in plan.blocks) {
                if (!level.getBlockState(p).`is`(Blocks.AIR) || !level.setBlock(p,state,Block.UPDATE_ALL)) stop("occupied",p)
                written.add(p)
                level.getBlockEntity(p)?.let { it.persistentData.putUUID(ShowcaseData.MARKER,token); it.setChanged() }
                plan.hosts[p]?.let { if (!host(level,p).install(it)) stop("failed",p) }
            }
            for (p in plan.hosts.keys) host(level,p).refreshLinks()
            if (EventHooks.onMultiBlockPlace(src.player,snapshots,Direction.UP)) stop("denied",plan.origin)
            for (p in listOf(plan.mainTank.east(),plan.at(15,3,1))) {
                val inlet = level.getCapability(Capabilities.FluidHandler.BLOCK,p,Direction.WEST) ?: stop("failed",p)
                if (inlet.fill(FluidStack(Fluids.WATER,1),FluidAction.SIMULATE) != 1) stop("failed",p)
            }
            handler(level,plan.collector.west())
            handler(level,plan.collector)
            for (p in listOf(plan.mainTank,plan.supply)) {
                val tank = handler(level,p)
                if (!tank.getFluidInTank(0).isEmpty || tank.fill(FluidStack(Fluids.WATER,INITIAL),FluidAction.SIMULATE) != INITIAL ||
                    tank.fill(FluidStack(Fluids.WATER,INITIAL),FluidAction.EXECUTE) != INITIAL) stop("failed",p)
            }
            val box = chest(level,plan.chest)
            if (!box.isEmpty) stop("occupied",plan.chest)
            for ((i,stack) in items.withIndex()) {
                box.setItem(i,stack.copy()); record.put("Item$i",stack.save(level.registryAccess()))
            }
            box.setChanged()
            for ((i,p) in plan.framePositions.withIndex()) {
                val frame = GlowItemFrame(level,p,Direction.SOUTH)
                frame.setItem(items[i].copy(),false)
                if (!frame.survives() || !level.addFreshEntity(frame)) stop("failed",p)
                placed.add(frame); record.putUUID("Frame$i",frame.uuid)
            }
            val top = plan.at(15,2,7)
            val y = top.y+level.getFluidState(top).getHeight(level,top)-.02
            val boat = ModItems.INFLATABLE_BOAT_2X2.createBoat(level)
            boat.color = DyeColor.RED.textureDiffuseColor
            boat.moveTo(plan.origin.x+15.5,y,plan.origin.z+7.0,0f,0f)
            if (!level.noCollision(boat,boat.boundingBox) || !level.addFreshEntity(boat)) stop("failed",top)
            placed.add(boat); record.putUUID("Boat",boat.uuid)
            record.put("Hull",boat.createItemStack().save(level.registryAccess()))
            val blocks = CompoundTag()
            for (p in plan.blocks.keys) {
                if (!owned(level,plan,p,token)) stop("changed",p)
                blocks.put(p.asLong().toString(),ShowcaseData.describe(level,p))
            }
            record.put("Blocks",blocks)
            return record
        } catch (failure: Exception) {
            clear(level,plan,written,placed,token,rollback = true)
            throw failure
        }
    }

    private fun verifyRemoval(src: CommandSourceStack,plan: ShowcasePlan,record: CompoundTag): List<Entity> {
        val level = src.level
        val blocks = record.getCompound("Blocks")
        if (record.getLong("Origin") != plan.origin.asLong() || blocks.allKeys.size != plan.blocks.size) stop("changed",plan.origin)
        for (p in plan.blocks.keys) {
            if (blocks.getCompound(p.asLong().toString()) != ShowcaseData.describe(level,p)) stop("changed",p)
            src.player?.let {
                if (NeoForge.EVENT_BUS.post(BlockEvent.BreakEvent(level,p,level.getBlockState(p),it)).isCanceled) stop("denied",p)
            }
        }
        val motor = level.getBlockEntity(plan.motor) as? CreativeMotorBlockEntity ?: stop("changed",plan.motor)
        if (motor.generatedSpeed.value != CreativeMotorBlockEntity.DEFAULT_SPEED) stop("changed",plan.motor)
        for (p in plan.tanks) {
            val fluid = handler(level,p).getFluidInTank(0)
            if (!fluid.isEmpty && (fluid.fluid !== Fluids.WATER || !fluid.isComponentsPatchEmpty || fluid.amount > INITIAL)) stop("changed",p)
        }
        fun original(key: String) = ItemStack.parseOptional(level.registryAccess(),record.getCompound(key))
        val box = chest(level,plan.chest)
        if (box.hasCustomName()) stop("changed",plan.chest)
        for (i in 0 until box.containerSize) {
            val stack = box.getItem(i)
            val old = original("Item$i")
            if (!stack.isEmpty && (stack.count > old.count || !ItemStack.isSameItemSameComponents(stack,old))) stop("changed",plan.chest)
        }
        val entities = mutableListOf<Entity>()
        for ((i,p) in plan.framePositions.withIndex()) {
            val frame = level.getEntity(record.getUUID("Frame$i")) as? GlowItemFrame ?: stop("changed",p)
            if (frame.pos != p || frame.direction != Direction.SOUTH || frame.rotation != 0 || frame.hasCustomName() ||
                !ItemStack.matches(frame.item,original("Item$i"))) stop("changed",p)
            entities.add(frame)
        }
        val boat = level.getEntity(record.getUUID("Boat")) as? InflatableBoat2x2Entity ?: stop("changed",plan.origin)
        if (boat.isVehicle || boat.isPassenger || boat.hasCustomName() || !plan.box.contains(boat.position()) ||
            !ItemStack.matches(boat.createItemStack(),original("Hull"))) stop("changed",boat.blockPosition())
        entities.add(boat)
        level.getEntities(null,plan.box) { it !in entities }.firstOrNull()?.let { stop("occupied",it.blockPosition()) }
        return entities
    }

    private fun owned(level: ServerLevel,plan: ShowcasePlan,p: BlockPos,token: UUID): Boolean {
        val state = level.getBlockState(p)
        if (state.block !== plan.blocks.getValue(p).block) return false
        if (!state.hasBlockEntity()) return true
        val data = level.getBlockEntity(p)?.persistentData ?: return false
        return data.hasUUID(ShowcaseData.MARKER) && data.getUUID(ShowcaseData.MARKER) == token
    }

    private fun clear(level: ServerLevel,plan: ShowcasePlan,written: List<BlockPos>,entities: List<Entity>,token: UUID,rollback: Boolean) {
        // A protection callback may itself have changed a block. Never delete someone else's replacement.
        val changed = written.firstOrNull { !owned(level,plan,it,token) }
        if (changed != null && !rollback) stop("changed",changed)
        entities.asReversed().forEach { it.discard() }
        var failed = changed
        for (p in written.asReversed()) {
            if (!owned(level,plan,p,token)) { failed = p; continue }
            when (val be = level.getBlockEntity(p)) {
                is ChestBlockEntity -> be.clearContent()
                is MicroWaterparkBlockEntity -> be.clearSilently()
            }
            val flags = Block.UPDATE_CLIENTS or Block.UPDATE_SUPPRESS_DROPS or Block.UPDATE_KNOWN_SHAPE
            if (!level.setBlock(p,Blocks.AIR.defaultBlockState(),flags)) failed = p
        }
        failed?.let { stop("changed",it) }
    }

    private fun status(src: CommandSourceStack,plan: ShowcasePlan) {
        val level = src.level
        val tank = handler(level,plan.mainTank).getFluidInTank(0).amount
        var total = tank; var lost = 0L; var added = 0L; var returned = 0L
        var shower = 0; var fountain = 0; var phase = "–"; var bucket = 0; var wheel = 0.0; var dumped = 0L
        for (p in plan.mainHosts) host(level,p).grid.each { _,c ->
            total += c.water; lost += c.spilled; added += c.splashedIn
            when (c.part) {
                RETURN_DRAIN -> returned += c.throughput
                SHOWERHEAD -> shower = c.flow
                FOUNTAIN_NOZZLE -> fountain = c.flow
                TIPPING_BUCKET -> { phase = c.phase.name; bucket = c.water; dumped = c.throughput }
                SPLASH_WHEEL -> wheel = c.speed/1000.0
                else -> Unit
            }
        }
        val sample = host(level,plan.sample).grid.occupied.countOneBits()
        val rpm = (level.getBlockEntity(plan.pump) as? KineticBlockEntity)?.speed ?: 0f
        val output = handler(level,plan.collector).getFluidInTank(0).amount
        src.sendSuccess({ text("balance",xyz(plan.origin),total,tank,returned,added,lost,total-INITIAL-added+lost) },false)
        src.sendSuccess({ text("flow",shower,fountain,phase,bucket,dumped,wheel,sample,rpm,output) },false)
    }
}
