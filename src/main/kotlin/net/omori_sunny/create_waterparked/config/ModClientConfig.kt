package net.omori_sunny.create_waterparked.config
// Client config: wall thickness, ghost clip mode, polygon scale.

import net.neoforged.fml.ModLoadingContext
import net.neoforged.fml.config.ModConfig
import net.neoforged.neoforge.common.ModConfigSpec

object ModClientConfig {
    enum class MicroWaterMode { AUTO, TRANSLUCENT, CUTOUT }

    private val BUILDER = ModConfigSpec.Builder()

    const val DEFAULT_PORTAL_NESTING = 3
    const val MAX_PORTAL_NESTING = 8
    val PORTAL_NESTING_DEPTH: ModConfigSpec.IntValue
    val SHOW_CROSS_BLADE_IN_CREATIVE_TAB: ModConfigSpec.BooleanValue
    val MICRO_WATER_MODE: ModConfigSpec.EnumValue<MicroWaterMode>
    lateinit var CAMERA_SMOOTHING: ModConfigSpec.DoubleValue
    lateinit var SHOW_SKELETON_WHEN_TRANSLUCENT: ModConfigSpec.BooleanValue
    lateinit var POLYGON_SCALE: ModConfigSpec.DoubleValue
    lateinit var WATER_FLOW_SCALE: ModConfigSpec.DoubleValue
    lateinit var WATER_ENVELOPE_VERTICES: ModConfigSpec.IntValue
    lateinit var WATER_ENVELOPE_SPACING: ModConfigSpec.IntValue
    lateinit var WATER_JITTER_SCALE: ModConfigSpec.DoubleValue
    lateinit var WATER_JITTER_FREQUENCY: ModConfigSpec.DoubleValue
    lateinit var WATER_JITTER_TIME_SCALE: ModConfigSpec.DoubleValue
    lateinit var WATER_PARTICLE_COUNT: ModConfigSpec.IntValue
    lateinit var SUPPORT_FRACTION: ModConfigSpec.DoubleValue
    lateinit var SUPPORT_THICKNESS: ModConfigSpec.DoubleValue
    lateinit var SUPPORT_BEAM_SIZE: ModConfigSpec.DoubleValue
    lateinit var SUPPORT_BRACKET_THICKNESS: ModConfigSpec.DoubleValue
    lateinit var SHADER_WATER_COMPAT: ModConfigSpec.BooleanValue
    lateinit var GHOST_CLIP_MODE: ModConfigSpec.ConfigValue<String>
    lateinit var SPLASH_DENSITY: ModConfigSpec.DoubleValue
    lateinit var SPLASH_MAX_RATE: ModConfigSpec.IntValue
    lateinit var WATER_SIM_DEBUG: ModConfigSpec.BooleanValue
    val DYNAMIC_WATER_LAYER: ModConfigSpec.BooleanValue
    val GPU_WATER_WAVES: ModConfigSpec.BooleanValue
    val FUSION_CONNECTED_TEXTURES: ModConfigSpec.BooleanValue
    val SPLASH_ENABLED: ModConfigSpec.BooleanValue
    val SPLASH_MAX_PER_TICK: ModConfigSpec.IntValue
    val SPLASH_MAX_PER_FRAME: ModConfigSpec.IntValue
    val SPLASH_POOL_SIZE: ModConfigSpec.IntValue
    val SPLASH_MAX_VISIBLE: ModConfigSpec.IntValue
    val SPLASH_MAX_QUADS: ModConfigSpec.IntValue
    val SPLASH_MAX_PER_SOURCE: ModConfigSpec.IntValue

    lateinit var SPEC: ModConfigSpec

