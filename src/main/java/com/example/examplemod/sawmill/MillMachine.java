package com.example.examplemod.sawmill;

import com.example.examplemod.multiblock.BlueprintMaterials;
import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.electrical.MinePowerPortDevice;
import com.example.examplemod.mine.MinePowerDemand;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.multiblock.MineBlueprints;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import com.example.examplemod.machine.*;
import com.example.examplemod.mine.MineGatewayBuffer;
import com.example.examplemod.mine.MineGatewayBlockEntity;
import com.george_vi.electroenergetics.content.bulb.BulbBlock;
import com.george_vi.electroenergetics.content.bulb.BulbDevice;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import java.util.ArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import java.util.UUID;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.city.CityProtectionManager;
import net.minecraft.world.phys.BlockHitResult;

public final class MillMachine extends BlockEntity implements MachineDisplaySource {
    private MachineTelemetry instruments = MachineTelemetry.EMPTY;
    private long lastSync = Long.MIN_VALUE;
    UUID city;
    private int credit;
    String status="Ожидание";
    MillMachine(BlockPos pos,BlockState state){super(Sawmill.MACHINE.get(),pos,state);}
    void bind(ServerPlayer player){
        var member=CityManager.get(player.serverLevel().getServer().overworld()).getMemberCity(player.getUUID());
        if(member!=null){city=member.getId();setChanged();}
    }
    private final Greenhouse[] beds={new Greenhouse(),new Greenhouse()};
    private final Greenhouse.Layout[] layouts=new Greenhouse.Layout[2];
    private final Plan[] versions=new Plan[2];
    private Greenhouse.Layout thirdLeft;

    private final boolean[] feeding = new boolean[2];
    boolean fertilized(int index){ return feeding[index]; }
    MachineTelemetry bed(int index){ return beds[index].view; }

    private Plan detect(ServerLevel world,Direction face){
        var cap=worldPosition.relative(face.getOpposite(),6).above(4);
        boolean legacy=world.hasChunkAt(cap) && BlueprintMaterials.matches(net.minecraft.world.level.block.Blocks.OXIDIZED_COPPER_GRATE.defaultBlockState(),world.getBlockState(cap))
                && !world.getBlockState(cap.above(2)).is(net.minecraft.world.level.block.Blocks.SEA_LANTERN);
        // Each tier is a complete editable plan. Its newest gateway identifies the upgrade.
        for(int i=1;i>=0;i--){
            var targetTier=i==1?Tier.III:Tier.II;
            var plan=legacy?SawmillPlan.legacy(targetTier):SawmillPlan.current(targetTier);
            if(versions[i]!=plan){
                layouts[i]=Greenhouse.locate(plan,i);
                versions[i]=plan;
                if(i==1)thirdLeft=Greenhouse.locate(plan,0);
            }
            var marker=plan.worldPosition(layouts[i].output(),worldPosition,face);
            if(world.hasChunkAt(marker) && world.getBlockState(marker).is(CreateCityExpansionCore.MINE_GATEWAY.get()))return plan;
        }

        return legacy?SawmillPlan.legacy(Tier.I):SawmillPlan.current();
    }

    private java.util.List<DomeCrop> options(ServerLevel world){
        return DomeCrop.options(com.example.examplemod.climate.ClimateLedger.productionBiome(world,worldPosition));
    }

    public MachineTelemetry greenhouse(BlockPos pos){
        for(var bed:beds)if(pos.equals(bed.screen) && bed.view.assembled())return bed.view;
        return null;
    }

    public void control(ServerPlayer player,BlockHitResult hit){
        var world=player.serverLevel();
        var member=CityManager.get(world.getServer().overworld()).getMemberCity(player.getUUID());
        if(player.isSpectator() || member==null || !member.getId().equals(city)
                || !CityProtectionManager.canModify(world,player,worldPosition)
                || !CityProtectionManager.canModify(world,player,hit.getBlockPos()))return;
        var pos=hit.getBlockPos();
        var delta=hit.getLocation().subtract(pos.getCenter());
        double x=delta.dot(net.minecraft.world.phys.Vec3.atLowerCornerOf(hit.getDirection().getCounterClockWise().getNormal()));
        for(int i=0;i<2;i++){
            var bed=beds[i];
            if(!pos.equals(bed.screen) || !bed.view.assembled())continue;
            if(delta.y < -.17)bed.cycle(options(world),null,0);
            else if(delta.y>.035 && Math.abs(x)>.12)
                bed.cycle(options(world),beds[1-i].view.assembled()?beds[1-i].selected:null,x<0?-1:1);
            else return;
            lastSync=-100;
            setChanged();
        }
    }

