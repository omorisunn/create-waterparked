package net.omori_sunny.create_waterparked.ponder

import com.simibubi.create.AllItems
import dev.engine_room.flywheel.lib.visualization.VisualizationHelper
import net.createmod.catnip.math.Pointing
import net.createmod.ponder.api.PonderPalette
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson.*
import net.omori_sunny.create_waterparked.client.ponder.scenes.*
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.waterslide.*
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile

internal object WaterslidePonderScene {
    fun building(story: Story) = with(story) {
        val (a,b) = when (lesson) {
            B1,B4 -> BlockPos(2,1,7) to BlockPos(8,1,3)
            B5 -> BlockPos(2,1,4) to BlockPos(8,1,4)
            else -> BlockPos(1,1,13) to BlockPos(13,1,1)
        }
        val wrench = AllItems.WRENCH.get()
        val mouth = a.center().add(0.0,if (lesson == B0) 3.25 else 2.155,0.0)
        val mid = point(7,6,7)
        fun edit(enabled: Boolean = true) = at { PonderSlideEditUiElement.setPonderEdit(it,a,enabled) }
        fun connect(visible: Boolean) = at { level ->
            for (p in listOf(a,b)) WaterslidePonderRestore.restore(level,p,visible)
        }
        fun change(pos: BlockPos = a, action: (WaterslideAnchorBlockEntity) -> Unit) = at { level ->
            val be = level.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: return@at
            action(be); VisualizationHelper.queueUpdate(be)
        }
        if (lesson == B0) connect(false)
        if (lesson != B5) { show(a);waitFor(5);show(b);waitFor(15) }
        when (lesson) {
            B0 -> {
                beat(a.center()) { click(a.center(),ModItems.WATERSLIDE_TRACK);focus(a.center()) }
                beat(b.center()) { click(b.center(),ModItems.WATERSLIDE_TRACK);connect(true);scene.effects().indicateSuccess(b) }
                beat(mouth) { click(a.center(),wrench);edit() }
                beat(mouth) { line(mouth,mouth.add(2.0,0.0,.5));scene.addInstruction(PonderSlideEaseInstruction(a,b,-.45f)) }
                beat(mouth) { line(mouth,mouth.add(0.0,0.0,1.5));scene.addInstruction(PonderSlideRadiusInstruction(a,b,1.5f)) }
                edit(false)
            }
            B1 -> {
                val post = point(2,2,7)
                show(BlockPos(3,1,6),BlockPos(4,1,6))
                beat(point(3,2,6)) { line(post,point(3,2,6),PonderPalette.RED) }
                beat(mouth) { edit();line(mouth,mouth.add(0.0,1.5,0.0));scene.addInstruction(PonderSlideEaseInstruction(a,b,raise=1.5f)) }
                beat(mouth.add(0.0,1.5,0.0)) { scene.addInstruction(PonderSlideRadiusInstruction(a,b,1.5f));focus(post) }
                edit(false)
                beat(post) { click(post,Blocks.OAK_PLANKS);change { it.setSupportMaterial(WaterslideSupportPart.BEAM,Blocks.OAK_PLANKS.defaultBlockState(),ItemStack(Blocks.OAK_PLANKS)) } }
                beat(post,120) {
                    click(post,wrench);change { it.resetSupportMaterial(WaterslideSupportPart.BEAM) }
                    animate(1,36) { s,_ -> (s.world.getBlockEntity(a) as? WaterslideAnchorBlockEntity)?.setSupportVisible(WaterslideSupportPart.BEAM,false) }
                    animate(1,80) { s,_ -> (s.world.getBlockEntity(a) as? WaterslideAnchorBlockEntity)?.setSupportVisible(WaterslideSupportPart.BEAM,true) }
                }
            }
            B2 -> {
                fun sector(action: (WaterslideSectorConfig) -> Unit) {
                    for ((pos,peer) in listOf(a to b,b to a)) change(pos) { be -> be.setSectorConfig(peer,be.sectorConfigFor(peer).copyOf().also(action)) }
                }
                beat(a.center()) { click(a.center(),Items.OAK_PLANKS);click(b.center(),Items.OAK_PLANKS) }
                beat(mid) { sector { it.sectors.add(WaterslideSector(it.newId(),SectorMaterial.BLOCK,ResourceLocation.withDefaultNamespace("oak_planks"))) } }
                beat(mid) { click(a.center(),Items.IRON_AXE);click(b.center(),Items.IRON_AXE);sector { it.sectors.add(0,WaterslideSector(it.newId(),SectorMaterial.OPEN)) } }
                beat(mid) { edit();click(mid,wrench);sector { WaterslideSectorLayout.applyMove(it,it.sectors.first().id,100f) } }
                beat(mid) { line(mid,mid.add(1.0,0.0,1.0));sector { WaterslideSectorLayout.applyBoundaryResize(it,it.sectors.first().id,175f) } }
                edit(false)
            }
            B3 -> {
                val first = BlockPos(8,8,10);val second = BlockPos(11,6,5)
                fun clad(t: Float, remove: Boolean = false) = change { be ->
                    val level = be.level ?: return@change
                    val curve = be.anchorPeerCurvesView[b] ?: return@change
                    val frame = SlideCurveGeometry.sampleFrames(level,curve,be.radius,SlideCurveGeometry.radiusAt(level,b),.1,false)
                        .minByOrNull { kotlin.math.abs(it.t-t) } ?: return@change
                    val angle = 270f
                    val radius = frame.radius*frame.wallMultiplier(angle) + ModConfig.wallThickness() - .1
                    val cell = BlockPos.containing(frame.center.subtract(frame.up.scale(radius-.5)))
                    if (remove) be.removeGhostBlock(b,cell)
                    else GhostBlockEntry.of(be.nextGhostId(b),cell,ItemStack(Items.OAK_PLANKS),frame.t,angle)?.let { be.addGhostBlock(b,it) }
                }
                beat(mid) { overlay.showControls(mid,Pointing.DOWN,45).withItem(AllItems.WRENCH.asStack());overlay.showControls(mid,Pointing.UP,45).withItem(ItemStack(Items.OAK_PLANKS)) }
                beat(first.center()) { click(first.center(),wrench);clad(.34f) }
                beat(second.center()) { click(second.center(),wrench);clad(.69f) }
                beat(first.center()) { click(first.center(),Items.IRON_AXE);clad(.34f,true) }
            }
            B4 -> {
                beat(a.center()) { click(a.center(),ModItems.BRASS_PLIER);edit() }
                beat(mouth) { overlay.showControls(mouth,Pointing.DOWN,45).withItem(ItemStack(ModItems.BRASS_PLIER)).whileCTRL().scroll() }
                beat(mouth) { line(mouth,mouth.add(0.0,1.0,0.0));scene.addInstruction(PonderSlideEaseInstruction(a,b,raise=1f)) }
                beat(mouth) { scene.addInstruction(PonderSlideEaseInstruction(a,b,turn=.5f)) }
                edit(false)
            }
            B5 -> {
                val desk = BlockPos(2,1,8);val drawing = desk.center().add(0.0,1.2,0.0);val wall = point(5,4,4)
                show(desk)
                beat(desk.center()) { click(desk.center(),ModItems.SLIDE_SKETCH) }
                beat(drawing) {
                    val pts = listOf(Vec3(1.4,0.0,0.0),Vec3(0.0,.8,0.0),Vec3(-1.4,0.0,0.0),Vec3(0.0,-.8,0.0))
                    pts.forEachIndexed { i,p -> line(drawing.add(p),drawing.add(pts[(i+1)%4]),ticks=72) }
                }
                beat(desk.center()) { focus(desk.center());scene.effects().indicateSuccess(desk) }
                show(a);show(b);waitFor(16)
                beat(wall) {
                    click(wall,ModItems.SLIDE_SKETCH)
                    val profile = SlideProfile.of(floatArrayOf(1.4f,0f,0f,.8f,-1.4f,0f,0f,-.8f),FloatArray(8),SlideProfile.DEFAULT_TRANSITION)
                    change { it.setCurveProfile(b,profile) };change(b) { it.setCurveProfile(a,profile) }
                }
                beat(wall) { click(wall,ModItems.SLIDE_SKETCH,true);change { it.setCurveProfile(b,null) };change(b) { it.setCurveProfile(a,null) } }
            }
            else -> error(lesson)
        }
    }
}
