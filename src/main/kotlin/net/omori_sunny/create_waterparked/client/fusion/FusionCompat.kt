package net.omori_sunny.create_waterparked.client.fusion

import com.google.gson.JsonObject
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.metadata.MetadataSectionSerializer
import net.neoforged.fml.ModList
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModClientConfig
import java.lang.reflect.InvocationTargetException
import java.util.IdentityHashMap
import kotlin.math.abs

internal class TileRect(val u0: Float, val u1: Float, val v0: Float, val v1: Float, val width: Int, val height: Int) {
    constructor(s: TextureAtlasSprite): this(s.u0,s.u1,s.v0,s.v1,s.contents().width(),s.contents().height())
    init { require(u0 >= 0 && v0 >= 0 && u1 <= 1.00001 && v1 <= 1.00001 && u1 > u0 && v1 > v0 && width > 0 && height > 0) }
    fun u(x: Float) = u0+(u1-u0)*x.coerceIn(.125f/width,1f-.125f/width)
    fun v(y: Float) = v0+(v1-v0)*y.coerceIn(.125f/height,1f-.125f/height)
}
internal class Tiles(val layout: FusionLayout, val tiles: List<TileRect?>, val isolated: TileRect, val translucent: Boolean)

/** Only the client and only a stitched, identified connecting texture can enter this bridge. */
internal object FusionCompat {
    private val cache = IdentityHashMap<TextureAtlasSprite,Tiles?>()
    private val reported = HashSet<String>()
    private const val ROOT = "com.supermartijn642.fusion."
    private object Metadata : MetadataSectionSerializer<JsonObject> {
        override fun getMetadataSectionName() = "fusion"
        override fun fromJson(json: JsonObject) = json
    }
    @Synchronized fun clear() { cache.clear(); reported.clear() }
    @Synchronized fun tiles(sprite: TextureAtlasSprite): Tiles? {
        if (!ModClientConfig.fusionConnectedTextures() || !ModList.get().isLoaded("fusion")) return null
        if (cache.containsKey(sprite)) return cache[sprite]
        val result = try { resolve(sprite) } catch (error: Throwable) {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            if (cause !is Exception && cause !is LinkageError) throw cause
            if (reported.add(cause.javaClass.name)) CreateWaterparked.LOGGER.warn("Fusion wall fallback for {}: {}",sprite.contents().name(),cause.toString())
            null
        }
        cache[sprite] = result
        return result
    }
    private fun resolve(s: TextureAtlasSprite): Tiles? {
        val helper = Class.forName(ROOT+"api.texture.SpriteHelper")
        val method = helper.methods.firstOrNull { it.name == "getTextureInstance" && it.parameterTypes.contentEquals(arrayOf(TextureAtlasSprite::class.java)) }
        val instance = method?.invoke(null,s)
        val api = method?.returnType
        val identifier = if (instance != null) api!!.getMethod("getIdentifier").invoke(instance) as ResourceLocation else s.contents().name()
        val png = identifier.withPath("textures/${identifier.path}.png")
        val resource = Minecraft.getInstance().resourceManager.getResource(png).orElse(null) ?: return null
        val json = resource.metadata().getSection(Metadata).orElse(null) ?: return null
        if (json.get("type")?.asString !in setOf("connecting","fusion:connecting") || json.has("connections") || json.has("tiles") || json.has("overlay")) return null
        val layout = FusionLayout.entries.firstOrNull { it.name.equals(json.get("layout")?.asString ?: "full",true) } ?: return null
        val trans = json.get("render_type")?.asString?.equals("translucent",true) == true
        if (method == null) return legacy(s,layout,trans)
        if (instance == null) return null
        val data = api!!.getMethod("getCustomData").invoke(instance) ?: return null
        if (data.javaClass.name != ROOT+"texture.types.connecting.StitchedConnectingTextureData") return null
        val actual = data.javaClass.getMethod("getLayout").invoke(data)
        if (actual is Enum<*> && actual.name != layout.name) return null
        val list = data.javaClass.getMethod("getTiles").invoke(data) as List<*>
        if (list.size != layout.cols*layout.rows) return null
        val defaultSprite = api.getMethod("getDefaultSprite")
        val getSprite = defaultSprite.returnType.getMethod("getSprite")
        val tiles = list.map { entry ->
            if (entry == null) null else {
                val def = defaultSprite.invoke(entry) ?: return null
                TileRect(getSprite.invoke(def) as TextureAtlasSprite)
            }
        }
        return Tiles(layout,tiles,tiles.first() ?: TileRect(s),trans)
    }
    private fun legacy(s: TextureAtlasSprite, layout: FusionLayout, trans: Boolean): Tiles? {
        if (s.javaClass.simpleName != "ConnectingTextureSprite") return null
        fun start(name: String) = (s.javaClass.getMethod(name).invoke(s) as Number).toFloat()
        val u = start("getStartU"); val v = start("getStartV")
        val du = s.u1-s.u0; val dv = s.v1-s.v0
        val w = s.contents().width(); val h = s.contents().height()
        if (w % layout.cols != 0) return null
        val side = w/layout.cols
        if (h != side*layout.rows && !(layout == FusionLayout.FULL && h == w)) return null
        if (side <= 0 || du <= 0 || dv <= 0 || abs(u-s.x*du/side) > 1e-5 || abs(v-s.y*dv/side) > 1e-5 ||
            abs(s.u0-u) > 1e-5 || abs(s.v0-v) > 1e-5) return null
        val tiles = List(layout.cols*layout.rows) { i ->
            val x = u+du*(i%layout.cols); val y = v+dv*(i/layout.cols)
            TileRect(x,x+du,y,y+dv,side,side)
        }
        return Tiles(layout,tiles,tiles.first(),trans)
    }
}
