package net.omori_sunny.create_waterparked.content.attachment.portal

import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Block
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.*
import net.omori_sunny.create_waterparked.content.attachment.logistics.AttachmentAccess
import net.omori_sunny.create_waterparked.game.physics.SLIDE_WALL_THICKNESS

/** The invisible aperture is drawn by the world renderer, never by a rotating part. */
internal class PortalProvider : SlideAttachmentModelProvider() {
    override fun boundingBox(ctx: SlideAttachmentModelContext) =
        ctx.localAABB(-.25,-.0625,-.0625,.25,.0625,.0625)
}

internal class PortalEnd(val host: SlideAttachmentBlockEntity, val curve: BezierConnection,
                         val t: Float, val frame: PortalFrame) {
    val a get() = curve.bePositions.first
    val b get() = curve.bePositions.second
}

internal class PortalLink(val source: PortalEnd, val target: PortalEnd, val transform: PortalTransform) {
    fun reverse() = PortalLink(target,source,transform.inverse())
}

/**
 * Only adjacent hosts can form a pair. Store reciprocal faces, never arbitrary
 * coordinates. Existing pairs survive a third neighbour, reload and translation.
 * Neither matching nor looking up a link asks the server to load a chunk.
 */
internal class SlidePortal(type: SlideAttachmentType, entry: SlideAttachmentEntry) : SlideAttachment(type,entry) {
    private var firstTick = true
    private val face get() = faces.getOrNull(data.getInt(FACE)-1)
    private val flipped get() = data.getBoolean(FLIP)
    private val oneWay get() = data.getInt(ONE_WAY)

    override fun serverTick(level: ServerLevel, sab: SlideAttachmentBlockEntity) {
        if (firstTick || (level.gameTime + sab.blockPos.asLong()) % 10 == 0L) match(level,sab)
        firstTick = false
    }

    private fun assign(host: SlideAttachmentBlockEntity, side: Direction?) {
        if (side == face) return
        if (side == null) {
            data.remove(FACE)
            data.remove(ONE_WAY)
        } else data.putInt(FACE,side.ordinal+1)
        host.notifyBlockUpdated()
        (host.level as? ServerLevel)?.let(SlideAttachmentManager::portalChanged)
    }

    private fun match(level: ServerLevel, host: SlideAttachmentBlockEntity) {
        val current = face
        if (current != null) {
            if (!level.isLoaded(host.blockPos.relative(current))) return
            val other = peer(host)
            if (other != null) {
                // Repair old saves whose bases predate the connection state.
                displayPair(host,other)
                return
            }
            assign(host,null)
        }
        for (dir in faces) {
            val other = neighbor(host,dir) ?: continue
            val portal = other.attachment() as? SlidePortal ?: continue
            if (portal.face != null && portal.face != dir.opposite) continue
            if (!SlideAttachmentManager.connected(level,other)) continue
            if (Sable.HELPER.getContaining(host) !== Sable.HELPER.getContaining(other)) continue
            assign(host,dir)
            portal.assign(other,dir.opposite)
            displayPair(host,other)
            return
        }
        display(host,PortalConnection.UNPAIRED)
    }

    /** A real block replacement unpairs the surviving base right away.
     * A chunk unloading must leave its peer's stored face alone. */
    fun detach(host: SlideAttachmentBlockEntity) {
        val other = peer(host) ?: return
        (other.attachment() as SlidePortal).assign(other,null)
        display(other,PortalConnection.UNPAIRED)
    }

    private fun display(host: SlideAttachmentBlockEntity, mode: PortalConnection) {
        val state = host.blockState
        val property = PortalAttachmentBlock.CONNECTION
        if (state.getValue(property) == mode) return
        host.level?.setBlock(host.blockPos,state.setValue(property,mode),Block.UPDATE_CLIENTS)
    }

    private fun displayPair(host: SlideAttachmentBlockEntity, other: SlideAttachmentBlockEntity) {
        val mode = connection(other)
        display(host,mode)
        display(other,mode)
    }

    fun adjust(level: ServerLevel, host: SlideAttachmentBlockEntity, player: Player) {
        data.putBoolean(FLIP,!flipped)
        host.notifyBlockUpdated()
        SlideAttachmentManager.portalChanged(level)
        peer(host)?.let { displayPair(host,it) }
    }

