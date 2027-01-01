package com.example.examplemod.mine;

import java.util.List;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.items.ItemStackHandler;

/** Mine recovery and inventory checks without a running client, game server or level. */
public final class MineGatewayCheck {
    private MineGatewayCheck() {}
    private static int checks;
    private static void require(boolean value,String what){
        checks++;
        if(!value)throw new AssertionError(what);
    }
    public static void main(String[] args) {
        if(LoadingModList.get()==null)LoadingModList.of(List.of(),List.of(),List.of(),List.of(),Map.of());
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        for (int cycle : new int[]{0, 100, 200}) {
            require(IndustrialMineService.recoveryLoad(cycle), "apply test load");
            require(!IndustrialMineService.recoverySampleReady(cycle), "ignore unloaded readings");
            require(IndustrialMineService.recoverySampleReady(cycle + 5), "check under load");
            for (int t = cycle + 10; t < cycle + 100; t++) {
                require(!IndustrialMineService.recoveryLoad(t), "shed load during brownout");
                require(!IndustrialMineService.recoverySampleReady(t), "do not mine on standby");
            }
        }
        var lookup=RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var iron=net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("createcityexpansioncore","iron");
        // This bootstrap has vanilla items only. Registered concentrates and their recipes run in ZincMineGameTest.
        for(String metal:List.of("iron","copper","gold","zinc")){
            var resource=iron.withPath(metal);
            require(MineOutputMapping.outputItem(resource).isEmpty(),"missing concentrate must not fall back to raw "+metal);
            require(MineOutputMapping.physicalAmountFor(resource,5)==5,"one concentrate per unit of "+metal);
        }
        require(MineOutputMapping.outputItem(iron.withPath("coal")).orElseThrow()==Items.COAL,"coal output");
        require(MineOutputMapping.outputItem(iron.withPath("limestone")).orElseThrow()==Items.CALCITE,"limestone output");
        int[] changes={0};
        var gateway=new MineGatewayBuffer(()->changes[0]++);
        var output=gateway.handler();
        var player=new ItemStackHandler(2);
        var storage=new ItemStackHandler(10);
        var any=ItemStack.EMPTY;
        require(MineDelivery.move(output,player,any).isEmpty(),"empty gateway");
        // Existing inventories can still contain ore from before the change.
        for(int i=0;i<128;i++) gateway.insertExact(new ItemStack(Items.RAW_IRON,5));
        require(gateway.itemCount()==640 && !gateway.canInsert(new ItemStack(Items.RAW_IRON,5)),"full after mine cycles");
        player.setStackInSlot(0,new ItemStack(Items.RAW_IRON,62));
        player.setStackInSlot(1,new ItemStack(Items.COAL,64));
        var moved=MineDelivery.move(output,player,any);
        require(moved.is(Items.RAW_IRON) && moved.getCount()==2 && gateway.itemCount()==638,"partial hand pickup");
        require(player.getStackInSlot(0).getCount()==64,"existing stack filled");
        int before=changes[0];
        require(MineDelivery.move(output,player,any).isEmpty() && changes[0]==before,"no room, no loss, no dirty slot");
        require(MineDelivery.move(output,storage,player.getStackInSlot(1)).isEmpty(),"held resource filter");
        require(output.extractItem(0,8,true).getCount()==8 && gateway.itemCount()==638,"external simulation");
        var pulled=output.extractItem(0,8,false);
        require(pulled.getCount()==8 && gateway.canInsert(new ItemStack(Items.RAW_IRON,5)),"pull unblocks production");
        var saved=gateway.serialize(lookup);
        var restored=new MineGatewayBuffer(()->{});
        restored.deserialize(lookup,saved);
        require(restored.itemCount()==630,"partial remainder survives restart");
        int total=0;
        for(int i=0;i<12;i++){
            int n=MineDelivery.move(restored.handler(),storage,any).getCount();
            require(n<=64,"one stack per action");
            total+=n;
        }
        int stored=0;
        for(int i=0;i<storage.getSlots();i++)stored+=storage.getStackInSlot(i).getCount();
        require(stored==630 && total==stored && restored.itemCount()==0,"no losses across pull and both delivery routes");
        require(MineDelivery.move(restored.handler(),player,any).isEmpty(),"no duplicate after drain");
        restored.insertExact(new ItemStack(Items.RAW_GOLD,7));
        restored.insertExact(new ItemStack(Items.RAW_COPPER,5));
        var destination=new ItemStackHandler(1);
        destination.setStackInSlot(0,new ItemStack(Items.RAW_COPPER,63));
        require(MineDelivery.move(restored.handler(),destination,any).getCount()==1 && restored.itemCount()==11,
                "skip blocked first resource");
        var refuses=new ItemStackHandler(1){
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate){
                return simulate ? ItemStack.EMPTY : stack;
            }
        };
        require(MineDelivery.move(restored.handler(),refuses,any).isEmpty() && restored.itemCount()==11
                && restored.handler().getStackInSlot(0).getCount()==7,"rejected commit restores source");
        require(MineDelivery.move(restored.handler(),restored.handler(),any).isEmpty(),"no self transfer");
        System.out.println("PASS: "+checks+" mine gateway delivery, storage, filtering and conservation checks");
    }
}
