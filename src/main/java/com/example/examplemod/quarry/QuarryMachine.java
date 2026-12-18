package com.example.examplemod.quarry;

import com.example.examplemod.city.*;
import com.example.examplemod.electrical.MinePowerPortDevice;
import com.example.examplemod.machine.*;
import com.example.examplemod.mine.*;
import com.example.examplemod.multiblock.*;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.UUID;

final class QuarryMachine extends BlockEntity implements MachineDisplaySource, com.example.examplemod.multiblock.StructureInspection {
    private final com.example.examplemod.multiblock.PlanPositions coordinates = new com.example.examplemod.multiblock.PlanPositions();
    final QuarryBridge bridge=new QuarryBridge();
    private boolean legacyConsole;
    private UUID city;
    private String selected="minecraft:stone", cutting="minecraft:stone";
    private int credit;
    private boolean ready,paused;
    private MachineTelemetry instruments=MachineTelemetry.EMPTY;
    private long machineTicks,stamp;
    private final KeyPress leftPress=new KeyPress(),rightPress=new KeyPress(),pausePress=new KeyPress();

    private static final class KeyPress {
        long event=-100,localTick=-100;
        void press(long tick){event=tick;localTick=tick;}
        void receive(long tick,long sent,long now){
            if(event==tick)return;
            event=tick;
            localTick=now-Math.max(0,sent-tick);
        }
    }
    private double age(KeyPress key,float partial){
        return level==null?100:Math.max(0,level.getGameTime()-key.localTick+partial);
    }
    private static double ease(double t){
        t=Math.clamp(t,0,1);
        return t*t*(3-2*t);
    }
    double arrowDepth(int direction,float partial){
        double ticks=age(direction<0?leftPress:rightPress,partial);
        return ease(ticks/2)*(1-ease((ticks-5)/4));
    }
    double pauseDepth(float partial){
        double progress=ease(age(pausePress,partial)/2);
        return paused?progress:1-progress;
    }
    QuarryMachine(BlockPos p,BlockState s){super(Quarry.MACHINE.get(),p,s);}
    private static CityManager cities(ServerLevel level){return CityManager.get(level.getServer().overworld());}
    void bind(ServerPlayer p){
        var member=cities(p.serverLevel()).getMemberCity(p.getUUID());
        if(member!=null && city==null){city=member.getId();setChanged();}
    }
    private boolean authorized(ServerPlayer p){
        if(p.isSpectator())return false;
        if(city==null){
            if(!CityProtectionManager.canModify(p.serverLevel(),p,worldPosition))return false;
            bind(p);
        }
        var member=cities(p.serverLevel()).getMemberCity(p.getUUID());
        if(member!=null && member.getId().equals(city))return true;
        p.displayClientMessage(Component.translatable("quarry.city"),true);return false;
    }
    void sample(ServerPlayer p,ItemStack stack){
        if(!authorized(p))return;
        var id=BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        var rock=QuarryRocks.find(id);
        if(rock==null)return;
        var samples=QuarrySamples.get(p.serverLevel());
        boolean discovery=rock.sample() && !samples.knows(city,id);
        if(discovery)samples.unlock(city,id);
        select(id);
        if(discovery)p.displayClientMessage(Component.translatable("quarry.discovered",rock.item().getDescription()),true);
        else describe(p);
    }
    void change(ServerPlayer p,int step){
        if(!authorized(p))return;
        var samples=QuarrySamples.get(p.serverLevel());
        var available=QuarryRocks.rocks.stream().filter(r->!r.sample() || samples.knows(city,r.id())).toList();
        if(available.isEmpty())return;
        int i=available.indexOf(QuarryRocks.find(selected));
        String next=available.get(Math.floorMod(i+step,available.size())).id();
        if(!next.equals(selected)){
            if(step<0)leftPress.press(p.serverLevel().getGameTime());
            else rightPress.press(p.serverLevel().getGameTime());
        }
        select(next);describe(p);
    }
    private void select(String id){
        selected=id;
        if(QuarryRocks.find(cutting)==null){credit=0;ready=false;}
        if(credit==0 && !ready)cutting=id;
        sync();
    }
    void pause(ServerPlayer p){if(authorized(p)){paused=!paused;pausePress.press(p.serverLevel().getGameTime());sync();describe(p);}}
    boolean parkForTurn(ServerLevel world){
        bridge.park(world,worldPosition,false);
        if(!bridge.pieces.isEmpty())return false;
        machineTicks=0;checked=false;sync();
        return true;
    }
    void describe(ServerPlayer p){
        var rock=QuarryRocks.find(selected);
        p.displayClientMessage(Component.translatable(paused?"quarry.paused":"quarry.selection",
                rock==null?selected:rock.item().getDescription(),rock==null?0:rock.rate()),true);
    }
    String sampleId(){return selected;}
    String loadId(){return cutting;}
    boolean paused(){return paused;}
    double animation(float partial){return machineTicks+(instruments.state().equals("RUNNING") && level!=null?Math.max(0,level.getGameTime()-stamp+partial):0);}
    private void sync(){setChanged();if(level!=null)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    @Override public void findErrors(java.util.List<BlockPos> errors) {
        var facing = getBlockState().getValue(QuarryController.FACING);
        inspect(QuarryPlan.forAssembly(level, worldPosition, facing), facing, errors);
    }

    private boolean inspect(QuarryPlan plan, Direction facing, java.util.List<BlockPos> errors) {
        for (int index = 0; index < plan.plan.parts().size(); index++) {
            var part = plan.plan.parts().get(index);
            var pos = coordinates.at(plan.plan, worldPosition, facing, index);
            if (!level.hasChunkAt(pos)) return false;
            var actual = level.getBlockState(pos);
            boolean matched;
            if (plan.moving.containsKey(part.position())) {
                matched = bridge.pieces.containsKey(part.position()) ? actual.isAir() : bridge.matches(part.state(), actual);
            } else if (QuarryFloor.cell(plan.plan, part)) {
                matched = QuarryFloor.accepts(actual);
            } else if (part.state().isAir()) {
                matched = actual.isAir();
            } else {
                matched = BlueprintMaterials.matches(part.state(), actual);
                if (matched && actual.is(Quarry.CONTROLLER.get()))
                    matched = actual.getValue(QuarryController.WING) == part.state().getValue(QuarryController.WING);
                if (matched && actual.getBlock() instanceof com.simibubi.create.content.kinetics.belt.BeltBlock)
                    matched = QuarryBelt.matches(level, pos, plan, part.position(), facing);
            }
            if (!matched) {
                if (errors == null) return false;
                errors.add(pos);
            }
        }
        return errors == null || errors.isEmpty();
    }

    void work(ServerLevel level){
        var facing=getBlockState().getValue(QuarryController.FACING);
        var plan=QuarryPlan.forAssembly(level,worldPosition,facing);
        if(legacyConsole){
            var wing=QuarryController.other(getBlockState(),worldPosition);
            if(level.hasChunkAt(wing) && com.example.examplemod.territory.LandGuard.canTransfer(level,worldPosition,wing)){
                if(level.isEmptyBlock(wing))level.setBlockAndUpdate(wing,getBlockState().setValue(QuarryController.WING,true));
                legacyConsole=false;setChanged();
            }
        }
        // Recheck the whole cut at 1 Hz. Check the actual energy port and gateway on every transfer.
        if(Math.floorMod(level.getGameTime()+worldPosition.hashCode(),20)==0 || !checked){
            checked=true;assembled=true;
            assembled = inspect(plan, facing, null);
            if(assembled)for(var cell:plan.screens){
                var pos=plan.plan.worldPosition(cell,worldPosition,facing);
                if(level.getBlockEntity(pos) instanceof MachineDisplayBlockEntity screen)screen.bind(worldPosition);
            }
        }
        var port=plan.plan.worldPosition(plan.port,worldPosition,facing);
        var gateway=plan.plan.worldPosition(plan.gateway,worldPosition,facing);
        var out=assembled && level.hasChunkAt(gateway) && level.getBlockEntity(gateway) instanceof MineGatewayBlockEntity be?be.output():null;
        var device=assembled && level.hasChunkAt(port)?DevicesSavedData.load(level).getDevice(port,MinePowerPortDevice.class):null;
        double v=device==null?0:device.getVoltage(),a=device==null?0:device.getCurrent(),w=device==null?0:device.getPower();
        var owner=city==null?null:cities(level).getCity(city);
        var rock=QuarryRocks.find(cutting);
        String mode;
        if(!assembled || out==null)mode="UNFORMED";
        else if(!level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD))mode="WRONG_DIMENSION";
        else if(owner==null || owner.getUnlockedBlueprintTier(Structure.QUARRY)==0)mode="RESEARCH_REQUIRED";
        else if(paused)mode="PAUSED";
        else if(rock==null || rock.sample() && !QuarrySamples.get(level).knows(city,rock.id()))mode="NO_SAMPLE";
        else if(ready && !out.canInsert(new ItemStack(rock.item())))mode="OUTPUT_BLOCKED";
        else{
            MinePowerDemand.publishWatts(level,port,10000);
            if(v>600 || w>15000)mode="OVERLOAD";
            else if(v<500 || w<8500)mode=v<.01?"NO_POWER":"LOW_POWER";
            else if(!bridge.start(level,worldPosition,facing,plan)){
                mode="UNFORMED";assembled=false;checked=false;
            }else{
                mode="RUNNING";
                if(!ready){credit+=rock.rate();if(credit>=1200){credit-=1200;ready=true;}}
                if(ready){
                    var product=new ItemStack(rock.item());
                    if(out.canInsert(product)){
                        out.insertExact(product);
                        com.example.examplemod.personnel.CityGrowth.produced(level,this,city,"QUARRY",1,null,0);
                        ready=false;
                        if(!cutting.equals(selected))credit=0;
                        cutting=selected;
                    }
                    else mode="OUTPUT_BLOCKED";
                }
                if(mode.equals("RUNNING")){
                    machineTicks++;
                    if(machineTicks%8==0)cuttings(level,plan,facing,rock);
                }
                setChanged();
            }
        }
        if(!mode.equals("RUNNING") && !bridge.pieces.isEmpty()){
            bridge.park(level,worldPosition,false);
            if(bridge.pieces.isEmpty()){checked=false;machineTicks=0;sync();}
        }
        long now=level.getGameTime();
        if(!instruments.state().equals(mode) || now%10==0){
            var status=switch(mode){case "RUNNING"->MachineTelemetry.Status.READY;case "NO_POWER"->MachineTelemetry.Status.NO_POWER;
                case "UNFORMED"->MachineTelemetry.Status.INCOMPLETE;case "OVERLOAD"->MachineTelemetry.Status.UNSAFE;default->MachineTelemetry.Status.WARNING;};
            var next=new MachineTelemetry(assembled,1,rock==null?null:BuiltInRegistries.ITEM.getKey(rock.item()),mode,"",status,
                new MachineTelemetry.Power(v,a,w,10000,500,600,8500d/600,30,8500,15000),
                new MachineTelemetry.Production(0,0,rock==null?0:rock.rate(),out==null?0:out.itemCount(),out==null?0:out.totalCapacity(),true));
            if(!next.equals(instruments)){instruments=next;sync();}
        }
    }
    static double cutterX(double ticks){return 4+2.7*Math.sin(ticks*.026);}
    static double bridgeZ(double ticks){return 1.85*Math.sin(ticks*.008);}
    private void cuttings(ServerLevel level,QuarryPlan plan,Direction facing,QuarryRocks.Rock rock){
        var base=plan.plan.worldPosition(plan.bridge,worldPosition,facing);
        var right=facing.getClockWise();
        var back=facing.getOpposite();
        double x=cutterX(machineTicks),z=bridgeZ(machineTicks);
        var particle=new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK,
                ((BlockItem)rock.item()).getBlock().defaultBlockState());
        if(level.random.nextInt(5)==0){
            for(var outlet:plan.exhausts){
                var mouth=plan.plan.worldPosition(outlet,worldPosition,facing).above();
                if(!level.hasChunkAt(mouth) || !level.isEmptyBlock(mouth))continue;
                for(int i=0;i<4;i++){
                    level.sendParticles(particle,mouth.getX()+.4+.2*level.random.nextDouble(),mouth.getY()+.04,
                            mouth.getZ()+.4+.2*level.random.nextDouble(),0,
                            (level.random.nextDouble()-.5)*.045,.09+.06*level.random.nextDouble(),
                            (level.random.nextDouble()-.5)*.045,1);
                }
            }
        }
        level.sendParticles(particle,base.getX()+.5+right.getStepX()*x+back.getStepX()*z,base.getY()-5.95,
                base.getZ()+.5+right.getStepZ()*x+back.getStepZ()*z,3,.18,.06,.18,.035);
    }
    private void refreshFanVisuals(){
        if(level!=null && level.isClientSide)
            QuarryFanVisuals.setRunning(this,!isRemoved() && instruments.state().equals("RUNNING"));
    }
    @Override public void onLoad(){super.onLoad();refreshFanVisuals();}
    @Override public void setRemoved(){super.setRemoved();refreshFanVisuals();}
    private boolean checked,assembled;
    public MachineTelemetry telemetry(){return instruments;}
    public Role displayRole(){return Role.CONTROLLER;}
    public CompoundTag getUpdateTag(HolderLookup.Provider r){
        var t=new CompoundTag();t.put("Meter",instruments.save());writeCommon(t);
        t.putLong("LeftPress",leftPress.event);t.putLong("RightPress",rightPress.event);t.putLong("PausePress",pausePress.event);
        t.putLong("Stamp",level.getGameTime());return t;
    }
    public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    private void writeCommon(CompoundTag t){
        bridge.write(t);
        t.putString("Selected",selected);t.putString("Cutting",cutting);t.putBoolean("Paused",paused);t.putLong("Motion",machineTicks);
    }
    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){
        super.saveAdditional(t,r);t.putBoolean("WideConsole",!legacyConsole);writeCommon(t);if(city!=null)t.putUUID("City",city);t.putInt("Credit",credit);t.putBoolean("Ready",ready);
    }
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){
        super.loadAdditional(t,r);bridge.read(t);selected=t.contains("Selected")?t.getString("Selected"):"minecraft:stone";cutting=t.contains("Cutting")?t.getString("Cutting"):selected;
        paused=t.getBoolean("Paused");machineTicks=t.getLong("Motion");
        if(t.contains("Meter")){
            long sent=t.getLong("Stamp"),now=level==null?sent:level.getGameTime();
            leftPress.receive(t.getLong("LeftPress"),sent,now);
            rightPress.receive(t.getLong("RightPress"),sent,now);
            pausePress.receive(t.getLong("PausePress"),sent,now);
            boolean wasRunning=instruments.state().equals("RUNNING");
            instruments=MachineTelemetry.read(t.getCompound("Meter"));stamp=t.getLong("Stamp");
            if(wasRunning!=instruments.state().equals("RUNNING"))refreshFanVisuals();
            return;}
        legacyConsole=!t.getBoolean("WideConsole");
        city=t.hasUUID("City")?t.getUUID("City"):null;credit=Math.clamp(t.getInt("Credit"),0,1199);ready=t.getBoolean("Ready");checked=false;
    }
}
