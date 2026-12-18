package com.example.examplemod.projectboard;

import com.example.examplemod.CreateCityExpansionCore;
import com.simibubi.create.api.packager.unpacking.UnpackingHandler;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.RegisterEvent;

/** A physical loading dock for the board above it. The stock stays in the project ledger. */
@EventBusSubscriber(modid=CreateCityExpansionCore.MODID,bus=EventBusSubscriber.Bus.MOD)
public final class ProjectDepot extends BlockEntity {
    private static final ResourceLocation ID=ProjectBoards.ID.withPath("project_depot");
    public static final DeferredHolder<Block,DepotBlock> BLOCK=DeferredHolder.create(Registries.BLOCK,ID);
    private static final DeferredHolder<BlockEntityType<?>,BlockEntityType<ProjectDepot>> ENTITY=
            DeferredHolder.create(Registries.BLOCK_ENTITY_TYPE,ID);

    @SubscribeEvent public static void register(RegisterEvent event){
        event.register(Registries.BLOCK,ID,DepotBlock::new);
        event.register(Registries.ITEM,ID,()->new BlockItem(BLOCK.get(),new Item.Properties()));
        event.register(Registries.BLOCK_ENTITY_TYPE,ID,()->BlockEntityType.Builder.of(ProjectDepot::new,BLOCK.get()).build(null));
    }

    @SubscribeEvent public static void creative(BuildCreativeModeTabContentsEvent event){
        if(event.getTabKey().equals(CreateCityExpansionCore.INDUSTRIAL_TAB.getKey()))event.accept(BLOCK.get());
    }

    @SubscribeEvent public static void capabilities(RegisterCapabilitiesEvent event){
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,ENTITY.get(),
                (depot,side)->side==Direction.DOWN?depot.output:depot.input);
    }

    @SubscribeEvent public static void setup(FMLCommonSetupEvent event){
        event.enqueueWork(()->UnpackingHandler.REGISTRY.register(BLOCK.get(),(level,pos,state,side,items,context,simulate)->{
            if(!(level instanceof ServerLevel server) || !server.getServer().isSameThread() || side==Direction.DOWN
                    || !level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof ProjectDepot depot))return false;
            var board=depot.connected();
            if(board==null || !board.orders.unpack(items,simulate))return false;
            if(!simulate)recordChange(board);
            return true;
        }));
    }

    public static final class DepotBlock extends Block implements EntityBlock {
        DepotBlock(){super(BlockBehaviour.Properties.of().strength(2.5F).sound(SoundType.WOOD));}
        @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new ProjectDepot(pos,state);}
        @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
            if(player instanceof ServerPlayer viewer){
                if(level.getBlockEntity(pos.above()) instanceof BoardEntity board)board.open(viewer,true);
                else viewer.displayClientMessage(Component.translatable("board.ccec.place_board"),true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
    }

    private UUID outputAccount;
    private final Port input=new Port(false), output=new Port(true);

    private ProjectDepot(BlockPos pos,BlockState state){super(ENTITY.get(),pos,state);}

    static ProjectDepot below(BoardEntity board){
        return board.getLevel() instanceof ServerLevel server && server.hasChunkAt(board.getBlockPos())
                && server.getBlockEntity(board.getBlockPos().below()) instanceof ProjectDepot depot && !depot.isRemoved()?depot:null;
    }

    // Cached capabilities must not transfer after block replacement or chunk unload.
    private BoardEntity connected(){
        if(isRemoved() || !(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || !server.hasChunkAt(worldPosition) || server.getBlockEntity(worldPosition)!=this
                || !(server.getBlockEntity(worldPosition.above()) instanceof BoardEntity board)
                || board.isRemoved() || !board.linked || board.ledgerConflict || board.completed || board.owner==null)return null;
        return board;
    }

    boolean exports(BoardEntity board){return board.accountId.equals(outputAccount);}
    void toggleOutput(BoardEntity board){
        outputAccount=exports(board)?null:board.accountId;
        setChanged();
    }
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider lookup){
        super.saveAdditional(tag,lookup);
        if(outputAccount!=null)tag.putUUID("OutputAccount",outputAccount);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider lookup){
        super.loadAdditional(tag,lookup);
        outputAccount=tag.hasUUID("OutputAccount")?tag.getUUID("OutputAccount"):null;
    }

    private static void recordChange(BoardEntity board){
        board.revision++;
        board.setChanged();
    }

    /** One routing input. The opt-in bottom port exposes a stack from each order. */
    private final class Port implements IItemHandler {
        private final boolean bottom;
        Port(boolean bottom){this.bottom=bottom;}
        @Override public int getSlots(){return bottom?BoardOrders.MAX_ORDERS:1;}
        @Override public int getSlotLimit(int slot){return 64;}
        @Override public ItemStack getStackInSlot(int slot){return extractItem(slot,64,true);}
        @Override public boolean isItemValid(int slot,ItemStack stack){
            if(bottom || slot!=0 || stack.isEmpty())return false;
            var board=connected();
            return board!=null && board.orders.depositSupply(stack,true)>0;
        }
        @Override public ItemStack insertItem(int slot,ItemStack stack,boolean simulate){
            if(bottom || slot!=0 || stack.isEmpty())return stack;
            var board=connected();
            if(board==null)return stack;
            int n=board.orders.depositSupply(stack.copyWithCount(Math.min(stack.getCount(),stack.getMaxStackSize())),simulate);
            if(n==0)return stack;
            if(!simulate)recordChange(board);
            return n==stack.getCount()?ItemStack.EMPTY:stack.copyWithCount(stack.getCount()-n);
        }
        @Override public ItemStack extractItem(int slot,int amount,boolean simulate){
            if(!bottom || amount<=0)return ItemStack.EMPTY;
            var board=connected();
            if(board==null || !exports(board))return ItemStack.EMPTY;
            var stack=board.orders.dispense(slot,amount,simulate);
            if(!simulate && !stack.isEmpty())recordChange(board);
            return stack;
        }
    }
}
