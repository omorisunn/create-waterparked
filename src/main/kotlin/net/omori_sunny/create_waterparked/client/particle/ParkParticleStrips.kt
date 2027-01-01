package net.omori_sunny.create_waterparked.client.particle

import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.ParticleStatus
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.omori_sunny.create_waterparked.client.particle.slide.SplashSpecialGeometry
import net.omori_sunny.create_waterparked.config.ModClientConfig
import kotlin.math.sqrt

/** Small one-shot water effects use the normal particle atlas and reuse a single camera-facing quad. */
internal fun parkParticleBudget(limit: Int): Int {
    val detail = Minecraft.getInstance().options.particles().get()
    if (detail == ParticleStatus.MINIMAL || !ModClientConfig.splashEnabled() ||
        ModClientConfig.splashMaxRate() <= 0 || ModClientConfig.splashMaxVisible() <= 0 ||
        ModClientConfig.splashMaxPerTick() <= 0 || ModClientConfig.splashMaxPerFrame() <= 0 ||
        ModClientConfig.splashMaxPerSource() <= 0 || ModClientConfig.splashPoolSize() <= 0) return 0
    val faces = if (detail == ParticleStatus.DECREASED) minOf(8, limit) else limit
    return minOf(faces, ModClientConfig.splashMaxQuads(), (ModClientConfig.splashDensity() * 9).toInt())
}

internal fun SplashSpecialGeometry.strip(out: VertexConsumer, camera: Camera,
    cx: Double, cy: Double, cz: Double, dx: Double, dy: Double, dz: Double, width: Double,
    sprite: TextureAtlasSprite, cap: TextureAtlasSprite, alpha: Int, packed: Int, tint: Int = 0xffffff
) {
    val half = .5 * sqrt(dx * dx + dy * dy + dz * dz)
    if (ribbon(dx, dy, dz, cx, cy, cz, width, half))
        draw(out, cx, cy, cz, sprite, alpha, packed, tint)
    else bead(out, camera, cx, cy, cz, width * 1.4, cap, alpha, packed, tint)
}

internal fun SplashSpecialGeometry.bead(out: VertexConsumer, camera: Camera,
    cx: Double, cy: Double, cz: Double, radius: Double, sprite: TextureAtlasSprite,
    alpha: Int, packed: Int, tint: Int = 0xffffff
) {
    val left = camera.leftVector
    val up = camera.upVector
    billboard(-left.x.toDouble(), -left.y.toDouble(), -left.z.toDouble(),
        up.x.toDouble(), up.y.toDouble(), up.z.toDouble(), radius, radius)
    draw(out, cx, cy, cz, sprite, alpha, packed, tint)
}

internal fun SplashSpecialGeometry.draw(out: VertexConsumer, cx: Double, cy: Double, cz: Double,
    sprite: TextureAtlasSprite, opacity: Int, packed: Int, tint: Int
) {
    // Fade right at the eye so neither a blaster muzzle nor a rescue cast covers the swimmer's view.
    val distance = cx * cx + cy * cy + cz * cz
    val alpha = (opacity * ((distance - .018) * 5).coerceIn(.0, 1.0)).toInt()
    if (alpha < 10) return
    val backwards = reverse(cx, cy, cz)
    val color = (alpha shl 24) or tint
    for (v in 0..3) {
        val n = if (backwards) 3 - v else v
        out.addVertex((cx + x[n]).toFloat(), (cy + y[n]).toFloat(), (cz + z[n]).toFloat())
            .setUv(if (n == 0 || n == 3) sprite.u0 else sprite.u1, if (n < 2) sprite.v1 else sprite.v0)
            .setColor(color).setLight(packed)
    }
}
