package com.example.examplemod.climate;

import com.example.examplemod.multiblock.BlueprintMaterials;
import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.*;
import com.example.examplemod.electrical.MinePowerPortDevice;
import com.example.examplemod.machine.*;
import com.example.examplemod.mine.MinePowerDemand;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

public final class ClimateMachine extends BlockEntity implements MachineDisplaySource {
    private final com.example.examplemod.multiblock.PlanPositions coordinates = new com.example.examplemod.multiblock.PlanPositions();
    private BlockPos port;
    private Direction facing = Direction.NORTH;

    private int intensity;
    int intensity() { return intensity; }

    Direction facing() { return facing; }
    private MachineTelemetry telemetry=MachineTelemetry.EMPTY;
    ClimateMachine(BlockPos pos,BlockState state){super(ClimateStation.MACHINE.get(),pos,state);}

    int inspect(ServerLevel level,City city){
        port=null;
        if(city==null || !city.ownsBlock(ClimateLedger.WORLD,worldPosition.getX(),worldPosition.getZ()))return 0;
        var ledger=ClimateLedger.get(level);
        var station=ledger.stations.get(city.getId());
        if(station!=null && station.controller!=null && !worldPosition.equals(station.controller)){
            if(!level.hasChunkAt(station.controller) || level.getBlockState(station.controller).is(ClimateStation.CONTROLLER.get()))return 0;
        }
        int limit=Math.min(3,city.getUnlockedBlueprintTier(Structure.CLIMATE));
        for(int tier=limit;tier>0;tier--){
            var plan=ClimateStation.plan(Tier.values()[tier-1]);
            for(var face:Direction.Plane.HORIZONTAL){
                boolean assembled=true;
                BlockPos power=null, display=null;
                for (int index=0; index<plan.parts().size(); index++) {
                    var part=plan.parts().get(index);
                    var pos=coordinates.at(plan,worldPosition,face,index);
                    if(!level.hasChunkAt(pos) || !BlueprintMaterials.matches(part.state(),level.getBlockState(pos)) || !city.ownsBlock(ClimateLedger.WORLD,pos.getX(),pos.getZ())){
                        assembled=false; break;
                    }
                    if(part.block()==CreateCityExpansionCore.MINE_POWER_PORT.get())power=pos;
                    if(part.block()==CreateCityExpansionCore.TECHNICAL_SCREEN.get())display=pos;
                }
                if(!assembled || power==null || !(level.getBlockEntity(display) instanceof MachineDisplayBlockEntity screen))continue;
                if(station==null)station=ledger.stations.computeIfAbsent(city.getId(),ignored->new ClimateLedger.Station());
                if(station.origin==null){
                    var top=level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE,worldPosition);
                    station.origin=level.getBiome(top).unwrapKey().orElseThrow().location();
                }
                var previousController=station.controller;
                station.controller=worldPosition;
                station.tier=tier;
                if(!worldPosition.equals(previousController))ledger.setDirty();
                facing=face;
                port=power;
                screen.bind(worldPosition);
                return tier;
            }
        }
        if(station!=null && worldPosition.equals(station.controller))station.tier=0;
        return 0;
    }

    private City city;
    private int tier;
    private long nextInspection;
    void tick(ServerLevel level){
        if(level.dimension()!=Level.OVERWORLD)return;
        long now=level.getGameTime();
        if(now>=nextInspection){
            nextInspection=now+20;
            city=CityManager.get(level).getCityAt(ClimateLedger.WORLD,worldPosition);
            tier=inspect(level,city);
        }
        var ledger=ClimateLedger.get(level);
        var station=city==null?null:ledger.stations.get(city.getId());
        boolean formed=tier>0 && station!=null && worldPosition.equals(station.controller);
        boolean active=formed && !station.plan.isEmpty();
        if(active && now%20==0 && !station.plan.keySet().stream().allMatch(city::hasClaim)){
            ledger.cancel(station);
            active=false;
        }
        int amps=active?ClimateRules.currentAmps(station.distance):0;
        double demand=500d*amps;
        var device=port==null?null:DevicesSavedData.load(level).getDevice(port,MinePowerPortDevice.class);
        double v=device==null?0:device.getVoltage(), a=device==null?0:device.getCurrent();
        boolean running=active && station.distance<=(tier==3?4:tier) && v>=500 && v<=600 && a>=amps*.995;
        if(active)MinePowerDemand.publishWatts(level,port,demand);
        if(running){
            if(--station.remaining<=0){
                if(station.plan.keySet().stream().allMatch(city::hasClaim))ledger.finish(station);
                else ledger.cancel(station);
            }
            ledger.setDirty();
        }
        if(now%10!=0)return;
        String status=!formed?"Проверьте сборку, исследование и привязку города":!active?"Готова к планированию":running?"Изменение климата":station.distance>(tier==3?4:tier)?"Требуется повышение тира":"Ожидание питания";
        var next=new MachineTelemetry(formed,tier,null,running?"RUNNING":active?"PAUSED":"IDLE",status,
                !formed?MachineTelemetry.Status.INCOMPLETE:active&&!running?MachineTelemetry.Status.WARNING:MachineTelemetry.Status.READY,
                new MachineTelemetry.Power(v,a,v*a,demand,500,600,amps,amps*1.2,demand,demand*1.44),
                new MachineTelemetry.Production(active && station.duration>0 ? 1d-(double)station.remaining/station.duration:0,
                        active?station.duration/20d:0,0,0,0));
        int nextIntensity = active ? station.intensity : 0;
        if(!next.equals(telemetry) || nextIntensity != intensity){
            intensity = nextIntensity;
            telemetry=next; level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
    }

    public Role displayRole(){return Role.CONTROLLER;}
    public MachineTelemetry telemetry(){return telemetry;}
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
        var tag = telemetry.save();
        tag.putInt("Intensity", intensity);
        tag.putString("Facing", facing.getName());
        return tag;
    }
    @Override public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider lookup) {
        telemetry = MachineTelemetry.read(tag);
        intensity = Math.clamp(tag.getInt("Intensity"), 0, 8);
        var direction = Direction.byName(tag.getString("Facing"));
        facing = direction != null && direction.getAxis().isHorizontal() ? direction : Direction.NORTH;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    @Override public void onDataPacket(net.minecraft.network.Connection connection,ClientboundBlockEntityDataPacket packet,HolderLookup.Provider lookup){handleUpdateTag(packet.getTag(),lookup);}
}
