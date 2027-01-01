package net.omori_sunny.create_waterparked.content.waterslide

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs

enum class SectorType {
    // auto size
    AUTO,

    // fixed size
    FIXED
}

enum class SectorMaterial {
    // block texture
    BLOCK,

    // open
    OPEN
}

// One sector on the circle.
data class WaterslideSector(
    val id: Int,
    val material: SectorMaterial,
    val blockId: ResourceLocation? = null,
    val type: SectorType = SectorType.AUTO,
    val widthDegrees: Float = 0f
) {
    fun write(tag: CompoundTag) {
        tag.putInt("Id", id)
        tag.putString("Material", material.name)
        tag.putString("Type", type.name)
        if (blockId != null) {
            tag.putString("Block", blockId.toString())
        }
        if (type == SectorType.FIXED) {
            tag.putFloat("Width", widthDegrees)
        }
    }

    companion object {
        fun read(tag: CompoundTag): WaterslideSector {
            val material = SectorMaterial.valueOf(tag.getString("Material"))
            val type = SectorType.valueOf(tag.getString("Type"))
            val blockId = if (tag.contains("Block", 8)) {
                ResourceLocation.parse(tag.getString("Block"))
            } else {
                null
            }
            val width = if (tag.contains("Width", 5)) tag.getFloat("Width") else 0f
            return WaterslideSector(tag.getInt("Id"), material, blockId, type, width)
        }
    }
}

// Sector config for one curve.
class WaterslideSectorConfig {
    val sectors = mutableListOf<WaterslideSector>()
    var nextId = 1
    // ring start angle, moves the seam
    var startAngle: Float = 0f

    fun newId(): Int = nextId++

    fun copyOf(): WaterslideSectorConfig {
        val copy = WaterslideSectorConfig()
        copy.nextId = nextId
        copy.startAngle = startAngle
        copy.sectors.addAll(sectors)
        return copy
    }

// repair legacy layouts (also used by the clipboard codec parse)
    internal fun repairBrokenLayout() {
        for (i in sectors.indices) {
            val s = sectors[i]
            if (s.type == SectorType.FIXED && s.widthDegrees <= 0.5f) {
                sectors[i] = s.copy(type = SectorType.AUTO, widthDegrees = 0f)
            }
        }
        val fixedSum = sectors
            .filter { it.type == SectorType.FIXED }
            .sumOf { it.widthDegrees.toDouble() }
            .toFloat()
        val autoCount = sectors.count { it.type == SectorType.AUTO }
        if (autoCount > 0 && fixedSum >= 359.5f) {
            val widest = sectors
                .filter { it.type == SectorType.FIXED }
                .maxByOrNull { it.widthDegrees }
            if (widest != null) {
                val i = sectors.indexOf(widest)
                sectors[i] = widest.copy(type = SectorType.AUTO, widthDegrees = 0f)
            }
        }
    }

    fun write(tag: CompoundTag) {
        tag.putInt("NextId", nextId)
        tag.putFloat("Start", startAngle)
        val list = ListTag()
        for (sector in sectors) {
            val entry = CompoundTag()
            sector.write(entry)
            list.add(entry)
        }
        tag.put("Sectors", list)
    }

    companion object {
        fun read(tag: CompoundTag): WaterslideSectorConfig {
            val config = WaterslideSectorConfig()
            config.nextId = tag.getInt("NextId")
            config.startAngle = if (tag.contains("Start", 5)) tag.getFloat("Start") else 0f
            for (entry in tag.getList("Sectors", 10)) {
                if (entry is CompoundTag) {
                    config.sectors += WaterslideSector.read(entry)
                }
            }
            config.repairBrokenLayout()
            return config
        }

// default config
        fun defaultConfig(): WaterslideSectorConfig {
            val config = WaterslideSectorConfig()
            config.sectors += WaterslideSector(
                id = 0,
                material = SectorMaterial.BLOCK,
                blockId = ResourceLocation.withDefaultNamespace("gray_concrete"),
                type = SectorType.AUTO,
                widthDegrees = 0f
            )
            config.nextId = 1
            return config
        }
    }
}

data class PlacedSector(
    val sector: WaterslideSector,
    val startAngle: Float,
    val endAngle: Float
) {
    val centerAngle: Float
        get() = (startAngle + endAngle) / 2f
}

