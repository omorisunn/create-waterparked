package net.omori_sunny.create_waterparked.network.flow

import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.minecraft.core.RegistryAccess
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.network.connection.ConnectionType
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import java.util.concurrent.atomic.AtomicReference

/** Geometry travels with its field: a late/unloaded anchor must not change s or the primary basis. */
class ReplicatedEdge private constructor(
    val field: SlideSurfaceField, val frames: List<Frame>, val config: WaterslideSectorConfig?, val prefix: DoubleArray
) {
    constructor(field: SlideSurfaceField, frames: List<Frame>, config: WaterslideSectorConfig?) :
        this(field, frames, config, DoubleArray(frames.size).also { p ->
            for (i in 1 until frames.size) p[i] = p[i-1] + frames[i-1].center.distanceTo(frames[i].center)
        })

    /** Used only while synchronously encoding an immutable server snapshot. */
    internal constructor(field: SlideSurfaceField, frozen: FrozenEdge) :
        this(field, frozen.frames, frozen.sectors, frozen.arc)
}

internal object FlowWire {
    fun space(b: RegistryFriendlyByteBuf, k: FlowSpaceKey.World) {
        b.writeLong(k.epoch); b.writeUtf(k.dimension.toString(), 256)
        when (k) {
            is FlowSpaceKey.Main -> b.writeByte(0)
            is FlowSpaceKey.SubLevel -> { b.writeByte(1); b.writeUUID(k.uuid) }
            is FlowSpaceKey.Contraption -> { b.writeByte(2); b.writeUUID(k.contraptionId); b.writeLong(k.generation) }
        }
    }
    fun space(b: RegistryFriendlyByteBuf): FlowSpaceKey.World {
        val epoch = b.readLong(); val id = net.minecraft.resources.ResourceLocation.parse(b.readUtf(256))
        return when (b.readUnsignedByte().toInt()) {
            0 -> FlowSpaceKey.Main(epoch, id)
            1 -> FlowSpaceKey.SubLevel(epoch, id, b.readUUID())
            2 -> FlowSpaceKey.Contraption(epoch, id, b.readUUID(), b.readLong())
            else -> error("Unknown flow space")
        }
    }
    private fun RegistryFriendlyByteBuf.key(e: SlideEdgeKey) { writeLong(e.primaryStart); writeLong(e.primaryEnd); writeVarInt(e.branch) }
    private fun RegistryFriendlyByteBuf.key(k: FlowSpaceKey.World) = SlideEdgeKey(k, readLong(), readLong(), readVarInt())
    private fun RegistryFriendlyByteBuf.count(limit: Int) = readVarInt().also { require(it in 0..limit && it <= readableBytes()) }
    private fun RegistryFriendlyByteBuf.vec() = Vec3(readDouble(), readDouble(), readDouble()).also { require(it.lengthSqr().isFinite()) }
    private fun RegistryFriendlyByteBuf.vec(v: Vec3) { writeDouble(v.x); writeDouble(v.y); writeDouble(v.z) }
    fun RegistryFriendlyByteBuf.optional(v: Vec3?) { writeBoolean(v != null); if (v != null) vec(v) }
    fun RegistryFriendlyByteBuf.optional() = if (readBoolean()) vec() else null
    private fun RegistryFriendlyByteBuf.frame(f: FlowFrame) { vec(f.center); vec(f.tangent); vec(f.left); vec(f.up) }
    private fun RegistryFriendlyByteBuf.frame() = FlowFrame(vec(), vec(), vec(), vec())
    private fun RegistryFriendlyByteBuf.section(s: SurfaceCrossSection) {
        writeDouble(s.s); writeDouble(s.centerAngle); writeDouble(s.halfAngle); writeDouble(s.surfaceRadius); writeDouble(s.wallClearance)
        writeDouble(s.speed); writeDouble(s.slope); writeDouble(s.bankIntensity); writeBoolean(s.clippedLeft); writeBoolean(s.clippedRight)
        writeDouble(s.thickness); writeDouble(s.travelTime)
    }
    private fun RegistryFriendlyByteBuf.section() = SurfaceCrossSection(readDouble(), readDouble(), readDouble(), readDouble(),
        readDouble(), readDouble(), readDouble(), readDouble(), readBoolean(), readBoolean(), readDouble(), readDouble())
    fun fluid(b: RegistryFriendlyByteBuf, f: SlideFluidSpec) = with(b) {
        val start = writerIndex()
        FluidStack.STREAM_CODEC.encode(this, f.stack)
        require(writerIndex() - start <= 128 * 1024)
        writeEnum(f.category); writeVarInt(f.viscosity); writeVarInt(f.temperature); writeByte(f.lightLevel); writeDouble(f.speedFactor)
        Unit
    }
    fun fluid(b: RegistryFriendlyByteBuf): SlideFluidSpec = with(b) {
        val start = readerIndex()
        val stack = FluidStack.STREAM_CODEC.decode(this)
        require(readerIndex() - start <= 128 * 1024 && stack.amount == 1)
        SlideFluidSpec(stack, readEnum(FluidCategory::class.java), readVarInt(), readVarInt(), readUnsignedByte().toInt(), readDouble())
    }
    /** A contiguous snapshot for diagnostics. The server sends the pages directly. */
    fun encode(access: RegistryAccess, edges: List<ReplicatedEdge>): ByteArray {
        val pages = encodePages(access, edges)
        if (pages.size == 1) return pages.single()
        return ByteArray((pages.size - 1) * FlowPages.MAX_BYTES + pages.last().size).also { bytes ->
            pages.forEachIndexed { i, page -> page.copyInto(bytes, i * FlowPages.MAX_BYTES) }
        }
    }

