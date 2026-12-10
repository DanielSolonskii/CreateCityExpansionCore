package com.example.examplemod.sawmill;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.machine.*;
import com.example.examplemod.mine.*;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import java.util.*;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.*;

final class Greenhouse {
    record Layout(BlockPos output, BlockPos tank) {}
    static Layout locate(Plan plan,int index) {
        BlockPos port=null,tank=null;
        for(var part:plan.parts()){
            if(part.addedIn().level()!=index+2)continue;
            if(part.state().is(CreateCityExpansionCore.MINE_GATEWAY.get()))port=part.position();
            if(part.block() instanceof com.simibubi.create.content.fluids.tank.FluidTankBlock
                    && (tank==null || part.position().getY()<tank.getY()))tank=part.position();
        }
        if(port==null || tank==null)throw new IllegalArgumentException("Для оранжереи нужны бак и шлюз");
        var screen=port.above();
        if(plan.parts().stream().noneMatch(p->p.position().equals(screen) && p.block() instanceof MachineDisplayBlock))
            throw new IllegalArgumentException("Поставьте технический экран над шлюзом оранжереи");
        return new Layout(port,tank);
    }

    private static final ResourceLocation FOOD=ResourceLocation.fromNamespaceAndPath(Sawmill.ID,"fertilizer");
    ResourceLocation selected;
    private boolean paused;
    private int progress, remainder;
    private int speed, cost;
    boolean fertilized(){return cost==5;}
    private String state;
    private MineGatewayBuffer output;
    private IFluidHandler tank;
    private FluidStack dose;
    private ItemStack product;
    BlockPos screen;
    MachineTelemetry view=MachineTelemetry.EMPTY;

    void cycle(List<DomeCrop> options, ResourceLocation other, int step){
        if(step==0){paused=!paused;return;}
        int start=-1;
        for(int i=0;i<options.size();i++)if(options.get(i).item().equals(selected))start=i;
        if(start<0 && step<0)start=0;
        for(int i=1;i<=options.size();i++){
            var next=options.get(Math.floorMod(start+step*i,options.size())).item();
            if(next.equals(other))continue;
            if(!next.equals(selected)){selected=next;progress=0;}
            return;
        }
    }

    boolean prepare(ServerLevel level,BlockPos port,BlockPos reservoir,List<DomeCrop> options,ResourceLocation other){
        screen=port.above();
        speed=0;
        output=level.getBlockEntity(port) instanceof MineGatewayBlockEntity g?g.output():null;
        if(selected==null)cycle(options,other,1);
        var crop=options.stream().filter(c->c.item().equals(selected)).findFirst().orElse(null);
        if(crop==null || selected.equals(other)){state=options.isEmpty()?"NO_CROPS":"RESELECT";return false;}
        product=new ItemStack(BuiltInRegistries.ITEM.get(selected));
        tank=level.getCapability(Capabilities.FluidHandler.BLOCK,reservoir,Direction.DOWN);
        var fluid=tank==null?FluidStack.EMPTY:tank.getFluidInTank(0);
        boolean fertilizer=FOOD.equals(BuiltInRegistries.FLUID.getKey(fluid.getFluid()));
        speed=crop.rate()*(fertilizer?2:1);
        if(paused){state="PAUSED";return false;}
        if(output==null || !output.canInsert(product)){state="OUTPUT_BLOCKED";return false;}
        // Six units per mB. Charge 10 units per tick for water, 5 for fertilizer.
        cost=fertilizer?5:10;
        int amount=(remainder+cost)/6;
        dose=fluid.copyWithAmount(amount);
        if(fluid.isEmpty() || (!fertilizer && !fluid.is(Fluids.WATER))
                || amount>0 && tank.drain(dose,SIMULATE).getAmount()!=amount){state="IRRIGATE";return false;}
        state="PENDING";
        return true;
    }

    void advance(boolean powered){
        if(!state.equals("PENDING"))return;
        if(!powered){state="LOW_POWER";return;}
        if(!dose.isEmpty() && tank.drain(dose,EXECUTE).getAmount()!=dose.getAmount()){state="IRRIGATE";return;}
        remainder=(remainder+cost)%6;
        progress+=speed;
        if(progress>=1200){output.insertExact(product);progress-=1200;}
        state="RUNNING";
    }

    MachineTelemetry snapshot(MachineTelemetry main){
        String message=switch(state){
            case "IRRIGATE" -> "Вода / удобрение";
            case "PAUSED" -> "Пауза";
            case "RESELECT" -> "Смените культуру";
            case "NO_CROPS" -> "Нет культур";
            case "OUTPUT_BLOCKED" -> "Шлюз заполнен";
            case "RUNNING" -> cost==5?"Удобрение ×2":"Вода ×1";
            default -> "Нет питания";
        };
        return new MachineTelemetry(true,main.tier(),selected,state,message,main.status(),main.power(),
                new MachineTelemetry.Production(progress/1200d,speed>0?60d/speed:0,speed,
                        output==null?0:output.itemCount(),640));
    }

    CompoundTag save(){
        var tag=new CompoundTag();
        if(selected!=null)tag.putString("Product",selected.toString());
        tag.putBoolean("Paused",paused);
        tag.putInt("Growth",progress);
        tag.putInt("Remainder",remainder);
        return tag;
    }
    void load(CompoundTag tag){
        selected=tag.contains("Product")?ResourceLocation.tryParse(tag.getString("Product")):null;
        paused=tag.getBoolean("Paused");
        progress=Math.clamp(tag.getInt("Growth"),0,1199);
        remainder=Math.clamp(tag.getInt("Remainder"),0,5);
    }
}
