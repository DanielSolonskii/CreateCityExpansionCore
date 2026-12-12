package com.example.examplemod.livestock;

import com.example.examplemod.CreateCityExpansionCore;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.items.*;
import net.neoforged.neoforge.registries.*;
import java.util.function.Supplier;

@EventBusSubscriber(modid=Fishery.ID)
public final class Fishery {
    static final String ID="createcityexpansioncore";
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,ID);
    public static final DeferredBlock<Block> CONTROLLER=BLOCKS.register("fishery_controller",
            ()->new Station(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).noOcclusion()));
    public static final DeferredBlock<Block> COOP=BLOCKS.register("poultry_controller",
            ()->new Station(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).noOcclusion()));
    public static final DeferredBlock<Block> BARN=BLOCKS.register("barn_controller",
            ()->new Station(BlockBehaviour.Properties.ofFullCopy(Blocks.COPPER_BLOCK).noOcclusion()));
    static final Supplier<Item> FODDER=ITEMS.registerSimpleItem("barn_feed");
    static final Supplier<Item> SILAGE=ITEMS.registerSimpleItem("rich_barn_feed");
    static final Supplier<Item> GRAIN=ITEMS.registerSimpleItem("poultry_feed");
    static final Supplier<Item> MASH=ITEMS.registerSimpleItem("rich_poultry_feed");
    static final Supplier<Item> MANURE=ITEMS.registerSimpleItem("manure");
    static final DeferredBlock<Block> HATCH=BLOCKS.register("fish_hatch",
            ()->new Station(BlockBehaviour.Properties.ofFullCopy(Blocks.GLASS).noOcclusion()));
    static final Supplier<BlockEntityType<FishFarm>> TYPE=TYPES.register("fishery",
            ()->BlockEntityType.Builder.of(FishFarm::new,CONTROLLER.get(),COOP.get(),BARN.get()).build(null));
    static final Supplier<Item> FEED=ITEMS.registerSimpleItem("fish_feed");
    static final Supplier<Item> RICH=ITEMS.registerSimpleItem("rich_fish_feed");

    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(CONTROLLER);
        ITEMS.registerSimpleBlockItem(HATCH);
        ITEMS.registerSimpleBlockItem(COOP);
        ITEMS.registerSimpleBlockItem(BARN);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener((RegisterCapabilitiesEvent e)->e.registerBlock(Capabilities.ItemHandler.BLOCK,
                (level,p,state,be,side)->{
                    var farm=near(level,p,3);
                    return farm==null || farm.land()?null:farm.buckets;
                },HATCH.get()));
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent e)->{
            if(e.getTab()==CreateCityExpansionCore.INDUSTRIAL_TAB.get()){
                e.accept(BARN.get()); e.accept(FODDER.get()); e.accept(SILAGE.get());
                e.accept(COOP.get()); e.accept(GRAIN.get()); e.accept(MASH.get()); e.accept(MANURE.get());
                e.accept(CONTROLLER.get()); e.accept(HATCH.get()); e.accept(FEED.get()); e.accept(RICH.get());
            }
        });
    }

    private static FishFarm near(Level l,BlockPos p,int offset) {
        if(l==null) return null;
        for(var face:Direction.Plane.HORIZONTAL){
            var at=p.relative(face.getClockWise(),offset);
            if(!l.hasChunkAt(at)) continue;
            if(offset==3){
                if(l.getBlockEntity(at) instanceof FishFarm farm && farm.face()==face) return farm;
                continue;
            }
            for(int drop=1;drop>=0;drop--){
                if(l.getBlockEntity(at.below(drop)) instanceof FishFarm farm && farm.face()==face
                        && p.equals(farm.gatewayPosition(offset==1))) return farm;
            }
        }
        return null;
    }
    public static IItemHandler inputAt(Level l,BlockPos p) {
        var farm=near(l,p,1);
        return farm==null?null:farm.feed;
    }
    @SubscribeEvent public static void gateway(PlayerInteractEvent.RightClickBlock e) {
        var clicked=e.getLevel().getBlockState(e.getPos());
        // Sneaking with a lead normally bypasses block use.
        if((clicked.is(BARN.get()) || clicked.is(COOP.get())) && e.getEntity().isShiftKeyDown() && e.getItemStack().is(Items.LEAD)){
            if(e.getEntity() instanceof ServerPlayer player && e.getLevel().getBlockEntity(e.getPos()) instanceof FishFarm farm
                    && farm.authorize(player))farm.interact(player,e.getItemStack(),false);
            e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide));
            e.setCanceled(true);
            return;
        }
        if(!clicked.is(CreateCityExpansionCore.MINE_GATEWAY.get())) return;
        var stack=e.getItemStack();
        var farm=near(e.getLevel(),e.getPos(),1);
        if(farm==null && stack.isEmpty()){
            var producer=near(e.getLevel(),e.getPos(),-1);
            if(producer==null)return;
            if(e.getEntity() instanceof ServerPlayer player && producer.authorize(player)
                    && e.getLevel().getBlockEntity(e.getPos()) instanceof com.example.examplemod.mine.MineGatewayBlockEntity gate){
                var items=gate.output().handler();
                for(int i=0;i<items.getSlots();i++){
                    var result=items.extractItem(i,64,false);
                    if(result.isEmpty())continue;
                    player.getInventory().placeItemBackInInventory(result);
                    break;
                }
            }
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide));
            return;
        }
        if(farm==null || !stack.isEmpty() && !farm.feed.isItemValid(0,stack)) return;
        if(e.getEntity() instanceof ServerPlayer player && farm.authorize(player)){
            if(stack.isEmpty()){
                for(int i=0;i<farm.feed.getSlots();i++) if(!farm.feed.getStackInSlot(i).isEmpty()){
                    player.getInventory().placeItemBackInInventory(farm.feed.extractItem(i,64,false));
                    break;
                }
            } else {
                var left=ItemHandlerHelper.insertItemStacked(farm.feed,stack.copy(),false);
                if(!player.isCreative())stack.setCount(left.getCount());
            }
        }
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide));
    }

    static final class Station extends HorizontalDirectionalBlock implements EntityBlock {
        Station(Properties p){super(p);}
        protected MapCodec<Station> codec(){return simpleCodec(Station::new);}
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(FACING);}
        public BlockState getStateForPlacement(BlockPlaceContext c){return defaultBlockState().setValue(FACING,c.getHorizontalDirection().getOpposite());}
        protected BlockState rotate(BlockState s,Rotation r){return s.setValue(FACING,r.rotate(s.getValue(FACING)));}
        protected BlockState mirror(BlockState s,Mirror m){return rotate(s,m.getRotation(s.getValue(FACING)));}
        public BlockEntity newBlockEntity(BlockPos p,BlockState s){return !s.is(HATCH.get())?new FishFarm(p,s):null;}
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> type) {
            if(type!=TYPE.get())return null;
            return l.isClientSide?(w,p,b,e)->((FishFarm)e).aerate():(w,p,b,e)->((FishFarm)e).work();
        }
        public void setPlacedBy(Level l,BlockPos pos,BlockState s,LivingEntity owner,ItemStack stack) {
            if(owner instanceof ServerPlayer player && l.getBlockEntity(pos) instanceof FishFarm farm) farm.authorize(player);
        }
        protected ItemInteractionResult useItemOn(ItemStack item,BlockState s,Level l,BlockPos p,Player user,InteractionHand hand,BlockHitResult hit){
            if(s.is(BARN.get())){
                if(!item.is(Items.WHEAT) && !item.is(Items.CARROT) && !item.is(Items.BUCKET) && !item.is(Items.LEAD))
                    return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
                if(user instanceof ServerPlayer player && l.getBlockEntity(p) instanceof FishFarm farm && farm.authorize(player))
                    farm.interact(player,item,false);
                return ItemInteractionResult.sidedSuccess(l.isClientSide);
            }
            if(s.is(COOP.get())){
                if(!item.is(Items.WHEAT_SEEDS) && !item.is(Items.LEAD))return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
                if(user instanceof ServerPlayer player && l.getBlockEntity(p) instanceof FishFarm farm && farm.authorize(player))
                    farm.interact(player,item,false);
                return ItemInteractionResult.sidedSuccess(l.isClientSide);
            }
            if(!(item.getItem() instanceof MobBucketItem) && !item.is(Items.BUCKET))
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            if(user instanceof ServerPlayer player){
                var farm=s.is(HATCH.get())?near(l,p,3):(FishFarm)l.getBlockEntity(p);
                if(farm!=null && !(farm.land() && s.is(HATCH.get())) && farm.authorize(player)) farm.interact(player,item,s.is(HATCH.get()));
            }
            return ItemInteractionResult.sidedSuccess(l.isClientSide);
        }
        protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player user,BlockHitResult hit){
            if(user instanceof ServerPlayer player){
                var farm=s.is(HATCH.get())?near(l,p,3):(FishFarm)l.getBlockEntity(p);
                if(farm!=null && !(farm.land() && s.is(HATCH.get())) && farm.authorize(player)) farm.interact(player,ItemStack.EMPTY,s.is(HATCH.get()));
            }
            return InteractionResult.sidedSuccess(l.isClientSide);
        }
        protected void onRemove(BlockState s,Level l,BlockPos p,BlockState next,boolean moving){
            if(!next.is(this) && !l.isClientSide && l.getBlockEntity(p) instanceof FishFarm farm) farm.dropContents();
            super.onRemove(s,l,p,next,moving);
        }
    }
}
