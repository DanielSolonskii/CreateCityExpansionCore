package com.example.examplemod.crystal;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.machine.MachinePanels;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.serialization.MapCodec;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.items.*;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.function.Supplier;

@EventBusSubscriber(modid = Crystallizer.ID)
public final class Crystallizer {
    static final String ID = "createcityexpansioncore";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    static final IntegerProperty MINERAL = IntegerProperty.create("mineral",0,3);
    static final net.minecraft.world.level.block.state.properties.DirectionProperty FACING = net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING;
    static final net.minecraft.world.level.block.state.properties.BooleanProperty DECORATIVE =
            net.minecraft.world.level.block.state.properties.BooleanProperty.create("decorative");
    static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 4);
    public static final Supplier<Block> CONTROLLER = BLOCKS.register("crystallizer_controller", () -> new Controller(metal()));
    public static final Supplier<Block> HOLDER = BLOCKS.register("crystal_holder", () -> new HolderBlock(metal().noOcclusion().emissiveRendering((state, level, pos) -> state.getValue(STAGE) > 0)
            .lightLevel(s -> s.getValue(STAGE) == 0 ? 0 : 4 * s.getValue(STAGE) - 1)));
    static final Supplier<Item> MATRIX = ITEMS.registerSimpleItem("crystal_matrix");
    static final Supplier<BlockEntityType<CrystalMachine>> MACHINE = TYPES.register("crystallizer_controller",
            () -> BlockEntityType.Builder.of(CrystalMachine::new, CONTROLLER.get()).build(null));

    private static BlockBehaviour.Properties metal() {
        return BlockBehaviour.Properties.of().strength(4).sound(SoundType.METAL).pushReaction(PushReaction.BLOCK);
    }
    public static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem("crystallizer_controller", CONTROLLER);
        ITEMS.registerSimpleBlockItem("crystal_holder", HOLDER);
        CrystalMineral.register(BLOCKS, ITEMS, bus);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTab() == CreateCityExpansionCore.INDUSTRIAL_TAB.get()) {
                event.accept(CONTROLLER.get());
                event.accept(HOLDER.get());
                event.accept(MATRIX.get());
                CrystalMineral.creative(event);
            }
        });
    }

    static final Supplier<BlockEntityType<HolderEntity>> HOLDER_ENTITY = TYPES.register("crystal_holder",
            () -> BlockEntityType.Builder.of(HolderEntity::new, HOLDER.get()).build(null));

    static final int BURST = 1;

    static final class HolderEntity extends BlockEntity {
        long flashStart = -100;

        HolderEntity(BlockPos pos, BlockState state) { super(HOLDER_ENTITY.get(), pos, state); }
    }

    static final class HolderBlock extends Block implements EntityBlock {
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new HolderEntity(pos, state); }

        @Override
        protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int param) {
            if (id != BURST) return super.triggerEvent(state, level, pos, id, param);
            if (level.isClientSide && level.getBlockEntity(pos) instanceof HolderEntity holder) {
                holder.flashStart = level.getGameTime();
                var random = level.getRandom();
                for (int i = 0; i < 14; i++) {
                    double angle = random.nextDouble() * Math.PI * 2;
                    double radius = random.nextDouble() * .8;
                    double speed = .065 + random.nextDouble() * .14;
                    int rgb = CrystalMineral.ALL.get(state.getValue(MINERAL)).color;
                    var color = new org.joml.Vector3f(rgb >> 16, rgb >> 8 & 255, rgb & 255).div(255f);
                    level.addParticle(new net.minecraft.core.particles.DustParticleOptions(color, .9f),
                            pos.getX() + .5 + Math.cos(angle) * radius, pos.getY() + .35 - random.nextDouble() * 3.4,
                            pos.getZ() + .5 + Math.sin(angle) * radius,
                            Math.cos(angle) * speed, random.nextDouble() * .18 - .055, Math.sin(angle) * speed);
                }
            }
            return true;
        }

        @Override
        public void animateTick(BlockState state, Level level, BlockPos pos, net.minecraft.util.RandomSource random) {
            int stage = state.getValue(STAGE);
            if (!state.getValue(DECORATIVE) || stage == 0 || random.nextInt(6) != 0) return;
            var direction = state.getValue(FACING);
            var axis = net.minecraft.world.phys.Vec3.atLowerCornerOf(direction.getNormal());
            var side = direction.getAxis().isVertical() ? new net.minecraft.world.phys.Vec3(1, 0, 0)
                    : net.minecraft.world.phys.Vec3.atLowerCornerOf(direction.getClockWise().getNormal());
            double angle = random.nextDouble() * Math.PI * 2;
            var radial = side.scale(Math.cos(angle)).add(axis.cross(side).scale(Math.sin(angle)));
            double t = .32 + random.nextDouble() * .62;
            double radius = (.24 + .14 * stage) * (1.32 - .65 * t);
            var point = pos.getCenter().add(axis.scale((.95 + .75 * stage) * t - .15)).add(radial.scale(radius));
            var drift = radial.scale(.009).add(axis.scale(.006));
            level.addParticle(CrystalMineral.ALL.get(state.getValue(MINERAL)).spark.get(),
                    point.x, point.y, point.z, drift.x, drift.y, drift.z);
        }

        HolderBlock(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(STAGE, 0).setValue(MINERAL, 0)
                    .setValue(FACING, Direction.DOWN).setValue(DECORATIVE, false));
        }
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) { builder.add(STAGE, MINERAL, FACING, DECORATIVE); }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getClickedFace());
        }

        @Override
        protected BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }

        @Override
        protected BlockState mirror(BlockState state, Mirror mirror) {
            return rotate(state, mirror.getRotation(state.getValue(FACING)));
        }

        @Override
        protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                  Player player, InteractionHand hand, BlockHitResult hit) {
            for (var mineral : CrystalMineral.ALL) {
                if (!stack.is(mineral.clusterItem())) continue;
                int stage = state.getValue(STAGE);
                if (!player.mayBuild() || stage >= 4 || stage > 0 && (!state.getValue(DECORATIVE)
                        || state.getValue(MINERAL) != mineral.ordinal())) return ItemInteractionResult.FAIL;
                if (!level.isClientSide && level.setBlockAndUpdate(pos, state.setValue(DECORATIVE, true)
                        .setValue(MINERAL, mineral.ordinal()).setValue(STAGE, stage + 1))) {
                    stack.consume(1, player);
                }
                return ItemInteractionResult.sidedSuccess(level.isClientSide);
            }
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (!state.getValue(DECORATIVE) || !player.isShiftKeyDown() || !player.mayBuild()
                    || !player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
            int remaining = state.getValue(STAGE) - 1;
            if (!level.isClientSide && remaining >= 0 && level.setBlockAndUpdate(pos, state.setValue(STAGE, remaining)
                    .setValue(DECORATIVE, remaining > 0)) && !player.isCreative()) {
                player.getInventory().placeItemBackInInventory(new ItemStack(CrystalMineral.ALL.get(state.getValue(MINERAL)).clusterItem()));
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        @Override
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
            if (!level.isClientSide && !next.is(this) && state.getValue(DECORATIVE)) {
                popResource(level, pos, new ItemStack(CrystalMineral.ALL.get(state.getValue(MINERAL)).clusterItem(),
                        state.getValue(STAGE)));
            }
            super.onRemove(state, level, pos, next, moving);
        }
    }

    static final int KEY_PRESS = 2;

    static final class Controller extends HorizontalDirectionalBlock implements EntityBlock {
        @Override
        protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int param) {
            if (id != KEY_PRESS || param < 1 || param > 2) return super.triggerEvent(state, level, pos, id, param);
            if (level.isClientSide && level.getBlockEntity(pos) instanceof CrystalMachine machine)
                machine.pressedAt[param - 1] = level.getGameTime();
            return true;
        }

        private static final MapCodec<Controller> CODEC = simpleCodec(Controller::new);
        protected MapCodec<Controller> codec() { return CODEC; }
        Controller(Properties properties) {
            super(properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(MachinePanels.COLOR, DyeColor.CYAN));
        }
        protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) { builder.add(FACING, MachinePanels.COLOR); }
        public BlockState getStateForPlacement(BlockPlaceContext ctx) {
            return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
        }
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new CrystalMachine(pos, state); }
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
            return !level.isClientSide && type == MACHINE.get() ? (world,p,s,be) -> ((CrystalMachine)be).work((ServerLevel)world) : null;
        }
        public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
            if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof CrystalMachine machine) machine.bind(player);
        }
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
            if (player instanceof ServerPlayer user && level.getBlockEntity(pos) instanceof CrystalMachine machine) {
                var right = state.getValue(FACING).getCounterClockWise();
                var delta = hit.getLocation().subtract(pos.getCenter());
                double x = delta.x * right.getStepX() + delta.z * right.getStepZ();
                machine.control(user, hit.getDirection() != state.getValue(FACING) ? 0 : delta.y < 0 ? (x < 0 ? 1 : 2) : (x < 0 ? 3 : 4));
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
            if (!state.is(next.getBlock()) && level instanceof ServerLevel server && level.getBlockEntity(pos) instanceof CrystalMachine machine)
                machine.dismantle(server);
            super.onRemove(state, level, pos, next, moving);
        }
    }

    private static CrystalMachine adjacentMachine(Level level, BlockPos gate, boolean input) {
        if (level == null) return null;
        for (var side : Direction.Plane.HORIZONTAL) {
            var pos = gate.relative(side);
            if (level.hasChunkAt(pos) && level.getBlockState(pos).is(CONTROLLER.get())
                    && level.getBlockState(pos).getValue(Controller.FACING).getClockWise() == (input ? side : side.getOpposite())
                    && level.getBlockEntity(pos) instanceof CrystalMachine machine) return machine;
        }
        return null;
    }

    public static IItemHandler inputAt(Level level, BlockPos gate) {
        var machine = adjacentMachine(level, gate, true);
        return machine == null ? null : machine.input;
    }

    @SubscribeEvent public static void gateway(PlayerInteractEvent.RightClickBlock event) {
        var level = event.getLevel();
        var pos = event.getPos();
        if (!level.getBlockState(pos).is(CreateCityExpansionCore.MINE_GATEWAY.get())) return;
        var machine = adjacentMachine(level, pos, true);
        var held = event.getItemStack();
        if (machine == null && held.isEmpty()) {
            var source = adjacentMachine(level, pos, false);
            if (source == null || !(level.getBlockEntity(pos) instanceof com.example.examplemod.mine.MineGatewayBlockEntity gate)) return;
            if (event.getEntity() instanceof ServerPlayer user && source.authorized(user)) {
                var items = gate.output().handler();
                for (int slot = 0; slot < items.getSlots(); slot++) {
                    if (!CrystalMineral.isProduct(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(items.getStackInSlot(slot).getItem()))) continue;
                    user.getInventory().placeItemBackInInventory(items.extractItem(slot,64,false));
                    break;
                }
            }
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
            return;
        }
        if (machine == null || !held.isEmpty() && !machine.input.isItemValid(0, held)) return;
        if (event.getEntity() instanceof ServerPlayer user && !user.isSpectator() && machine.authorized(user)) {
            if (held.isEmpty()) {
                for (int i = 0; i < machine.input.getSlots(); i++) {
                    var stack = machine.input.extractItem(i,64,false);
                    if (stack.isEmpty()) continue;
                    user.getInventory().placeItemBackInInventory(stack);
                    break;
                }
            } else {
                var rest = ItemHandlerHelper.insertItemStacked(machine.input, held.copy(), false);
                held.setCount(rest.getCount());
            }
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(level.isClientSide));
    }

    static final class Limit extends SavedData {
        int seconds = 86400;
        static Limit get(ServerLevel level) {
            return level.getServer().overworld().getDataStorage().computeIfAbsent(new Factory<>(Limit::new, (tag, registries) -> {
                var limit = new Limit();
                if (tag.getInt("seconds") > 0) limit.seconds = tag.getInt("seconds");
                return limit;
            }), "ccec_crystallizer");
        }
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            tag.putInt("seconds",seconds);
            return tag;
        }
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ccec").then(Commands.literal("crystallizer")
                .requires(s -> s.getEntity() instanceof ServerPlayer player && s.getServer().getPlayerList().isOp(player.getGameProfile()))
                .then(Commands.literal("max_time").executes(ctx -> {
                    int seconds = Limit.get(ctx.getSource().getLevel()).seconds;
                    ctx.getSource().sendSuccess(() -> Component.literal("Лимит Кристаллизатора • " + seconds + " с"), false);
                    return seconds;
                }).then(Commands.argument("seconds", IntegerArgumentType.integer(1)).executes(ctx -> {
                    var limit = Limit.get(ctx.getSource().getLevel());
                    limit.seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                    limit.setDirty();
                    ctx.getSource().sendSuccess(() -> Component.literal("Лимит новых циклов • " + limit.seconds + " с"), true);
                    return limit.seconds;
                })))));
    }
}
