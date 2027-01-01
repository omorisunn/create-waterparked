package io.tidal.show;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.omori_sunny.create_waterparked.content.parkwork.WorkHost;

/** Only timed fountain valves and stage effects use this clock. The slides
 * and continuous fixtures have actual independent water supplies. */
final class Waterworks {
    final Score score;
    private final Set<BlockPos> initialized=new HashSet<>();
    private final Map<BlockPos,Integer> fires=new HashMap<>();
    private int tick;
    Waterworks(Score score){this.score=score;}
    void reset(){tick=0;initialized.clear();fires.clear();}

    // One long fan, then a shorter answer. Follow the pump clock even
    // while a guest explores on foot or switches off the automatic camera.
    static boolean fountainOpen(int tick,int delay) {
        int beat=Math.floorMod(tick-delay,104);
        return tick>=delay && (beat<40 || beat>=60 && beat<84);
    }

    void step(ServerLevel level,ServerPlayer player) {
        int now=tick++;
        if((now&3)!=0)return;
        var eye=player.blockPosition();
        for(var m:score.machines){
            var p=m.pos();
            if(eye.distSqr(p)>144*144 || !level.isLoaded(p))continue;
            if(!(level.getBlockEntity(p) instanceof WorkHost h))continue;
            var w=h.getWork();
            var c=w.getCycle();
            String key=m.id();
            if(!w.getSpec().getId().equals(key))continue;
            if(m.delay()>=0 && key.startsWith("fountain_nozzle")){
                if(initialized.add(p)){
                    c.restore(0,0,0,0);
                    w.changed$create_waterparked();
                }
                // A full jumbo tank would spray for six seconds after shutoff.
                if(fountainOpen(now,m.delay())){
                    int cap=4*w.getSpec().getRate();
                    if(c.getWater()<cap)w.fill(new FluidStack(Fluids.WATER,cap-c.getWater()),FluidAction.EXECUTE);
                }
                continue;
            }
            int seed=Math.floorMod(13*p.getX()+7*p.getZ(),39);
            int period=key.startsWith("wave_maker") ? 64 : 44+seed;
            int edge=(now+seed)/period;
            if(edge<=fires.getOrDefault(p,0))continue;
            fires.put(p,edge);
            boolean changed=false;
            if(key.startsWith("diving_platform"))changed=c.launchDive$create_waterparked();
            else if(key.startsWith("water_cannon"))changed=c.fireCannon$create_waterparked((edge&1)==0);
            else if(key.startsWith("drench_tank"))changed=c.openHatch$create_waterparked();
            else if(key.startsWith("surf_pad"))changed=c.stepOnPad$create_waterparked();
            else if(key.startsWith("wave_maker")){
                var wave=c.getWave$create_waterparked();
                if(wave!=null){
                    var facing=level.getBlockState(p).getValue(BlockStateProperties.HORIZONTAL_FACING);
                    wave.tick(level,p,facing,-1,c.getWater(),15); changed=true;
                }
            }
            if(changed)w.changed$create_waterparked();
        }
        // Press lines run on their own redstone clocks and machine inventories.
        for(var machine:score.stations) {
            if(!machine.kind().equals("freight"))continue;
            var p=machine.start();
            if(eye.distSqr(p)>132*132 || !level.isLoaded(p))continue;
            Freight.step(level,machine,now);
        }
    }
}