    init {
        SHOW_CROSS_BLADE_IN_CREATIVE_TAB = BUILDER
            .comment("Show the Cross Blade in Creative outside April 1. Does not affect placed blades.")
            .translation("create_waterparked.configuration.showCrossBladeInCreativeTab")
            .define("showCrossBladeInCreativeTab", false)

        BUILDER.push("slide")
        CAMERA_SMOOTHING = BUILDER
            .comment("Camera smoothing strength while sliding. 0 = off, higher = smoother.")
            .defineInRange("cameraSmoothing", 0.9, 0.0, 0.9)
        SHOW_SKELETON_WHEN_TRANSLUCENT = BUILDER
            .comment("Show segment-junction skeleton rings when the slide tube is translucent in edit mode.")
            .define("showSkeletonWhenTranslucent", false)
        BUILDER.pop()

        BUILDER.push("rendering")
        PORTAL_NESTING_DEPTH = BUILDER
            .comment("Additional slide portals visible through the first one. 0 keeps only the first view.",
                "Larger values can increase rendering time and video memory usage. Does not affect travel.")
            .translation("create_waterparked.configuration.portalNestingDepth")
            .defineInRange("portalNestingDepth", DEFAULT_PORTAL_NESTING, 0, MAX_PORTAL_NESTING)
        POLYGON_SCALE = BUILDER
            .comment("Mesh polygon density scale. Lower = fewer faces.")
            .defineInRange("polygonScale", 0.5, 0.05, 2.0)
        WATER_FLOW_SCALE = BUILDER
            .comment("Water flow scroll speed scale. Higher = faster.")
            .defineInRange("waterFlowScale", 1.0, 0.1, 4.0)
        WATER_ENVELOPE_VERTICES = BUILDER
            .comment("Vertex count of the water envelope polygon. Lower = rougher water shape.")
            .defineInRange("waterEnvelopeVertices", 16, 4, 16)
        WATER_ENVELOPE_SPACING = BUILDER
            .comment("Spacing between rendered water envelope sections, in blocks.")
            .defineInRange("waterEnvelopeSpacing", 2, 1, 4)
        WATER_JITTER_SCALE = BUILDER
            .comment("Water vertex jitter amplitude (turbulence) in blocks. 0 = off.")
            .defineInRange("waterJitterScale", 0.2, 0.0, 1.5)
        WATER_JITTER_FREQUENCY = BUILDER
            .comment("Water vertex jitter noise frequency (cycles per block).")
            .defineInRange("waterJitterFrequency", 2.0, 1.0, 16.0)
        WATER_JITTER_TIME_SCALE = BUILDER
            .comment("Water vertex jitter noise time scale (how fast the noise evolves).")
            .defineInRange("waterJitterTimeScale", 12.0, 0.1, 16.0)
        BUILDER.pop()

        BUILDER.push("compat")
        SHADER_WATER_COMPAT = BUILDER
            .comment("Enable shaderpack water adaptation: the tube water and thrown stream are stamped and shaded through the active shaderpack's own water program (BSL / Complementary / Photon adapters). Turn off to render water with the plain translucent appearance under any shaderpack.")
            .define("shaderWaterCompat", true)
        FUSION_CONNECTED_TEXTURES = BUILDER
            .comment("Use connected textures when Fusion is available.")
            .define("fusionConnectedTextures", true)
        BUILDER.pop()

        BUILDER.push("ghost")
        GHOST_CLIP_MODE = BUILDER
            .comment("Fake block clipping mode. CLIP cuts the parts of a fake block that the tube wall envelope covers (default). OUTSET skips clipping entirely (fallback if clipping artifacts appear).")
            .define("ghostClipMode", "CLIP")
        BUILDER.pop()

        BUILDER.push("support")
        SUPPORT_FRACTION = BUILDER
            .comment("Fraction of the tube's lower circumference wrapped by the support bracket shell. 1/3 = bottom 120 degrees.")
            .defineInRange("supportFraction", 1.0 / 3.0, 0.1, 0.5)
        SUPPORT_THICKNESS = BUILDER
            .comment("Support bracket shell thickness in blocks (extends outward from the tube wall).")
            .defineInRange("supportThickness", 0.15, 0.05, 0.4)
        SUPPORT_BEAM_SIZE = BUILDER
            .comment("Support beam cross-section edge length in blocks (square profile).")
            .defineInRange("supportBeamSize", 0.4, 0.2, 0.8)
        SUPPORT_BRACKET_THICKNESS = BUILDER
            .comment("Length of the bridge-style support bracket along the tube axis, in blocks (one bracket per anchor).")
            .defineInRange("supportBracketThickness", 0.5, 0.2, 2.0)
        BUILDER.pop()

        BUILDER.push("water")
        WATER_PARTICLE_COUNT = BUILDER
            .comment("Number of particles used to compute the client-side water shape.")
            .defineInRange("waterParticleCount", 64, 8, 256)
        DYNAMIC_WATER_LAYER = BUILDER
            .comment("Render dynamic fluid layer deformation. Does not change server physics or wet coverage.")
            .define("dynamicWaterLayer", true)
        GPU_WATER_WAVES = BUILDER
            .comment("Animate bounded waves on supported GPUs. Disable to draw the mean surface.")
            .define("gpuWaterWaves", true)
        BUILDER.pop()

        BUILDER.push("splash")
        SPLASH_DENSITY = BUILDER
            .comment("How tightly packed the splash particles are. Multiplier applied to the speed-based spawn rate.")
            .defineInRange("splashDensity", 2.0, 0.0, 8.0)
        SPLASH_MAX_RATE = BUILDER
            .comment("Maximum splash particles spawned per side per second.")
            .defineInRange("splashMaxRate", 40, 0, 120)
        SPLASH_ENABLED = BUILDER
            .comment("Disable all slide splash particles without changing the density or rate settings.")
            .define("splashEnabled", true)
        SPLASH_MAX_PER_TICK = BUILDER
            .comment("Client-wide births per tick across all slides. Zero disables births.")
            .defineInRange("splashMaxPerTick", 48, 0, 256)
        SPLASH_MAX_PER_FRAME = BUILDER
            .comment("Client-wide births between rendered frames, including catch-up ticks.")
            .defineInRange("splashMaxPerFrame", 64, 0, 512)
        SPLASH_POOL_SIZE = BUILDER.defineInRange("splashPoolSize", 512, 0, 4096)
        SPLASH_MAX_VISIBLE = BUILDER.defineInRange("splashMaxVisible", 320, 0, 4096)
        SPLASH_MAX_QUADS = BUILDER.defineInRange("splashMaxQuads", 640, 0, 8192)
        SPLASH_MAX_PER_SOURCE = BUILDER.defineInRange("splashMaxPerSource", 12, 0, 256)
        BUILDER.pop()

        BUILDER.push("debug")
        WATER_SIM_DEBUG = BUILDER
            .comment("Show the server water simulation trajectories (debug).")
            .define("waterSimDebug", false)
        BUILDER.pop()

        BUILDER.push("micro")
        MICRO_WATER_MODE = BUILDER
            .comment("Micro water rendering mode. AUTO uses cutout streams only when shaders are active.")
            .translation("create_waterparked.configuration.microWaterMode")
            .defineEnum("microWaterMode", MicroWaterMode.AUTO)
        BUILDER.pop()

        SPEC = BUILDER.build()
    }

