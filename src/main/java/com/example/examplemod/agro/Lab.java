package com.example.examplemod.agro;

import com.example.examplemod.city.*;
import com.example.examplemod.machine.*;
import com.example.examplemod.multiblock.*;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.items.ItemStackHandler;
import java.util.UUID;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.*;

public final class Lab extends BlockEntity implements MachineDisplaySource, com.example.examplemod.multiblock.StructureInspection {
    private final com.example.examplemod.multiblock.StructureWatch watch = new com.example.examplemod.multiblock.StructureWatch();
    private UUID city;
    private int progress;
    public record Supplies(int limestone, int compost, int water) {}
    private Supplies supplies=new Supplies(0,0,0);
    private Supplies sent=supplies;
    public Supplies supplies() { return supplies; }
    private static final int COST=64*20*30;
    private MachineTelemetry meter=MachineTelemetry.EMPTY;
    private AgroPlan layout;
    private AgroPlan selected;
    private boolean waterLeft;
    public boolean waterLeft() { return waterLeft; }
    private AgroPlan resolve(net.minecraft.world.level.Level l) {
        var plan=AgroPlan.current();
        if (!plan.gateway.equals(AgroPlan.AISLE_GATE)) return plan;
        var facing=getBlockState().getValue(Agro.Controller.FACING);
        if (plan.builtIn()) {
            var top=plan.plan.worldPosition(plan.water.above(6),worldPosition,facing);
            if (l.hasChunkAt(top) && l.getBlockState(top).getBlock() instanceof com.simibubi.create.content.fluids.pipes.FluidPipeBlock)
                plan=AgroPlan.vertical();
            else {
                var base=plan.plan.worldPosition(plan.mixer.below(3),worldPosition,facing);
                if (l.hasChunkAt(base) && l.getBlockState(base).is(BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:andesite_casing"))))
                    plan=AgroPlan.tubes();
            }
        }
        var gate=plan.plan.worldPosition(plan.gateway,worldPosition,facing);
        if (!l.hasChunkAt(gate) || l.getBlockState(gate).is(com.example.examplemod.CreateCityExpansionCore.MINE_GATEWAY.get())) return plan;
        // A missing inlet alone does not identify a legacy building.
        var old = AgroPlan.legacy();
        var legacyGate = old.plan.worldPosition(localGate(l, old), worldPosition, facing);
        return l.hasChunkAt(legacyGate) && l.getBlockState(legacyGate).is(com.example.examplemod.CreateCityExpansionCore.MINE_GATEWAY.get())
                ? old : plan;
    }
    private boolean modern;
    boolean modernEffects() { return modern && AgroPlan.current().builtIn(); }
    private boolean built;
    private static final ResourceLocation STONE=ResourceLocation.parse("create:limestone");
    private static final TagKey<Item> ORGANICS=TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","agrolab_organics"));
    final ItemStackHandler input=new com.example.examplemod.mine.GatewayInventory(this::setChanged) {
        public boolean isItemValid(int slot,ItemStack stack) {
            return stack.is(BuiltInRegistries.ITEM.get(STONE)) || stack.is(Items.CALCITE) || stack.is(ORGANICS);
        }
    };
    Lab(BlockPos p,BlockState s) { super(Agro.LAB.get(),p,s); }
    boolean authorize(ServerPlayer user) {
        if (user.isSpectator() || !CityProtectionManager.canModify(user.serverLevel(),user,worldPosition)) return false;
        var owner=CityManager.get(user.serverLevel().getServer().overworld()).getMemberCity(user.getUUID());
        if (owner==null) return false;
        if (city==null) { city=owner.getId(); setChanged(); }
        return city.equals(owner.getId());
    }
    private BlockPos world(BlockPos pos) {
        return layout.plan.worldPosition(pos,worldPosition,getBlockState().getValue(Agro.Controller.FACING));
    }
    // Preserve both earlier floor-level gateway layouts.
    private BlockPos localGate(net.minecraft.world.level.Level l,AgroPlan plan) {
        var facing=getBlockState().getValue(Agro.Controller.FACING);
        for (var candidate : new BlockPos[]{plan.gateway, AgroPlan.RECESSED_GATE, AgroPlan.OLD_GATE}) {
            var p=plan.plan.worldPosition(candidate,worldPosition,facing);
            if (!l.hasChunkAt(p) || l.getBlockState(p).is(com.example.examplemod.CreateCityExpansionCore.MINE_GATEWAY.get()))
                return candidate;
        }
        return plan.gateway;
    }
    BlockPos gateway(net.minecraft.world.level.Level l) {
        var plan=resolve(l);
        return plan.plan.worldPosition(localGate(l,plan),worldPosition,getBlockState().getValue(Agro.Controller.FACING));
    }

    private BlockPos facade(AgroPlan plan, BlockPos pos, BlockPos gate) {
        if (pos.equals(plan.gateway) || pos.equals(plan.gateway.above()))
            pos = pos.subtract(plan.gateway).offset(gate);
        else if (gate.equals(AgroPlan.OLD_GATE) && pos.equals(AgroPlan.RECESSED_GATE.east(2)))
            pos = pos.north();
        return plan.plan.worldPosition(pos, worldPosition, getBlockState().getValue(Agro.Controller.FACING));
    }

    @Override public void findErrors(java.util.List<BlockPos> errors) {
        checkParts(level, resolve(level), errors);
    }

    private boolean checkParts(net.minecraft.world.level.Level l, AgroPlan plan, java.util.List<BlockPos> errors) {
        var gate = localGate(l, plan);
        boolean legacy = plan.gateway.equals(AgroPlan.HIGH_GATE) && !gate.equals(plan.gateway);
        for (var part : plan.plan.parts()) {
            var local = part.position();
            if (legacy && local.equals(AgroPlan.RECESSED_GATE)) continue;
            var pos = facade(plan, local, gate);
            if (!l.hasChunkAt(pos)) return false;
            var actual = l.getBlockState(pos);
            if (legacy && part.block() instanceof com.simibubi.create.content.fluids.pump.PumpBlock
                    && actual.getBlock() instanceof com.simibubi.create.content.fluids.pipes.FluidPipeBlock) continue;
            if (!BlueprintMaterials.matches(part.state(), actual)) {
                if (errors == null) return false;
                errors.add(pos);
            }
        }
        return errors == null || errors.isEmpty();
    }

    private boolean inspect(ServerLevel l) {
        if (!checkParts(l, layout, null)) return false;
        // Seed only after every part passed validation. The drawing owns the flag,
        // so replacing just one board never resets the others.
        for (var part:layout.plan.parts()) {
            if (!part.state().is(Agro.BOARD.get())) continue;
            var pos=part.position();
            if (l.getBlockEntity(world(pos)) instanceof ChalkDrawing drawing)
                drawing.initialize(pos.getX()==layout.water.getX()-1 ? 1 :
                        pos.getX()==layout.product.getX()+1 ? 2 : 3);
        }
        var gate = localGate(l, layout);
        for (var p:layout.screens) if (l.getBlockEntity(facade(layout,p,gate)) instanceof MachineDisplayBlockEntity screen) screen.bind(worldPosition);
        return true;
    }
    private int speed(ServerLevel l,BlockPos local) {
        var p=world(local);
        return l.hasChunkAt(p) && l.getBlockEntity(p) instanceof KineticBlockEntity k ? (int)Math.abs(k.getSpeed()) : 0;
    }
    void work(ServerLevel l) {
        long time=l.getGameTime()+worldPosition.asLong();
        if (time%5!=0) return;
        var face=getBlockState().getValue(Agro.Controller.FACING);
        if (selected!=AgroPlan.current() || (built ? !watch.fresh(l,layout.plan,worldPosition,face) : time%20==0)) {
            selected=AgroPlan.current();
            layout=resolve(l);
            waterLeft=layout.water.getX()>layout.product.getX();
            built=inspect(l);
            if(built)watch.remember(l,layout.plan,worldPosition,face);
        }
        if (!built || !l.hasChunkAt(world(layout.water)) || !l.hasChunkAt(world(layout.product))) {
            show("UNFORMED","Проверьте сборку",0,0,0);
            return;
        }
        var cityData=city==null?null:CityManager.get(l.getServer().overworld()).getCity(city);
        if (cityData==null || cityData.getUnlockedBlueprintTier(BlueprintCatalog.Structure.AGROLAB)<1) {
            show("RESEARCH_REQUIRED","Требуется исследование города",0,0,0);
            return;
        }
        var water=l.getCapability(Capabilities.FluidHandler.BLOCK,world(layout.water),Direction.DOWN);
        var out=l.getCapability(Capabilities.FluidHandler.BLOCK,world(layout.product),Direction.DOWN);
        if (water==null || out==null || water==out) { show("UNFORMED","Проверьте баки",0,0,0); return; }
        int rpm=Math.min(128,Math.min(speed(l,layout.mixer),speed(l,layout.mill)));
        int stone=-1,compost=-1,rocks=0,organics=0;
        for (int i=0;i<input.getSlots();i++) {
            var s=input.getStackInSlot(i);
            if (s.is(BuiltInRegistries.ITEM.get(STONE)) || s.is(Items.CALCITE)) { stone=i; rocks+=s.getCount(); }
            if (s.is(ORGANICS)) { compost=i; organics+=s.getCount(); }
        }
        var fluid=water.getFluidInTank(0);
        supplies=new Supplies(rocks,organics,fluid.is(Fluids.WATER)?fluid.getAmount():0);
        var batch=new FluidStack(Agro.FOOD.get(),4000);
        var dose=new FluidStack(Fluids.WATER,1000);
        int capacity=out.getTankCapacity(0);
        int stored=out.getFluidInTank(0).getAmount();
        if (rpm<16) show("NO_POWER","Жернова и смеситель · от 16 RPM",rpm,stored,capacity);
        else if (out.fill(batch,SIMULATE)!=4000) show("OUTPUT_BLOCKED","Освободите бак удобрений",rpm,stored,capacity);
        else if (stone<0 || compost<0 || water.drain(dose,SIMULATE).getAmount()!=1000)
            show("MISSING_MATERIALS","Нужны известняк или кальцит, компост или навоз и вода",rpm,stored,capacity);
        else {
            progress+=rpm*5;
            if (progress>=COST) {
                if (!inspect(l)) { built=false; progress=COST; return; }
                water.drain(dose,EXECUTE);
                input.extractItem(stone,1,false);
                input.extractItem(compost,1,false);
                supplies=new Supplies(rocks-1,organics-1,supplies.water()-1000);
                stored+=out.fill(batch,EXECUTE);
                com.example.examplemod.personnel.CityGrowth.produced(l,this,city,"AGROLAB",1,null,0);
                progress-=COST;
            }
            setChanged();
            show("RUNNING",rpm+" RPM · "+progress*100/COST+"% · "+stored+" mB",rpm,stored,capacity);
        }
    }
    void mist(net.minecraft.world.level.Level client) {
        if (!modernEffects() || !"RUNNING".equals(meter.state()) || (client.getGameTime()+worldPosition.asLong())%8!=0) return;
        var plan=AgroPlan.current();
        var facing=getBlockState().getValue(Agro.Controller.FACING);
        var basin=plan.plan.worldPosition(plan.mixer.below(2),worldPosition,facing);
        var random=client.random;
        double x=basin.getX()+.25+random.nextDouble()*.5, z=basin.getZ()+.25+random.nextDouble()*.5;
        client.addParticle(net.minecraft.core.particles.ParticleTypes.BUBBLE_POP,x,basin.getY()+.9,z,0,.02,0);
        if (random.nextBoolean())
            client.addParticle(new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(.67f,.88f,.46f),.65f),
                    x,basin.getY()+1,z,0,.09,0);
        if (random.nextInt(4)==0) {
            var plant=plan.plan.worldPosition(new BlockPos(-5,1,4),worldPosition,facing);
            client.addParticle(net.minecraft.core.particles.ParticleTypes.FALLING_WATER,
                    plant.getX()+.5,plant.getY()+1.08,plant.getZ()+.5,0,0,0);
        }
    }

    private final com.example.examplemod.machine.ProgressSync updates = new com.example.examplemod.machine.ProgressSync();
    private void show(String state,String text,int rpm,int stored,int capacity) {
        var next=new MachineTelemetry(built,1,BuiltInRegistries.ITEM.getKey(Agro.BUCKET.get()),state,text,
                state.equals("RUNNING")?MachineTelemetry.Status.READY:MachineTelemetry.Status.WARNING,MachineTelemetry.EMPTY.power(),
                new MachineTelemetry.Production((double)progress/COST,rpm<16?0:1920d/rpm,rpm<16?0:rpm/8d,stored,capacity));
        boolean changed=modern!=layout.builtIn();
        modern=layout.builtIn();
        boolean notify=updates.send(level.getGameTime(),meter,next,changed || !sent.equals(supplies));
        meter=next;
        if (notify) {
            sent=supplies;
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
    }
    public MachineTelemetry telemetry() { return meter; }
    public Role displayRole() { return Role.CONTROLLER; }
    public CompoundTag getUpdateTag(HolderLookup.Provider r) {
        var t=new CompoundTag();
        t.put("Meter",meter.save());
        t.putBoolean("Modern",modern);
        t.putBoolean("WaterLeft",waterLeft);
        t.putInt("Limestone",supplies.limestone());
        t.putInt("Compost",supplies.compost());
        t.putInt("Water",supplies.water());
        return t;
    }
    public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r) {
        super.saveAdditional(t,r);
        if (city!=null) t.putUUID("City",city);
        t.putInt("Work",progress);
        t.put("Input",input.serializeNBT(r));
    }
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r) {
        super.loadAdditional(t,r);
        if (t.hasUUID("City")) city=t.getUUID("City");
        progress=Math.clamp(t.getInt("Work"),0,COST);
        if (t.contains("Input")) input.deserializeNBT(r,t.getCompound("Input"));
        if (t.contains("Meter")) {
            modern=t.getBoolean("Modern");
            waterLeft=t.getBoolean("WaterLeft");
            meter=MachineTelemetry.read(t.getCompound("Meter"));
            supplies=new Supplies(t.getInt("Limestone"),t.getInt("Compost"),t.getInt("Water"));
        }
    }
}