package com.example.examplemod.sawmill;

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
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import java.util.UUID;

final class MillMachine extends BlockEntity implements MachineDisplaySource {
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
    void work(ServerLevel level){
        var owner=city==null?null:CityManager.get(level.getServer().overworld()).getCity(city);
        var timber=Timber.at(level.getBiome(worldPosition));
        var plan=SawmillPlan.current();
        var facing=getBlockState().getValue(MillController.FACING);
        var rotation=MineBlueprints.rotation(facing);
        BlockPos port=null;
        MineGatewayBuffer output=null;
        var lamps = new ArrayList<BlockPos>(4);
        var screens = new ArrayList<MachineDisplayBlockEntity>(2);
        String fault = null;
        SawRotor rotor=null;
        for(var part:plan.parts()){
            var pos=plan.worldPosition(part.position(),worldPosition,facing);
            if(!level.hasChunkAt(pos)){fault="Часть лесопилки не загружена";break;}
            if(DomeTree.examplePart(plan,part))continue;
            var actual=level.getBlockState(pos);
            if(!actual.is(part.block()) || part.block() instanceof CircularSaw && !CircularSaw.matches(actual,MineBlueprints.rotate(part.state(),rotation))){
                fault="Не собрана · "+pos.toShortString();break;
            }
            if(actual.getBlock() instanceof BulbBlock) lamps.add(pos);
            if(actual.getBlock() instanceof MachineDisplayBlock && level.getBlockEntity(pos) instanceof MachineDisplayBlockEntity screen) screens.add(screen);
            if(actual.is(CreateCityExpansionCore.MINE_POWER_PORT.get()))port=pos;
            if(actual.is(CreateCityExpansionCore.MINE_GATEWAY.get()) && level.getBlockEntity(pos) instanceof MineGatewayBlockEntity gateway)output=gateway.output();
            if(actual.getBlock() instanceof CircularSaw && CircularSaw.isFoot(actual) && level.getBlockEntity(pos) instanceof SawRotor found)rotor=found;
        }
        boolean assembled = fault == null;
        var grid = DevicesSavedData.load(level);
        var device = port == null ? null : grid.getDevice(port, MinePowerPortDevice.class);
        boolean connected = device != null && device.isValid();
        double volts = connected ? device.getVoltage() : 0;
        double amps = connected ? device.getCurrent() : 0;
        double watts = connected ? device.getPower() : 0;
        if (assembled) {
            for (var screen : screens) screen.bind(worldPosition);
            if (volts > 0.01) {
                for (var lamp : lamps) {
                    if (grid.getDevice(lamp, BulbDevice.class) instanceof DomeLampSupply supply)
                        supply.ccec$supplyUntil(level.getGameTime() + 1);
                }
            }
        }

        String mode;
        var electrical = volts < .01 ? MachineTelemetry.Status.NO_POWER
                : volts > 600 || watts > 15000 ? MachineTelemetry.Status.UNSAFE
                : volts < 500 ? MachineTelemetry.Status.WARNING : MachineTelemetry.Status.READY;
        if (!assembled) {
            mode = "UNFORMED"; status = fault;
        } else if (owner == null || owner.getUnlockedBlueprintTier(Structure.SAWMILL) < 1) {
            mode = "RESEARCH_REQUIRED"; status = "Требуется исследование ботаника";
        } else if (timber == null) {
            mode = "NO_TIMBER"; status = "Нет подходящей древесины";
        } else if (!DomeTree.ready(level,plan,worldPosition,facing)) {
            mode = "TREE_REQUIRED"; status = "Нужно дерево в центре: 3 блока ствола и 5 блоков листвы";
        } else if (output == null || !output.canInsert(new ItemStack(timber.log))) {
            mode = "OUTPUT_BLOCKED"; status = "Выход заполнен";
        } else {
            MinePowerDemand.publishWatts(level,port,10000);
            if (electrical == MachineTelemetry.Status.READY && watts >= 8500 && watts <= 15000) {
                mode = "RUNNING"; status = "Идёт заготовка";
                if (rotor != null) rotor.drive();
                credit += timber.perMinute;
                if (credit >= 1200) {
                    credit -= 1200;
                    output.insertExact(new ItemStack(timber.log));
                }
                setChanged();
            } else {
                if (electrical == MachineTelemetry.Status.READY) electrical = MachineTelemetry.Status.WARNING;
                mode = electrical == MachineTelemetry.Status.UNSAFE ? "OVERLOAD" : volts < .01 ? "NO_POWER" : "LOW_POWER";
                status = "Нужно питание 500–600 В · 10 кВт";
            }
        }

        // State changes are immediate. Limit routine meter and inventory packets to twice a second.
        long now = level.getGameTime();
        if (mode.equals(instruments.state()) && now - lastSync < 10) return;
        lastSync = now;
        var next = new MachineTelemetry(assembled, 1, timber == null ? null : BuiltInRegistries.ITEM.getKey(timber.log),
                mode, status, assembled ? electrical : MachineTelemetry.Status.INCOMPLETE,
                new MachineTelemetry.Power(volts, amps, watts, 10000, 500, 600, 8500d/600, 15000d/500, 8500, 15000),
                new MachineTelemetry.Production(0, 0, timber == null ? 0 : timber.perMinute,
                        output == null ? 0 : output.itemCount(), gatewayCapacity(output, timber), true));
        if (!next.equals(instruments)) {
            instruments = next;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
        }
    }

    private static int gatewayCapacity(MineGatewayBuffer output, Timber timber) {
        if (output == null) return 0;
        var slots = output.handler();
        int capacity = 0;
        for (int slot = 0; slot < slots.getSlots(); slot++) {
            var stack = slots.getStackInSlot(slot);
            int max = stack.isEmpty() ? (timber == null ? 64 : timber.log.getDefaultMaxStackSize()) : stack.getMaxStackSize();
            capacity += Math.min(slots.getSlotLimit(slot), max);
        }
        return capacity;
    }

    @Override public MachineTelemetry telemetry() { return instruments; }
    @Override public Role displayRole() { return Role.CONTROLLER; }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.put("Instruments", instruments.save());
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){super.saveAdditional(t,r);if(city!=null)t.putUUID("city",city);t.putInt("credit",credit);}
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){super.loadAdditional(t,r);if(t.contains("Instruments")){instruments=MachineTelemetry.read(t.getCompound("Instruments"));return;}city=t.hasUUID("city")?t.getUUID("city"):null;credit=Math.clamp(t.getInt("credit"),0,1199);}
}