    private final com.example.examplemod.multiblock.StructureWatch watch=new com.example.examplemod.multiblock.StructureWatch();
    private final ArrayList<BlockPos> lamps=new ArrayList<>(), screens=new ArrayList<>();
    private BlockPos port,outlet,saw;
    private String fault;
    private boolean treeReady;

    void work(ServerLevel level){
        var owner=city==null?null:CityManager.get(level.getServer().overworld()).getCity(city);
        var biome=com.example.examplemod.climate.ClimateLedger.productionBiome(level,worldPosition);
        var timber=Timber.at(biome);
        var facing=getBlockState().getValue(MillController.FACING);
        var plan=detect(level,facing);
        int tier=plan.tier().level();
        if (fault != null || !watch.fresh(level,plan,worldPosition,facing)) {
            var rotation=MineBlueprints.rotation(facing);
            port=outlet=saw=null;
            lamps.clear();
            screens.clear();
            fault=null;
            for(var part:plan.parts()){
                var pos=plan.worldPosition(part.position(),worldPosition,facing);
                if(!level.hasChunkAt(pos)){fault="Часть биокупола не загружена";break;}
                if(DomeTree.examplePart(plan,part))continue;
                var actual=level.getBlockState(pos);
                if(!BlueprintMaterials.matches(part.state(),actual) || part.block() instanceof CircularSaw && !CircularSaw.matches(actual,MineBlueprints.rotate(part.state(),rotation))){
                    fault="Не собрана · "+pos.toShortString();break;
                }
                if(actual.getBlock() instanceof BulbBlock) lamps.add(pos);
                if(actual.getBlock() instanceof MachineDisplayBlock && level.getBlockEntity(pos) instanceof MachineDisplayBlockEntity screen) screens.add(pos);
                if(actual.is(CreateCityExpansionCore.MINE_POWER_PORT.get()))port=pos;
                if(part.addedIn()==Tier.I && actual.is(CreateCityExpansionCore.MINE_GATEWAY.get()) && level.getBlockEntity(pos) instanceof MineGatewayBlockEntity gateway)outlet=pos;
                if(actual.getBlock() instanceof CircularSaw && CircularSaw.isFoot(actual) && level.getBlockEntity(pos) instanceof SawRotor found)saw=pos;
            }
            treeReady=fault==null && DomeTree.ready(level,plan,worldPosition,facing);
            if(fault==null)watch.remember(level,plan,worldPosition,facing);
        }
        boolean assembled = fault == null;
        var output=outlet!=null && level.getBlockEntity(outlet) instanceof MineGatewayBlockEntity gateway ? gateway.output() : null;
        var rotor=saw!=null && level.getBlockEntity(saw) instanceof SawRotor found ? found : null;
        var grid = DevicesSavedData.load(level);
        var device = port == null ? null : grid.getDevice(port, MinePowerPortDevice.class);
        boolean connected = device != null && device.isValid();
        double volts = connected ? device.getVoltage() : 0;
        double amps = connected ? device.getCurrent() : 0;
        double watts = connected ? device.getPower() : 0;
        if (assembled) {
            for (var pos : screens) if(level.getBlockEntity(pos) instanceof MachineDisplayBlockEntity screen) screen.bind(worldPosition);
            if (volts > 0.01) {
                for (var lamp : lamps) {
                    if (grid.getDevice(lamp, BulbDevice.class) instanceof DomeLampSupply supply)
                        supply.ccec$supplyUntil(level.getGameTime() + 1);
                }
            }
        }

        String mode;
        boolean researched=owner!=null && owner.getUnlockedBlueprintTier(Structure.SAWMILL)>=tier;
        boolean ready=assembled && researched && treeReady;
        int active=0;
        if(ready && tier>1){
            var choices=DomeCrop.options(biome);
            for(int i=0;i<tier-1;i++){
                var layout=tier==3 && i==0?thirdLeft:layouts[i];
                // A saved right-hand choice can collide with a crop picked while the wing was removed.
                var other=tier==3?beds[1-i].selected:null;
                if(i==0 && other!=null && other.equals(beds[0].selected))other=null;
                if(beds[i].prepare(level,plan.worldPosition(layout.output(),worldPosition,facing),
                        plan.worldPosition(layout.tank(),worldPosition,facing),choices,other))active++;
            }
        }
        int demand=10000+2500*active;
        var electrical=volts<.01?MachineTelemetry.Status.NO_POWER
                :volts>600 || watts>demand*1.5?MachineTelemetry.Status.UNSAFE
                :volts<500?MachineTelemetry.Status.WARNING:MachineTelemetry.Status.READY;
        boolean wood=timber!=null && output!=null && output.canInsert(new ItemStack(timber.log));
        if(!assembled){
            mode="UNFORMED";status=fault;
        }else if(!researched){
            mode="RESEARCH_REQUIRED";status="Требуется исследование ботаника · "+tier;
        }else if(!ready){
            mode="TREE_REQUIRED";status="Нужно дерево в центре: 3 блока ствола и 5 блоков листвы";
        }else if(!wood && active==0){
            mode=timber==null?"NO_TIMBER":"OUTPUT_BLOCKED";
            status=timber==null?(tier==1?"Нет подходящей древесины":"Нет древесины · проверьте оранжереи"):"Выход заполнен";
        }else{
            MinePowerDemand.publishWatts(level,port,demand);
            boolean powered=electrical==MachineTelemetry.Status.READY && watts>=demand*.85;
            for(int i=0;i<tier-1;i++)beds[i].advance(powered);
            if(powered){
                mode="RUNNING";status=wood?"Идёт заготовка":"Работает оранжерея";
                if(wood){
                    if(rotor!=null)rotor.drive();
                    credit+=timber.perMinute;
                    if(credit>=1200){
                        credit-=1200;
                        output.insertExact(new ItemStack(timber.log));
                        com.example.examplemod.personnel.CityGrowth.produced(level,this,city,"SAWMILL",tier,timber.log,timber.perMinute);
                    }
                }
                setChanged();
            }else{
                if(electrical==MachineTelemetry.Status.READY)electrical=MachineTelemetry.Status.WARNING;
                mode=electrical==MachineTelemetry.Status.UNSAFE?"OVERLOAD":volts<.01?"NO_POWER":"LOW_POWER";
                status="Нужно питание 500–600 В · "+demand/1000d+" кВт";
            }
        }

        // State changes are immediate. Limit routine meter and inventory packets to twice a second.
        long now = level.getGameTime();
        if (mode.equals(instruments.state()) && tier==instruments.tier() && now - lastSync < 10) return;
        lastSync = now;
        var next = new MachineTelemetry(assembled, tier, timber == null ? null : BuiltInRegistries.ITEM.getKey(timber.log),
                mode, status, assembled ? electrical : MachineTelemetry.Status.INCOMPLETE,
                new MachineTelemetry.Power(volts, amps, watts, demand, 500, 600, demand*.85/600, demand*1.5/500, demand*.85, demand*1.5),
                new MachineTelemetry.Production(0, 0, timber == null ? 0 : timber.perMinute,
                        output == null ? 0 : output.itemCount(), output==null?0:output.totalCapacity(), true));
        boolean changed=!next.equals(instruments);
        for(int i=0;i<2;i++){
            var view=ready && i<tier-1?beds[i].snapshot(next):MachineTelemetry.EMPTY;
            changed|=!view.equals(beds[i].view);
            beds[i].view=view;
        }
        if (changed) {
            instruments = next;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
        }
    }