    /** Only the entrance carries a signed direction. Moving the entrance to
     * its mate updates both existing BE tags and invalidates predicted rides. */
    fun cycleAccess(level: ServerLevel, host: SlideAttachmentBlockEntity, other: SlideAttachmentBlockEntity) {
        val remote = other.attachment() as SlidePortal
        when (oneWay) {
            1 -> data.putByte(ONE_WAY,-1)
            -1 -> data.remove(ONE_WAY)
            else -> data.putByte(ONE_WAY,1)
        }
        host.notifyBlockUpdated()
        if (remote.oneWay != 0) {
            remote.data.remove(ONE_WAY)
            other.notifyBlockUpdated()
        }
        SlideAttachmentManager.portalChanged(level)
    }

    private fun connection(peer: SlideAttachmentBlockEntity): PortalConnection =
        if (flipped != (peer.attachment() as SlidePortal).flipped) PortalConnection.REVERSE else PortalConnection.FORWARD

    override fun addToGoggleTooltip(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>,
                                    isPlayerSneaking: Boolean) {
        val mode = sab.blockState.getValue(PortalAttachmentBlock.CONNECTION)
        LangBuilder(CreateWaterparked.ID).translate("portal." + mode.serializedName)
            .style(if (mode == PortalConnection.UNPAIRED) ChatFormatting.GRAY else ChatFormatting.AQUA)
            .forGoggles(tooltip,1)
        val other = peer(sab)?.attachment() as? SlidePortal ?: return
        val key = when (PortalAccess.of(oneWay,other.oneWay)) {
            PortalAccess.FORWARD -> "entrance_forward"
            PortalAccess.BACKWARD -> "entrance_backward"
            PortalAccess.EXIT_FORWARD, PortalAccess.EXIT_BACKWARD -> "exit_only"
            else -> return
        }
        LangBuilder(CreateWaterparked.ID).translate("portal.$key").style(ChatFormatting.GOLD).forGoggles(tooltip,1)
    }

    companion object {
        private const val FACE = "PortalFace"
        private const val FLIP = "PortalFlip"
        private const val ONE_WAY = "PortalOneWay"
        private val faces = Direction.values()

        private fun neighbor(host: SlideAttachmentBlockEntity, side: Direction): SlideAttachmentBlockEntity? {
            val pos = host.blockPos.relative(side)
            val level = host.level ?: return null
            if (!level.isLoaded(pos)) return null
            val other = level.getBlockEntity(pos) as? SlideAttachmentBlockEntity ?: return null
            return other.takeIf { !it.isRemoved && it.type() === ModSlideAttachments.PORTAL }
        }

        fun peer(host: SlideAttachmentBlockEntity): SlideAttachmentBlockEntity? {
            val dir = (host.attachment() as? SlidePortal)?.face ?: return null
            return neighbor(host,dir)?.takeIf { (it.attachment() as? SlidePortal)?.face == dir.opposite }
        }

        private fun end(host: SlideAttachmentBlockEntity): PortalEnd? {
            val level = host.level ?: return null
            val e = host.entry ?: return null
            if (host.isRemoved || !level.isLoaded(host.blockPos) || level.getBlockEntity(host.blockPos) !== host) return null
            val point = SlideAttachmentPos(e.curveA,e.curveB,e.site,e.t,e.angle)
            val r = AttachmentAccess.resolve(level,ModSlideAttachments.PORTAL,point,host.blockPos,host) ?: return null
            val ctx = r.context
            val center = r.center
            val radius = ctx.baseRadius - SLIDE_WALL_THICKNESS
            if (radius <= .0 || !radius.isFinite() || !center.lengthSqr().isFinite() ||
                ctx.tangent.lengthSqr() !in .99..1.01 || ctx.up.lengthSqr() !in .99..1.01 ||
                ctx.lateral.lengthSqr() !in .99..1.01) return null
            return PortalEnd(host,r.curve,e.t,PortalFrame(center,ctx.lateral,ctx.up,ctx.tangent,radius,ctx.sectionRadii,ctx.sectorConfig))
        }

        fun resolve(host: SlideAttachmentBlockEntity): PortalLink? {
            val other = peer(host) ?: return null
            if (Sable.HELPER.getContaining(host) !== Sable.HELPER.getContaining(other)) return null
            val a = end(host) ?: return null
            val b = end(other) ?: return null
            if (a.frame.center.distanceToSqr(b.frame.center) < .25*.25) return null
            val local = host.attachment() as SlidePortal
            val remote = other.attachment() as SlidePortal
            val access = PortalAccess.of(local.oneWay,remote.oneWay) ?: return null
            return PortalLink(a,b,PortalTransform(a.frame,b.frame,local.flipped != remote.flipped,access))
        }
    }
}