// fixed first, auto shares the rest
object WaterslideSectorLayout {
    const val FULL_CIRCLE = 360f

    fun place(config: WaterslideSectorConfig): List<PlacedSector> {
        val sectors = config.sectors
        var total = 0.0
        var autoCount = 0
        for (sector in sectors) {
            if (sector.type == SectorType.FIXED) total += sector.widthDegrees
            if (sector.type == SectorType.AUTO) autoCount++
        }
        val fixedSum = total.toFloat()
        val remaining = (FULL_CIRCLE - fixedSum).coerceAtLeast(0f)
        val autoWidth = if (autoCount > 0) remaining / autoCount else 0f

        var cursor = config.startAngle
        val out = ArrayList<PlacedSector>(sectors.size)
        for (sector in sectors) {
            val width = if (sector.type == SectorType.FIXED) sector.widthDegrees else autoWidth
            out += PlacedSector(sector, cursor, cursor + width)
            cursor += width
        }
        return out
    }

// insert near boundary
    fun insertionIndex(placed: List<PlacedSector>, clickAngle: Float): Int {
        val angle = normalize(clickAngle)
        for ((index, p) in placed.withIndex()) {
            if (!containsAngle(p, angle)) continue
            val mid = normalize(p.startAngle + (p.endAngle - p.startAngle) / 2f)
            return if (angle < mid) index else index + 1
        }
        return placed.size
    }

    fun sectorAt(placed: List<PlacedSector>, clickAngle: Float): PlacedSector? {
        val angle = normalize(clickAngle)
        return placed.firstOrNull { containsAngle(it, angle) }
    }

// wrap-aware containment
    private fun containsAngle(p: PlacedSector, angle: Float): Boolean {
        val width = p.endAngle - p.startAngle
        if (width >= 359.5f) return true
        val start = normalize(p.startAngle)
        val end = normalize(p.endAngle)
        return if (start <= end) angle >= start && angle < end else angle >= start || angle < end
    }

    fun normalize(angle: Float): Float = ((angle % FULL_CIRCLE) + FULL_CIRCLE) % FULL_CIRCLE

// move sector
    fun applyMove(config: WaterslideSectorConfig, sectorId: Int, newCenterAngle: Float) {
        val index = config.sectors.indexOfFirst { it.id == sectorId }
        if (index < 0) return
        val target = config.sectors[index]
        val placed = place(config)
        val old = placed.firstOrNull { it.sector.id == sectorId } ?: return
        if (abs(normalize(newCenterAngle - old.centerAngle)) <= 0.5f) return

        val width = old.endAngle - old.startAngle
        config.sectors.removeAt(index)
        val remaining = place(config)
        val insertIndex = insertionIndex(remaining, newCenterAngle)
        val canFix = target.type == SectorType.FIXED ||
            (width > 0.5f && width < 359.5f)
        config.sectors.add(
            insertIndex,
            target.copy(
                type = if (canFix) SectorType.FIXED else SectorType.AUTO,
                widthDegrees = if (canFix) width else 0f
            )
        )
    }

// resize adjacent sectors
    fun applyBoundaryResize(config: WaterslideSectorConfig, sectorId: Int, newBoundaryAngle: Float) {
        val idx = config.sectors.indexOfFirst { it.id == sectorId }
        if (idx < 0) return
        val placed = place(config)
        val prev = placed[idx]
        val next = placed[(idx + 1) % placed.size]
        if (prev.sector.id == next.sector.id) return

        val boundary = normalize(newBoundaryAngle)
        val prevStart = prev.startAngle
        val nextEnd = next.endAngle
// full-circle span
        val spanRaw = normalize(nextEnd - prevStart)
        val span = if (spanRaw <= 0.01f) FULL_CIRCLE else spanRaw
        val wPrev = normalize(boundary - prevStart)
        val wNext = normalize(nextEnd - boundary)
// non-zero widths
        if (wPrev < 0.5f || wNext < 0.5f || wPrev + wNext > span + 0.5f) return

        config.sectors[idx] = prev.sector.copy(type = SectorType.FIXED, widthDegrees = wPrev)
        config.sectors[(idx + 1) % config.sectors.size] =
            next.sector.copy(type = SectorType.FIXED, widthDegrees = wNext)
// seam drag rotates the ring
        if (idx == placed.size - 1) config.startAngle = boundary
    }
}
