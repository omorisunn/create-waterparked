package io.tidal.show;

import net.minecraft.core.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.common.NeoForge;

@Mod("tidalshow")
public final class TidalShow {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("tidalshow");
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("tidalshow");
    public TidalShow(IEventBus bus) {
        for (String key:new String[]{"wallpaper_1","wallpaper_2","wallpaper_3","yellow_ceiling","yellow_carpet","white_tile","observation_glass","led_cover","led_cover_2"}) {
            var b=BLOCKS.register(key,()->material(key));
            ITEMS.registerSimpleBlockItem(b);
        }
        BLOCKS.register(bus); ITEMS.register(bus);
        bus.addListener(ReelCue::register);
        NeoForge.EVENT_BUS.register(Director.class);
    }
    private static Block material(String key) {
        var p=BlockBehaviour.Properties.of().strength(1.4f,4f);
        if (key.equals("observation_glass"))
            return new TransparentBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.GLASS));
        if(key.equals("yellow_carpet"))p.sound(SoundType.WOOL);
        if(key.startsWith("wallpaper"))p.sound(SoundType.BAMBOO_WOOD);
        if(key.startsWith("led_cover"))return new Panel(p.noCollission().noOcclusion().lightLevel(s->15));
        return new Block(p);
    }
    private static final class Panel extends Block {
        Panel(Properties p){
            super(p);registerDefaultState(defaultBlockState().setValue(BlockStateProperties.FACING,Direction.DOWN));
        }
        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(BlockStateProperties.FACING);}
        @Override public BlockState getStateForPlacement(BlockPlaceContext c){return defaultBlockState().setValue(BlockStateProperties.FACING,c.getClickedFace());}
        @Override protected VoxelShape getShape(BlockState s,BlockGetter g,BlockPos p,CollisionContext c){
            return switch(s.getValue(BlockStateProperties.FACING)) {
                case UP->box(0,0,0,16,1,16);
                case DOWN->box(0,15,0,16,16,16);
                case SOUTH->box(0,0,0,16,16,1);
                case NORTH->box(0,0,15,16,16,16);
                case EAST->box(0,0,0,1,16,16);
                case WEST->box(15,0,0,16,16,16);
            };
        }
    }
}