    @Override public MachineTelemetry telemetry() { return instruments; }
    @Override public Role displayRole() { return Role.CONTROLLER; }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.put("Instruments", instruments.save());
        for(int i=0;i<2;i++)if(beds[i].view.assembled()){
            tag.put("Bed"+i,beds[i].view.save());
            tag.putBoolean("Feeding"+i,beds[i].fertilized());
            tag.putLong("Screen"+i,beds[i].screen.asLong());
        }
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    @Override protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){
        super.saveAdditional(t,r);
        if(city!=null)t.putUUID("city",city);
        t.putInt("credit",credit);
        for(int i=0;i<2;i++)t.put("Crop"+i,beds[i].save());
    }
    @Override protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){
        super.loadAdditional(t,r);
        if(t.contains("Instruments")){
            instruments=MachineTelemetry.read(t.getCompound("Instruments"));
            for(int i=0;i<2;i++){
                feeding[i]=t.getBoolean("Feeding"+i);
                beds[i].view=MachineTelemetry.read(t.getCompound("Bed"+i));
                beds[i].screen=BlockPos.of(t.getLong("Screen"+i));
            }
            return;
        }
        city=t.hasUUID("city")?t.getUUID("city"):null;
        credit=Math.clamp(t.getInt("credit"),0,1199);
        for(int i=0;i<2;i++)if(t.contains("Crop"+i))beds[i].load(t.getCompound("Crop"+i));
    }
}
