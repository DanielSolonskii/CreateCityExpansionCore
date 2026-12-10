package com.example.examplemod.sawmill;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Blocks;

/** The controller supplies a heartbeat only on productive ticks. Clients integrate
 * the same acceleration curve using world time, including when joining mid-cut. */
final class SawRotor extends BlockEntity {
    private static final double TOP_SPEED=13.5, ACCELERATION=.6;
    private long epoch, heartbeat=Long.MIN_VALUE;
    private double initialAngle, initialSpeed, brakeTicks;
    private static final double TRAVEL = 1.15, PERIOD = 80, PARK_TICKS = 16;
    private double startFeed;
    private boolean driven;

    private boolean hasCarriage() {
        return getBlockState().getValue(CircularSaw.MOUNT) == CircularSaw.Mount.FLAT;
    }

    double feed(float partial) {
        if (!hasCarriage()) return 0;
        double ticks = elapsed(partial);
        if (driven) {
            // Resume from the current position if power returns during retraction.
            double phase = Math.acos(1 - 2 * startFeed / TRAVEL) + (ticks % PERIOD) * (2 * Math.PI / PERIOD);
            return TRAVEL * .5 * (1 - Math.cos(phase));
        }
        double t = Math.min(1, ticks / PARK_TICKS);
        return startFeed * (1 - t*t*(3 - 2*t));
    }

    SawRotor(BlockPos pos, BlockState state){super(Sawmill.ROTOR.get(),pos,state);}

    void drive(){
        heartbeat=level.getGameTime();
        if(!driven)transition(true);
    }

    private double elapsed(float partial){return Math.max(0,level.getGameTime()-epoch+partial);}
    private double speed(){
        double t=elapsed(0);
        return driven?Math.min(TOP_SPEED,initialSpeed+ACCELERATION*t):
                brakeTicks==0?0:initialSpeed*Math.max(0,1-t/brakeTicks);
    }
    double angle(float partial){
        double t=elapsed(partial);
        if(driven){
            double ramp=Math.min(t,(TOP_SPEED-initialSpeed)/ACCELERATION);
            return initialAngle+initialSpeed*ramp+ACCELERATION*ramp*ramp/2+TOP_SPEED*(t-ramp);
        }
        if(brakeTicks==0)return initialAngle;
        double coast=Math.min(brakeTicks,t);
        return initialAngle+initialSpeed*coast*(1-coast/(2*brakeTicks));
    }

    private void transition(boolean running){
        double phase=angle(0)%360, velocity=speed();
        startFeed=feed(0);
        epoch=level.getGameTime();
        initialAngle=phase;
        initialSpeed=velocity;
        driven=running;
        // Ease to a whole tooth pitch so the resting mesh lines up.
        double distance=Math.ceil((phase+velocity*12)/22.5)*22.5-phase;
        brakeTicks=velocity>0?2*distance/velocity:0;
        if(running)setMoving(true);
        level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
        setChanged();
    }
    private void setMoving(boolean value){
        var foot=getBlockState();
        // A saw straddling a chunk boundary must switch meshes as a whole.
        for(int i=0;i<9;i++)if(!level.hasChunkAt(worldPosition.offset(CircularSaw.offset(foot,i))))return;
        for(int i=0;i<9;i++){
            var pos=worldPosition.offset(CircularSaw.offset(foot,i));
            var cell=level.getBlockState(pos);
            if(CircularSaw.matches(cell,foot.setValue(CircularSaw.CELL,i)) && cell.getValue(CircularSaw.MOVING)!=value)
                level.setBlock(pos,cell.setValue(CircularSaw.MOVING,value),Block.UPDATE_CLIENTS);
        }
    }
    void tick(Level world){
        if(!world.isClientSide){
            if(driven && heartbeat<world.getGameTime()-1)transition(false);
            if(!driven && getBlockState().getValue(CircularSaw.MOVING) && elapsed(0)>=brakeTicks && feed(0)<=0)setMoving(false);
        }else if(driven && hasCarriage()){
            cutParticles(world);
        }else if(driven && world.random.nextInt(3)==0){
            var s=getBlockState();
            var x=Vec3.atLowerCornerOf(CircularSaw.across(s).getNormal());
            var y=Vec3.atLowerCornerOf(CircularSaw.rise(s).getNormal());
            var center=Vec3.atCenterOf(worldPosition).add(y.scale(1.125)).add(x.cross(y).scale(.0625));
            double a=world.random.nextDouble()*.7-.35;
            var tooth=center.add(x.scale(Math.cos(a)*1.23)).add(y.scale(Math.sin(a)*1.23));
            var v=y.scale(.07+world.random.nextDouble()*.07).add(x.scale(.035));
            world.addParticle(new BlockParticleOption(ParticleTypes.BLOCK,Blocks.OAK_PLANKS.defaultBlockState()),tooth.x,tooth.y,tooth.z,v.x,v.y,v.z);
        }
    }
    private void cutParticles(Level world) {
        var state = getBlockState();
        var forward = Vec3.atLowerCornerOf(CircularSaw.rise(state).getNormal());
        var side = Vec3.atLowerCornerOf(CircularSaw.across(state).getNormal());
        var center = Vec3.atCenterOf(worldPosition).add(forward.scale(1.125 + feed(0))).add(0, .0625, 0);
        for (int i = 0; i < 3; i++) {
            double arc = (world.random.nextDouble() - .5) * .65;
            var edge = center.add(forward.scale(1.3125 * Math.cos(arc))).add(side.scale(1.3125 * Math.sin(arc)));
            var logPos = BlockPos.containing(edge);
            var wood = world.getBlockState(logPos);
            if (!wood.is(net.minecraft.tags.BlockTags.LOGS)) continue;
            var contact = new net.minecraft.world.phys.AABB(logPos).clip(center, edge);
            if (contact.isEmpty()) continue;
            var point = contact.get().subtract(forward.scale(.025));
            var spray = side.scale(.06 + world.random.nextDouble() * .09).subtract(forward.scale(.04));
            world.addParticle(new BlockParticleOption(ParticleTypes.BLOCK, wood), point.x, point.y, point.z,
                    spray.x, .045 + world.random.nextDouble() * .065, spray.z);
        }
    }

    private void writeMotion(CompoundTag tag){
        tag.putDouble("Feed", startFeed);tag.putLong("Epoch",epoch);tag.putBoolean("Drive",driven);tag.putDouble("Angle",initialAngle);
        tag.putDouble("Speed",initialSpeed);tag.putDouble("Brake",brakeTicks);
    }
    protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registry){super.saveAdditional(tag,registry);writeMotion(tag);}
    protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registry){
        super.loadAdditional(tag,registry);
        startFeed=Math.clamp(tag.getDouble("Feed"),0,TRAVEL);epoch=tag.getLong("Epoch");driven=tag.getBoolean("Drive");initialAngle=tag.getDouble("Angle");
        initialSpeed=tag.getDouble("Speed");brakeTicks=tag.getDouble("Brake");
    }
    public CompoundTag getUpdateTag(HolderLookup.Provider registry){var tag=new CompoundTag();writeMotion(tag);return tag;}
    public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
}