    fun showSkeletonWhenTranslucent(): Boolean = SHOW_SKELETON_WHEN_TRANSLUCENT.safeGet()

    fun showCrossBladeInCreativeTab(): Boolean = SHOW_CROSS_BLADE_IN_CREATIVE_TAB.safeGet()
    fun microWaterMode(): MicroWaterMode = MICRO_WATER_MODE.safeGet()

    fun portalNestingDepth(): Int = PORTAL_NESTING_DEPTH.safeGet().coerceIn(0, MAX_PORTAL_NESTING)

    fun cameraSmoothing(): Float = CAMERA_SMOOTHING.safeGet().toFloat().coerceIn(0f, 0.9f)

    fun waterParticleCount(): Int = WATER_PARTICLE_COUNT.safeGet().coerceIn(8, 256)

    fun splashDensity(): Double = SPLASH_DENSITY.safeGet().coerceIn(0.0, 8.0)

    fun splashMaxRate(): Double = SPLASH_MAX_RATE.safeGet().toDouble().coerceIn(0.0, 120.0)

    fun dynamicWaterLayer(): Boolean = DYNAMIC_WATER_LAYER.safeGet()
    fun gpuWaterWaves(): Boolean = GPU_WATER_WAVES.safeGet()
    fun fusionConnectedTextures(): Boolean = FUSION_CONNECTED_TEXTURES.safeGet()
    fun splashEnabled(): Boolean = SPLASH_ENABLED.safeGet()
    fun splashMaxPerTick(): Int = SPLASH_MAX_PER_TICK.safeGet()
    fun splashMaxPerFrame(): Int = SPLASH_MAX_PER_FRAME.safeGet()
    fun splashPoolSize(): Int = SPLASH_POOL_SIZE.safeGet()
    fun splashMaxVisible(): Int = SPLASH_MAX_VISIBLE.safeGet()
    fun splashMaxQuads(): Int = SPLASH_MAX_QUADS.safeGet()
    fun splashMaxPerSource(): Int = SPLASH_MAX_PER_SOURCE.safeGet()

