package com.example.examplemod.agro;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.*;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.fluids.*;
import net.neoforged.neoforge.items.*;
import net.neoforged.neoforge.registries.*;
import java.util.function.Supplier;

@EventBusSubscriber(modid=Agro.ID)
public final class Agro {
    static final String ID = "createcityexpansioncore";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    private static final DeferredRegister<FluidType> FLUID_TYPES = DeferredRegister.create(NeoForgeRegistries.FLUID_TYPES, ID);
    private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, ID);
    static final Supplier<FluidType> TYPE = FLUID_TYPES.register("fertilizer", () -> new FluidType(FluidType.Properties.create()
            .descriptionId("fluid.createcityexpansioncore.fertilizer").canConvertToSource(false)));
    static final Supplier<FlowingFluid> FOOD = FLUIDS.register("fertilizer", () -> new BaseFlowingFluid.Source(properties()));
    static final Supplier<FlowingFluid> FLOW = FLUIDS.register("flowing_fertilizer", () -> new BaseFlowingFluid.Flowing(properties()));
    static final Supplier<Item> BUCKET = ITEMS.register("fertilizer_bucket", () -> new BucketItem(FOOD.get(),
            new Item.Properties().stacksTo(1).craftRemainder(Items.BUCKET)));
    static final Supplier<LiquidBlock> LIQUID = BLOCKS.register("fertilizer", () -> new LiquidBlock(FOOD.get(), BlockBehaviour.Properties.ofFullCopy(Blocks.WATER)));
    private static BaseFlowingFluid.Properties properties() {
        return new BaseFlowingFluid.Properties(TYPE,FOOD,FLOW).bucket(BUCKET).block(LIQUID);
    }

    public static final Supplier<Block> CONTROLLER = BLOCKS.register("agrolab_controller", () -> new Controller(metal().noOcclusion()));
    public static final Supplier<Block> SPRINKLER = BLOCKS.register("sprinkler", () -> new Sprinkler(metal().noOcclusion()));
    static final DeferredBlock<Chalkboard> BOARD = BLOCKS.register("chalkboard",
            () -> new Chalkboard(BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_WALL_SIGN).noOcclusion()));
    static final Supplier<BlockEntityType<ChalkDrawing>> DRAWING = TYPES.register("chalkboard",
            () -> BlockEntityType.Builder.of(ChalkDrawing::new,BOARD.get()).build(null));
    static final Supplier<BlockEntityType<Lab>> LAB = TYPES.register("agrolab_controller",
            () -> BlockEntityType.Builder.of(Lab::new,CONTROLLER.get()).build(null));
    static final Supplier<BlockEntityType<Irrigator>> WATERER = TYPES.register("sprinkler",
            () -> BlockEntityType.Builder.of(Irrigator::new,SPRINKLER.get()).build(null));
    private static BlockBehaviour.Properties metal() {
        return BlockBehaviour.Properties.of().strength(2).sound(SoundType.COPPER).pushReaction(PushReaction.BLOCK);
    }

    public static void register(IEventBus bus) {
        com.example.examplemod.livestock.Fishery.register(bus);
        ITEMS.registerSimpleBlockItem("agrolab_controller",CONTROLLER);
        ITEMS.registerSimpleBlockItem("sprinkler",SPRINKLER);
        ITEMS.registerSimpleBlockItem(BOARD);
        bus.addListener(ChalkDrawing::network);
        FLUID_TYPES.register(bus);
        FLUIDS.register(bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener((RegisterCapabilitiesEvent e) -> e.registerBlockEntity(Capabilities.FluidHandler.BLOCK,
                WATERER.get(), (be,side) -> side == null || side == be.getBlockState().getValue(Sprinkler.FACE).getOpposite() ? be.tank : null));
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTab() == CreateCityExpansionCore.INDUSTRIAL_TAB.get()) {
                e.accept(CONTROLLER.get());
                e.accept(BOARD.get());
                e.accept(SPRINKLER.get());
                e.accept(BUCKET.get());
            }
        });
    }

    static class Controller extends HorizontalDirectionalBlock implements EntityBlock {
        Controller(Properties p) { super(p); }
        protected MapCodec<Controller> codec() { return simpleCodec(Controller::new); }
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING); }
        public BlockState getStateForPlacement(BlockPlaceContext c) { return defaultBlockState().setValue(FACING,c.getHorizontalDirection().getOpposite()); }
        public BlockEntity newBlockEntity(BlockPos p,BlockState s) { return new Lab(p,s); }
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> t) {
            if (t != LAB.get()) return null;
            return l.isClientSide ? (w,p,b,e) -> ((Lab)e).mist(w) : (w,p,b,e) -> ((Lab)e).work((ServerLevel)w);
        }
        public void setPlacedBy(Level l,BlockPos p,BlockState s,LivingEntity owner,ItemStack stack) {
            if (owner instanceof ServerPlayer user && l.getBlockEntity(p) instanceof Lab lab) lab.authorize(user);
        }
        protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player player,BlockHitResult hit) {
            if (player instanceof ServerPlayer user && l.getBlockEntity(p) instanceof Lab lab && lab.authorize(user))
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(lab.telemetry().message()),true);
            return InteractionResult.sidedSuccess(l.isClientSide);
        }
        protected void onRemove(BlockState s,Level l,BlockPos p,BlockState next,boolean moving) {
            if (!next.is(this) && !l.isClientSide && l.getBlockEntity(p) instanceof Lab lab)
                for (int i=0;i<lab.input.getSlots();i++) popResource(l,p,lab.input.extractItem(i,64,false));
            super.onRemove(s,l,p,next,moving);
        }
    }

    private static Lab adjacent(Level level,BlockPos gate) {
        if (level == null) return null;
        for (var facing:Direction.Plane.HORIZONTAL) {
            var base = gate.relative(facing.getClockWise());
            for (int variant=0; variant<4; variant++) {
                var pos = switch (variant) {
                    case 0 -> base.relative(facing).below();
                    case 3 -> base.relative(facing.getClockWise()).below();
                    case 1 -> base.relative(facing);
                    default -> base;
                };
                if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(CONTROLLER.get())) continue;
                if (level.getBlockEntity(pos) instanceof Lab lab && lab.getBlockState().getValue(Controller.FACING)==facing
                        && gate.equals(lab.gateway(level))) return lab;
            }
        }
        return null;
    }
    public static IItemHandler inputAt(Level level,BlockPos gate) {
        var lab = adjacent(level,gate);
        return lab == null ? null : lab.input;
    }
    @SubscribeEvent public static void loadGateway(PlayerInteractEvent.RightClickBlock e) {
        if (!e.getLevel().getBlockState(e.getPos()).is(CreateCityExpansionCore.MINE_GATEWAY.get())) return;
        var lab = adjacent(e.getLevel(),e.getPos());
        var held = e.getItemStack();
        if (lab == null || !held.isEmpty() && !lab.input.isItemValid(0,held)) return;
        if (e.getEntity() instanceof ServerPlayer user && lab.authorize(user)) {
            if (held.isEmpty()) {
                for (int i=0;i<lab.input.getSlots();i++) if (!lab.input.getStackInSlot(i).isEmpty()) {
                    user.getInventory().placeItemBackInInventory(lab.input.extractItem(i,64,false));
                    break;
                }
            } else {
                int left = ItemHandlerHelper.insertItemStacked(lab.input,held.copy(),false).getCount();
                if (!user.isCreative()) held.setCount(left);
            }
        }
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide));
    }
}