    // One scratch buffer for synchronous writers. It never retains a registry or any
    // submitted page. Concurrent and nested writes use separate buffers.
    private const val MAX_SPARE = 512 * 1024
    private const val FLUSH_AT = 3 * FlowPages.MAX_BYTES
    private val spare = AtomicReference<ByteBuf?>()

    internal fun releaseScratch() {
        spare.getAndSet(null)?.release()
    }

    fun encodePages(access: RegistryAccess, edges: List<ReplicatedEdge>): List<ByteArray> {
        require(edges.size <= 65536)
        val ids = linkedMapOf<SlideFluidSpec, Int>()
        var hasJunctions = false
        for (e in edges) {
            val field = e.field
            for (r in field.wetSpans) ids.getOrPut(r.fluid) { ids.size }
            for (x in field.exits) ids.getOrPut(x.fluid) { ids.size }
            hasJunctions = hasJunctions || field.junctions.isNotEmpty()
            require(ids.size <= 4096)
        }
        val byKey = if (hasJunctions && ids.size > 8) {
            val index = HashMap<FluidKey, Int>(ids.size)
            for ((spec, id) in ids) index.putIfAbsent(spec.key, id)
            index
        } else null
        val buffer = spare.getAndSet(null) ?: Unpooled.buffer(4096, FlowPages.MAX_TOTAL)
        val pages = ArrayList<ByteArray>()
        // Split bytes, never records. Components, sectors or a single row can
        // straddle packets. Keep only the incomplete tail in the scratch buffer.
        fun flush(end: Boolean) {
            val available = buffer.readableBytes()
            val size = if (end) available else available - available % FlowPages.MAX_BYTES
            if (size == 0) return
            FlowPages.read(size, pages) { buffer.readBytes(it) }
            if (!end) buffer.discardReadBytes()
        }
        fun checkpoint() {
            if (buffer.writerIndex() >= FLUSH_AT) flush(end = false)
        }
        // This private v11 stream keeps its original connection-independent component codecs.
        try { with(RegistryFriendlyByteBuf(buffer, access, ConnectionType.OTHER)) {
            writeVarInt(ids.size)
            for (spec in ids.keys) {
                fluid(this, spec)
                checkpoint()
            }
            writeVarInt(edges.size)
            for (e in edges) {
                val f = e.field
                key(f.edge); writeDouble(f.length); writeLong(f.generation); writeLong(f.geometryRev); writeLong(f.sourceRev)
                writeVarInt(f.wetSpans.size)
                for (r in f.wetSpans) {
                    writeDouble(r.s0); writeDouble(r.s1); writeByte(r.flowSign); writeVarInt(ids.getValue(r.fluid))
                    writeDouble(r.avgSpeed); writeDouble(r.minSpeed); writeDouble(r.maxSpeed); writeDouble(r.fluxQ)
                    writeLong(r.runId); writeLong(r.sourceId); writeVarInt(r.sections.size)
                    checkpoint()
                    for (row in r.sections) {
                        section(row)
                        checkpoint()
                    }
                }
                writeVarInt(f.junctions.size)
                for (j in f.junctions) {
                    writeLong(j.anchor); writeLong(j.runId); frame(j.frame); section(j.section)
                    writeVarInt(byKey?.getValue(j.fluidKey) ?: ids.entries.first { it.key.key == j.fluidKey }.value)
                    writeVarInt(j.vertices.size)
                    for (v in j.vertices) { vec(v.surface); vec(v.bottom); vec(v.normal); vec(v.dSurfaceDs); vec(v.dBottomDs) }
                    writeDouble(j.dTimeDs); writeDouble(j.phase)
                    checkpoint()
                }
                writeVarInt(f.exits.size)
                for (x in f.exits) {
                    writeDouble(x.s); vec(x.origin); vec(x.velocity); frame(x.frame); writeVarInt(ids.getValue(x.fluid)); writeDouble(x.fluxQ); writeLong(x.runId)
                    writeBoolean(x.target != null); x.target?.let { space(this, it.space as FlowSpaceKey.World); key(it) }
                    writeVarInt(x.flight.size)
                    for (p in x.flight) {
                        writeDouble(p.time); writeDouble(p.distance); vec(p.position); vec(p.velocity); optional(p.normal)
                        checkpoint()
                    }
                    writeEnum(x.impact)
                    checkpoint()
                }
                writeVarInt(e.frames.size)
                for (fr in e.frames) {
                    writeFloat(fr.t); vec(fr.center); vec(fr.tangent); vec(fr.lateral); vec(fr.up); writeFloat(fr.radius)
                    writeVarInt(fr.profile?.size ?: 0); fr.profile?.forEach { writeFloat(it) }
                    checkpoint()
                }
                writeBoolean(e.config != null)
                e.config?.let { cfg ->
                    writeFloat(cfg.startAngle); writeVarInt(cfg.sectors.size)
                    for (s in cfg.sectors) {
                        writeVarInt(s.id); writeEnum(s.material); writeBoolean(s.blockId != null); s.blockId?.let { writeResourceLocation(it) }
                        writeEnum(s.type); writeFloat(s.widthDegrees)
                        checkpoint()
                    }
                }
            }
            flush(end = true)
            return pages
        } } finally {
            if (buffer.capacity() > MAX_SPARE || buffer.refCnt() != 1 || !spare.compareAndSet(null, buffer.clear())) {
                buffer.release()
            }
        }
    }