    fun polygonScale(): Float = POLYGON_SCALE.safeGet().toFloat().coerceIn(0.05f, 2.0f)

    fun waterFlowScale(): Float = WATER_FLOW_SCALE.safeGet().toFloat().coerceIn(0.1f, 4.0f)

    fun waterJitterScale(): Float = WATER_JITTER_SCALE.safeGet().toFloat().coerceIn(0f, 1.5f)

    fun waterJitterFrequency(): Float = WATER_JITTER_FREQUENCY.safeGet().toFloat().coerceIn(1f, 16f)

    fun waterJitterTimeScale(): Float = WATER_JITTER_TIME_SCALE.safeGet().toFloat().coerceIn(0.1f, 16f)

    fun waterEnvelopeVertices(): Int = WATER_ENVELOPE_VERTICES.safeGet().coerceIn(4, 16)

    fun waterEnvelopeSpacing(): Int = WATER_ENVELOPE_SPACING.safeGet().coerceIn(1, 4)

    fun waterSimDebug(): Boolean = WATER_SIM_DEBUG.safeGet()

    fun supportArcLo(): Float {
        val f = SUPPORT_FRACTION.safeGet().toFloat().coerceIn(0.1f, 0.5f)
        return 270f - 180f * f / 2f
    }

    fun supportArcHi(): Float {
        val f = SUPPORT_FRACTION.safeGet().toFloat().coerceIn(0.1f, 0.5f)
        return 270f + 180f * f / 2f
    }

    fun supportThickness(): Float = SUPPORT_THICKNESS.safeGet().toFloat().coerceIn(0.05f, 0.4f)

    fun supportBeamSize(): Float = SUPPORT_BEAM_SIZE.safeGet().toFloat().coerceIn(0.2f, 0.8f)

    fun supportBracketThickness(): Float =
        SUPPORT_BRACKET_THICKNESS.safeGet().toFloat().coerceIn(0.2f, 2.0f)

    fun shaderWaterCompat(): Boolean = SHADER_WATER_COMPAT.safeGet()

// a never-loaded spec (corrupt or unreadable create_waterparked-client.toml)
// used to crash the game on the first config read; degrade to defaults instead
    private var warnedUnloadedSpec = false

    private fun <T> ModConfigSpec.ConfigValue<T>.safeGet(): T {
        if (SPEC.isLoaded) return get()
        if (!warnedUnloadedSpec) {
            warnedUnloadedSpec = true
            net.omori_sunny.create_waterparked.CreateWaterparked.LOGGER.warn(
                "[create_waterparked] client config is not loaded (corrupt or unreadable create_waterparked-client.toml?); using built-in defaults"
            )
        }
        return getDefault()
    }

    fun ghostClipMode(): Boolean = GHOST_CLIP_MODE.safeGet().uppercase() != "OUTSET"

    fun register() {
        ModLoadingContext.get().getActiveContainer().registerConfig(ModConfig.Type.CLIENT, SPEC)
    }
}
