package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.foundation.ponder.CreateSceneBuilder
import net.createmod.catnip.math.Pointing
import net.createmod.ponder.api.PonderPalette
import net.createmod.ponder.api.element.ElementLink
import net.createmod.ponder.api.element.EntityElement
import net.createmod.ponder.api.level.PonderLevel
import net.createmod.ponder.api.scene.SceneBuilder
import net.createmod.ponder.api.scene.SceneBuildingUtil
import net.createmod.ponder.foundation.PonderScene
import net.createmod.ponder.foundation.instruction.TickingInstruction
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ItemLike
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.*
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.ponder.*

internal typealias Actor = ElementLink<EntityElement>
internal fun BlockPos.center() = Vec3.atCenterOf(this)
internal fun item(name: String) = BuiltInRegistries.ITEM.get(id(name))
internal fun point(x: Int,y: Int,z: Int) = BlockPos(x,y,z).center()

/** Only coordinates, typed links and the storyboard are retained between runs. */
internal class Story(val lesson: Lesson, val component: String, builder: SceneBuilder, val util: SceneBuildingUtil) {
    val scene = CreateSceneBuilder(builder)
    val world = scene.world()
    val overlay = scene.overlay()
    private var caption = 0
    fun play() {
        val set = lesson.set
        scene.title(lesson.key,lesson.title)
        scene.configureBasePlate(0,0,set.width)
        scene.scaleSceneView(set.scale)
        scene.setSceneOffsetY(set.yOffset)
        if (set == SetPiece.V && lesson.name.first() == 'H') microFixturePlate() else scene.showBasePlate()
        if (lesson.rotation != 0f) scene.rotateCameraY(lesson.rotation)
        at(WaterslidePonderRestore::begin)
        waitFor(12)
        when (lesson.name.first()) {
            'B' -> WaterslidePonderScene.building(this)
            'A' -> attachments()
            'F' -> fluids()
            'L' -> cargo()
            'R' -> RollerPonderScene.rollers(this)
            'M' -> micro()
            'H' -> if (lesson.set == SetPiece.V) microFixtures() else waterFixtures()
            'D' -> poolside()
        }
        check(caption == lesson.captions.size) { "Incomplete ${lesson.key}: $caption" }
        waitFor(12)
        // The finished scene is still rendered and can be inspected. Release on replay or screen close.
        scene.markAsFinished()
    }
    fun at(action: (PonderLevel) -> Unit) = scene.addInstruction { action(it.world) }
    fun waitFor(ticks: Int) = scene.idle(ticks)
    fun show(pos: BlockPos) = world.showSection(util.select().position(pos),Direction.DOWN)
    fun show(a: BlockPos,b: BlockPos) = world.showSection(util.select().fromTo(a,b),Direction.DOWN)
    fun place(pos: BlockPos, block: Block) { world.setBlock(pos,block.defaultBlockState(),false);show(pos) }
    fun focus(p: Vec3, color: PonderPalette = PonderPalette.GREEN, size: Double = .45, ticks: Int = 35) {
        overlay.chaseBoundingBoxOutline(color,Any(),AABB.ofSize(p,size,size,size),ticks)
    }
    fun line(a: Vec3,b: Vec3,color: PonderPalette = PonderPalette.BLUE, ticks: Int = 45) = overlay.showLine(color,a,b,ticks)
    fun click(p: Vec3, tool: ItemLike? = null, sneak: Boolean = false) {
        val input = overlay.showControls(p,Pointing.DOWN,28).rightClick()
        if (tool != null) input.withItem(ItemStack(tool))
        if (sneak) input.whileSneaking()
    }
    fun beat(p: Vec3? = null, ticks: Int = 78, action: Story.() -> Unit = {}) {
        val text = lesson.captions[caption++]
        val duration = maxOf(ticks, if (text.length > 74) 105 else if (text.length > 54) 88 else 72)
        val window = overlay.showText(duration).text(text).attachKeyFrame()
        if (p == null) window.independent() else window.placeNearTarget().pointAt(p)
        action()
        waitFor(duration+10)
    }
    fun animate(ticks: Int, delay: Int = 0, frame: (PonderScene,Int) -> Unit) {
        scene.addInstruction(object : TickingInstruction(false,ticks+delay) {
            override fun tick(scene: PonderScene) {
                super.tick(scene)
                val t = ticks - remainingTicks
                if (t > 0) frame(scene,t)
            }
        })
    }
    fun rider(p: Vec3, offhand: ItemLike? = null): Actor = world.createEntity { level ->
        ArmorStand(level,p.x,p.y,p.z).apply {
            setNoGravity(true)
            isSilent = true
            setShowArms(true)
            if (offhand != null) setItemSlot(EquipmentSlot.OFFHAND, ItemStack(offhand))
        }
    }
    fun boat(p: Vec3,wide: Boolean = false): Actor = world.createEntity { level ->
        val vessel = if (wide) ModEntityTypes.INFLATABLE_BOAT_2X2.create(level) else ModEntityTypes.INFLATABLE_BOAT_1X2.create(level)
        requireNotNull(vessel).apply { moveTo(p.x,p.y,p.z,-90f,0f); setNoGravity(true); isSilent = true; color = 0xc73332 }
    }
    fun stack(p: Vec3,item: ItemLike,count: Int = 1): Actor = world.createEntity { level ->
        ItemEntity(level,p.x,p.y,p.z,ItemStack(item,count),0.0,0.0,0.0).apply { setNoGravity(true); isSilent = true }
    }
    fun move(actor: Actor, from: Vec3, to: Vec3, ticks: Int = 35, delay: Int = 0, arc: Double = 0.0) {
        animate(ticks,delay) { s,t ->
            val u = t.toDouble()/ticks
            val p = from.lerp(to,u).add(0.0,arc*4*u*(1-u),0.0)
            s.resolve(actor)?.ifPresent { it.setPos(p);it.deltaMovement = Vec3.ZERO }
        }
    }
    fun remove(actor: Actor, delay: Int = 0) = animate(1,delay) { s,_ -> s.resolve(actor)?.ifPresent { it.discard() } }
    fun ride(actor: Actor, a: BlockPos, b: BlockPos, from: Double = 0.0, to: Double = 1.0, ticks: Int = 45, delay: Int = 0, depth: Double = .75, snapStart: Boolean = false) {
        scene.addInstruction(PonderSlideRideInstruction(actor,a,b,from,to,ticks,delay,depth,snapStart))
    }
}
