package net.omori_sunny.create_waterparked.content.registry

import com.simibubi.create.api.behaviour.display.DisplaySource
import com.simibubi.create.api.registry.CreateRegistries
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorDisplaySource
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorDisplaySource
import net.omori_sunny.create_waterparked.content.attachment.grab_bar.GrabBarDisplaySource
import net.omori_sunny.create_waterparked.content.attachment.station.Instrument
import net.omori_sunny.create_waterparked.content.attachment.station.InstrumentDisplaySource
import net.omori_sunny.create_waterparked.content.pool.RaceDisplaySource
import net.omori_sunny.create_waterparked.content.river.RiverSprintDisplaySource
import java.util.function.Supplier

// binding goes through Create's BY_BLOCK map, which is what the Display Link GUI lists
object ModDisplaySources {

    val REGISTRY: DeferredRegister<DisplaySource> =
        DeferredRegister.create(CreateRegistries.DISPLAY_SOURCE, CreateWaterparked.ID)

    val MECHANICAL_DOOR: DeferredHolder<DisplaySource, MechanicalDoorDisplaySource> =
        REGISTRY.register("mechanical_door", Supplier { MechanicalDoorDisplaySource() })

    val DETECTOR_RIDERS: DeferredHolder<DisplaySource, DetectorDisplaySource> =
        REGISTRY.register("detector_riders", Supplier { DetectorDisplaySource() })

    val GRAB_BAR_GRABS: DeferredHolder<DisplaySource, GrabBarDisplaySource> =
        REGISTRY.register("grab_bar_grabs", Supplier { GrabBarDisplaySource() })

    internal val RACE_TIMES: DeferredHolder<DisplaySource, RaceDisplaySource> =
        REGISTRY.register("race_times", Supplier { RaceDisplaySource() })

    internal val RIVER_SPRINT_TIME: DeferredHolder<DisplaySource, RiverSprintDisplaySource> =
        REGISTRY.register("river_sprint_time", Supplier { RiverSprintDisplaySource() })

    private val instruments = Instrument.entries.filter { it != Instrument.BELL }.associateWith { kind ->
        REGISTRY.register("${kind.id}_reading", Supplier { InstrumentDisplaySource(kind) })
    }

    // runs from common setup: the binding block must be registered first
    fun bindToBlocks() {
        for ((kind, source) in instruments)
            DisplaySource.BY_BLOCK.add(ModSlideAttachments.instruments.getValue(kind).block.get(), source.get())
        DisplaySource.BY_BLOCK.add(ModBlocks.BRASS_SCOREBOARD.get(), RACE_TIMES.get())
        DisplaySource.BY_BLOCK.add(ModBlocks.BRASS_RIVER_SPRINT_TARGET.get(), RIVER_SPRINT_TIME.get())
        DisplaySource.BY_BLOCK.add(
            ModSlideAttachments.MECHANICAL_DOOR.block.get(),
            MECHANICAL_DOOR.get()
        )
        DisplaySource.BY_BLOCK.add(
            ModSlideAttachments.SLIDE_DETECTOR.block.get(),
            DETECTOR_RIDERS.get()
        )
        DisplaySource.BY_BLOCK.add(
            ModSlideAttachments.GRAB_BAR.block.get(),
            GRAB_BAR_GRABS.get()
        )
    }
}
