package com.example.examplemod.defense;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.*;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.BlueprintMaterials;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid=CreateCityExpansionCore.MODID)
public final class DefenseBattery {
    private static final String ID=CreateCityExpansionCore.MODID;
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    private static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> TYPES=DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE,ID);

    public static final java.util.function.Supplier<Block> CONTROLLER=BLOCKS.register("defense_controller",
            () -> new DefenseController(BlockBehaviour.Properties.of().strength(4).sound(SoundType.METAL)));
    public static final java.util.function.Supplier<Item> SHELL=ITEMS.registerSimpleItem("ward_shell",new Item.Properties());
    static final java.util.function.Supplier<net.minecraft.world.level.block.entity.BlockEntityType<DefenseMachine>> MACHINE=TYPES.register("defense_controller",
            () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder.of(DefenseMachine::new,CONTROLLER.get()).build(null));

    public static void register(IEventBus bus) {
        ITEMS.register("defense_controller",()->new BlockItem(CONTROLLER.get(),new Item.Properties()));
        BLOCKS.register(bus);ITEMS.register(bus);TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if(e.getTab()==CreateCityExpansionCore.INDUSTRIAL_TAB.get()){e.accept(CONTROLLER.get());e.accept(SHELL.get());}
        });
    }
    public static Plan plan(Tier tier){return DefensePlans.current().plan(tier);}
    public static int floor(int tier){return switch(tier){case 1->64;case 2->32;case 3->0;case 4->-64;default->Integer.MAX_VALUE;};}
    static City city(ServerLevel level,BlockPos pos){
        return level.dimension()==Level.OVERWORLD?CityManager.get(level).getCityAt(Level.OVERWORLD.location(),pos):null;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void spawning(MobSpawnEvent.PositionCheck e){
        if(e.getSpawnType()!=MobSpawnType.NATURAL || e.getEntity().getType().getCategory()!=MobCategory.MONSTER
                || e.getEntity() instanceof net.minecraft.world.entity.monster.Phantom || !(e.getLevel() instanceof ServerLevel level))return;
        BlockPos pos=e.getEntity().blockPosition();
        City city=city(level,pos);
        if(city!=null && protectedAt(city,pos.getY(),System.currentTimeMillis()))e.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
    }
    static boolean protectedAt(City city,int y,long now){
        var r=city.defense();
        return r.running() && y>=floor(Math.min(r.tier,city.getUnlockedBlueprintTier(Structure.DEFENSE))) && r.remaining(now)>0;
    }
    public static int insert(ServerLevel level,BlockPos gateway,ItemStack stack,boolean simulate){
        if(!stack.is(SHELL.get()))return 0;
        City city=city(level,gateway);
        if(city==null)return 0;
        var r=city.defense();
        if(r.anchor==null || !DefensePlans.current().world(DefensePlans.current().gateway,r.anchor,r.facing).equals(gateway)
                || city.getUnlockedBlueprintTier(Structure.DEFENSE)==0)return 0;
        int n=r.load(stack.getCount(),simulate,System.currentTimeMillis());
        if(n>0 && !simulate){
            CityManager.get(level).setDirty();
            if(level.hasChunkAt(r.anchor)){
                if(level.getBlockEntity(r.anchor) instanceof DefenseMachine machine)machine.refresh();
            }
        }
        return n;
    }
    public static void changed(ServerLevel level,BlockPos pos,BlockState next){
        City city=city(level,pos);
        if(city==null)return;
        var r=city.defense();
        if(r.anchor==null)return;
        var offset=pos.subtract(r.anchor);
        var local=offset.rotate(switch(r.facing){case EAST->Rotation.COUNTERCLOCKWISE_90;case WEST->Rotation.CLOCKWISE_90;case SOUTH->Rotation.CLOCKWISE_180;default->Rotation.NONE;});
        var part=DefensePlans.current().parts.get(local);
        boolean removed=pos.equals(r.anchor) && !next.is(CONTROLLER.get());
        if(!removed && (part==null || part.addedIn().level()>r.tier || BlueprintMaterials.matches(part.state(),next)))return;
        r.configure(0,r.paused,System.currentTimeMillis());
        if(removed)r.anchor=null;
        CityManager.get(level).setDirty();
    }
}