    fun decode(access: RegistryAccess, k: FlowSpaceKey.World, data: ByteArray): List<ReplicatedEdge> =
        decodeFrom(access, k, Unpooled.wrappedBuffer(data))

    fun decodePages(access: RegistryAccess, k: FlowSpaceKey.World, pages: FlowPages.Assembly): List<ReplicatedEdge> {
        // Wrap the pages in order. Neither the packet arrays nor a composite buffer
        // are retained by the decoded fields. The same finally block releases both paths.
        val data = pages.pages()
        val buffer = if (data.size == 1) Unpooled.wrappedBuffer(data[0])
            else Unpooled.wrappedBuffer(FlowPages.MAX_PAGES, *data)
        return decodeFrom(access, k, buffer)
    }

    private fun decodeFrom(access: RegistryAccess, k: FlowSpaceKey.World, buffer: ByteBuf): List<ReplicatedEdge> {
        val b = RegistryFriendlyByteBuf(buffer, access, ConnectionType.OTHER)
        try { with(b) {
            val fluids = List(count(4096)) { fluid(this) }
            fun spec() = fluids[readVarInt()]
            val seen = HashSet<SlideEdgeKey>()
            val result = List(count(65536)) {
                val edge = key(k); require(seen.add(edge) && edge.branch >= 0)
                val length = readDouble(); val rev = readLong(); val geo = readLong(); val src = readLong()
                require(length > 0 && length <= 65536.0)
                val runs = List(count(65536)) {
                    WetSpan(readDouble(), readDouble(), readByte().toInt(), spec(), readDouble(), readDouble(), readDouble(), readDouble(),
                        readLong(), readLong(), List(count(131072)) { section() })
                }
                val nodes = List(count(4096)) {
                    JunctionRing(k, readLong(), readLong(), geo, frame(), section(), spec().key,
                        List(count(257)) { RingVertex(vec(), vec(), vec(), vec(), vec()) }, readDouble(), readDouble())
                }
                val jets = List(count(4096)) {
                    JetExitInfo(edge, readDouble(), vec(), vec(), frame(), spec(), readDouble(), readLong(),
                        if (readBoolean()) key(space(this)) else null,
                        List(count(512)) { JetPoint(readDouble(), readDouble(), vec(), vec(), optional()) }, readEnum(JetImpact::class.java)).also { jet ->
                            var last = 0.0
                            for (p in jet.flight) {
                                require(p.time <= 60 && p.distance <= 512 && p.distance-last <= 8)
                                last = p.distance
                            }
                        }
                }
                val frames = List(count(131072)) {
                    val t = readFloat(); val c = vec(); val tan = vec(); val lat = vec(); val up = vec(); val radius = readFloat()
                    require(t in 0f..1f && radius in .001f..256f && tan.cross(lat).dot(up) > 0)
                    val n = count(4096)
                    require(n == 0 || n == net.omori_sunny.create_waterparked.game.SlideProfile.SAMPLES)
                    Frame(t, c, tan, lat, up, radius, if (n == 0) null else FloatArray(n) { readFloat().also { require(it > 0f && it <= 64f) } })
                }
                require(frames.size >= 2 && frames.first().t == 0f && frames.last().t == 1f)
                var arc = 0.0
                for (i in 1 until frames.size) {
                    val ds = frames[i-1].center.distanceTo(frames[i].center)
                    require(ds > 0 && ds <= 64 && frames[i-1].t <= frames[i].t)
                    arc += ds
                }
                require(kotlin.math.abs(arc-length) < 1e-5)
                val cfg = if (!readBoolean()) null else WaterslideSectorConfig().also { cfg ->
                    cfg.startAngle = readFloat().also { require(it.isFinite()) }
                    repeat(count(1024)) {
                        cfg.sectors += WaterslideSector(readVarInt(), readEnum(SectorMaterial::class.java),
                            if (readBoolean()) readResourceLocation() else null, readEnum(SectorType::class.java), readFloat().also { require(it in 0f..360f) })
                    }
                }
                ReplicatedEdge(SlideSurfaceField(edge, length, rev, runs, geo, src, nodes, jets), frames, cfg)
            }
            require(!isReadable)
            return result
        } } finally { b.release() }
    }
}
