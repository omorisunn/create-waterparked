package io.tidal.show;

import java.util.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.*;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Only the moving parts. Walls, supports, glass tubes and water live in world chunks. */
final class SceneProps {
    private record Leaf(Vec3 p,BlockState state,int side) {}
    private static final class Gate {
        final Vec3 p;
        final BlockPos drive;
        final List<Leaf> leaves;
        float previous, opening;
        long tick = Long.MIN_VALUE;

        Gate(Score.Gate g,List<Leaf> leaves) {
            p=g.p(); drive=g.drive(); this.leaves=leaves;
        }
    }
    private final Score score;
    private final List<Gate> gates=new ArrayList<>();
    private final BitSet fired = new BitSet();
    private Vec3 last;
    private final Minecraft mc=Minecraft.getInstance();
    SceneProps(Score score) {
        this.score=score;
        for(var g:score.gates){
            List<Leaf> parts=new ArrayList<>();
            for(var element:g.parts()){
                var obj=element.getAsJsonObject();
                var id=ResourceLocation.tryParse(obj.get("block").getAsString());
                if(id==null)continue;
                var state=BuiltInRegistries.BLOCK.get(id).defaultBlockState();
                if(!state.isAir())parts.add(new Leaf(Score.vec(obj.get("p")),state,obj.get("sign").getAsInt()));
            }
            gates.add(new Gate(g,parts));
        }
    }
    void rewind(){
        fired.clear();
        last=null;
        for (Gate gate:gates) gate.tick=Long.MIN_VALUE;
    }

    // The two large brass leaves are a visual extension of the real
    // mechanical attachment, including a stopped motor or reversed rotation.
    private float fraction(Gate gate,long tick,float partial) {
        var level=mc.level;
        if(tick!=gate.tick){
            float open=level.getBlockEntity(gate.drive) instanceof SlideAttachmentBlockEntity be
                && be.getEntry()!=null ? be.getEntry().getData().getFloat("DoorOpenF") : 0;
            gate.previous=tick==gate.tick+1 ? gate.opening : open;
            gate.opening=Mth.clamp(open,0,1);
            gate.tick=tick;
            if(gate.previous==0 && open>0){
                level.playLocalSound(gate.p.x,gate.p.y,gate.p.z,SoundEvents.IRON_DOOR_OPEN,SoundSource.BLOCKS,.9f,.62f,false);
                for(int side:new int[]{-1,1})burst(new Score.Cue(gate.p,gate.p.add(-2,-4,side*5),"steam"),side);
            }
            if(gate.previous<1 && open>=1)
                level.playLocalSound(gate.p.x,gate.p.y,gate.p.z,SoundEvents.PISTON_EXTEND,SoundSource.BLOCKS,.53f,.75f,false);
        }
        return Mth.lerp(partial,gate.previous,gate.opening);
    }

    private void crossCues(Vec3 eye){
        Vec3 move=last==null ? Vec3.ZERO : eye.subtract(last);
        // Never sweep the remote gap between a portal's two mouths.
        double length=move.lengthSqr();
        if(length>144)length=0;
        for(int i=fired.nextClearBit(0); i<score.cues.size(); i=fired.nextClearBit(i+1)){
            Score.Cue cue=score.cues.get(i);
            Vec3 v=cue.near().subtract(eye);
            if(v.lengthSqr()>324)continue;
            if(length>1e-6)v=v.add(move.scale(Mth.clamp(-move.dot(v)/length,0.,1.)));
            if(v.lengthSqr()<16 && eye.distanceToSqr(cue.p())<75*75){
                burst(cue,i);
                fired.set(i);
            }
        }
        last=eye;
    }
    private void burst(Score.Cue cue,int seed) {
        Vec3 p=cue.p();
        var level=mc.level;
        if(level==null)return;
        var rnd=new Random(seed*32019L+1523);
        String kind=cue.kind();
        ParticleOptions effect=switch(kind){
            case "steam"->ParticleTypes.CLOUD;
            case "bubbles"->ParticleTypes.BUBBLE_COLUMN_UP;
            case "glow"->ParticleTypes.GLOW;
            case "foam"->ParticleTypes.WHITE_SMOKE;
            case "spark"->ParticleTypes.ELECTRIC_SPARK;
            default->ParticleTypes.SPLASH;
        };
        double spread=switch(kind){case "glow","bubbles"->2.4;case "steam"->.45;default->1.15;};
        int count=switch(kind){case "glow","foam"->13;case "spark"->9;case "splash"->29;default->18;};
        for(int i=0;i<count;i++){
            double a=rnd.nextDouble()*2*Math.PI,r=rnd.nextDouble()*spread;
            double dx=Math.sin(a),dz=Math.cos(a);
            double speed=.012+.053*rnd.nextDouble();
            level.addParticle(effect,true,p.x+r*dx,p.y+rnd.nextDouble()*.68,p.z+r*dz,
                dx*speed,.03+.18*rnd.nextDouble(),dz*speed);
        }
        if(kind.equals("splash"))level.playLocalSound(p.x,p.y,p.z,SoundEvents.PLAYER_SPLASH,SoundSource.BLOCKS,.36f,1.22f,false);
        if(kind.equals("spark"))level.playLocalSound(p.x,p.y,p.z,SoundEvents.COPPER_BULB_TURN_ON,SoundSource.BLOCKS,.42f,.94f,false);
        if(kind.equals("steam"))level.playLocalSound(p.x,p.y,p.z,SoundEvents.FIRE_EXTINGUISH,SoundSource.BLOCKS,.11f,1.17f,false);
    }
    void render(RenderLevelStageEvent event,Vec3 rider,boolean remote,int replayStamp) {
        if(mc.level==null)return;
        var eye=event.getCamera().getPosition();
        if(!remote && rider!=null)crossCues(rider);
        PoseStack pose=event.getPoseStack();
        var buffers=mc.renderBuffers().bufferSource();
        boolean drew=false;
        for(var gate:gates){
            if(eye.distanceToSqr(gate.p)>88*88)continue;
            // A paused or scrubbing editor can still tick its free camera.
            // Interpolate the recorded motor on replay time in that case.
            long tick=replayStamp>=0 ? replayStamp/50 : mc.player.tickCount;
            float partial=replayStamp>=0 ? (replayStamp%50)/50f
                : event.getPartialTick().getGameTimeDeltaPartialTick(false);
            double progress=fraction(gate,tick,partial);
            double shift=7*progress*progress*(3-2*progress);
            for(var leaf:gate.leaves) {
                pose.pushPose();
                pose.translate(leaf.p.x-eye.x,leaf.p.y-eye.y,leaf.p.z-eye.z+shift*leaf.side);
                mc.getBlockRenderer().renderSingleBlock(leaf.state,pose,buffers,LightTexture.pack(leaf.state.getLightEmission(mc.level,BlockPos.containing(leaf.p))>0?15:12,12),OverlayTexture.NO_OVERLAY);
                pose.popPose();drew=true;
            }
        }
        if(drew)buffers.endBatch();
    }
}
