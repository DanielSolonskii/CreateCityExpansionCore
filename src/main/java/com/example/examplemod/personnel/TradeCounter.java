package com.example.examplemod.personnel;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityProtectionManager;
import com.example.examplemod.machine.PanelPainterItem;
import com.example.examplemod.network.PaintSprayFeedback;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = Personnel.ID)
public final class TradeCounter extends HorizontalDirectionalBlock implements EntityBlock {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Personnel.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Personnel.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES =
            DeferredRegister.create(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE, Personnel.ID);
    static final net.neoforged.neoforge.registries.DeferredBlock<TradeCounter> MARKET =
            BLOCKS.register("market_counter", () -> new TradeCounter(true, properties(SoundType.WOOD)));
    static final net.neoforged.neoforge.registries.DeferredBlock<TradeCounter> MALL =
            BLOCKS.register("mall_counter", () -> new TradeCounter(false, properties(SoundType.METAL)));
    static final java.util.function.Supplier<BlockEntityType<TradeCounterData>> TYPE = TYPES.register("trade_counter",
            () -> BlockEntityType.Builder.of(TradeCounterData::new, MARKET.get(), MALL.get()).build(null));
    static final IntegerProperty PART = IntegerProperty.create("part", 0, 3);
    static final EnumProperty<DyeColor> COLOR = EnumProperty.create("color", DyeColor.class);
    private static final MapCodec<TradeCounter> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(i -> i.group(
                    com.mojang.serialization.Codec.BOOL.fieldOf("market").forGetter(b -> b.market),
                    propertiesCodec()).apply(i, TradeCounter::new));
    final boolean market;

    private static Properties properties(SoundType sound) {
        return Properties.of().strength(2.5f, 1200).sound(sound).noOcclusion().pushReaction(PushReaction.BLOCK);
    }

    private TradeCounter(boolean market, Properties properties) {
        super(properties);
        this.market = market;
        registerDefaultState(defaultBlockState().setValue(PART, 0).setValue(FACING, Direction.NORTH)
                .setValue(COLOR, market ? DyeColor.RED : DyeColor.GRAY));
    }

    static void register(IEventBus bus) {
        ITEMS.registerSimpleBlockItem(MARKET);
        ITEMS.registerSimpleBlockItem(MALL);
        BLOCKS.register(bus);
        ITEMS.register(bus);
        TYPES.register(bus);
        bus.addListener(TradeCounter::creative);
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTab() == CreateCityExpansionCore.INDUSTRIAL_TAB.get()) {
            event.accept(MARKET.get());
            event.accept(MALL.get());
        }
    }

    @Override protected MapCodec<TradeCounter> codec() { return CODEC; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, PART, COLOR);
    }

    private int parts() { return market ? 4 : 2; }
    private static BlockPos partPos(BlockPos root, Direction front, int part) {
        return root.relative(front.getClockWise(), part / 2).above(part % 2);
    }
    private static BlockPos root(BlockPos pos, BlockState state) {
        int part = state.getValue(PART);
        return pos.relative(state.getValue(FACING).getCounterClockWise(), part / 2).below(part % 2);
    }
    static Direction front(BlockState state) { return state.getValue(FACING); }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var level = context.getLevel();
        var player = context.getPlayer();
        if (player == null || !player.hasPermissions(2)) return null;
        var root = context.getClickedPos();
        var front = context.getHorizontalDirection().getOpposite();
        var state = defaultBlockState().setValue(FACING, front);
        for (int part = 0; part < parts(); part++) {
            var pos = partPos(root, front, part);
            if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)
                    || part != 0 && !level.getBlockState(pos).canBeReplaced(context)
                    || !level.isUnobstructed(state.setValue(PART, part), pos, CollisionContext.empty())
                    || player instanceof ServerPlayer sp && !CityProtectionManager.canModify(sp.serverLevel(), sp, pos))
                return null;
        }
        return state;
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (level.isClientSide) return;
        for (int part = 1; part < parts(); part++) {
            level.setBlock(partPos(pos, front(state), part), state.setValue(PART, part), UPDATE_ALL);
        }
    }

    private boolean complete(Level level, BlockPos root, BlockState state) {
        for (int part = 0; part < parts(); part++) {
            var pos = partPos(root, front(state), part);
            if (!level.hasChunkAt(pos)) return false;
            var member = level.getBlockState(pos);
            if (!member.is(this) || member.getValue(PART) != part || front(member) != front(state)) return false;
        }
        return true;
    }

    static TradeCounterData loadForRelease(ServerLevel level, BlockPos root) {
        level.getChunkAt(root);
        var state = level.getBlockState(root);
        if (state.getBlock() instanceof TradeCounter counter && state.getValue(PART) == 0) {
            for (int part = 1; part < counter.parts(); part++) {
                var pos = partPos(root, front(state), part);
                if (!level.hasChunkAt(pos)) level.getChunkAt(pos);
            }
        }
        return find(level, root);
    }

    static TradeCounterData find(Level level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return null;
        var state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof TradeCounter counter)) return null;
        var root = root(pos, state);
        return counter.complete(level, root, state) && level.getBlockEntity(root) instanceof TradeCounterData data
                ? data : null;
    }

    boolean adjacent(BlockState state, BlockPos root, BlockPos npc) {
        for (int part = 0; part < parts(); part += 2) {
            if (partPos(root, front(state), part).distManhattan(npc) == 1 && root.getY() == npc.getY()) return true;
        }
        return false;
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        super.onRemove(state, level, pos, next, moved);
        if (!(level instanceof ServerLevel server) || next.is(this)) return;
        var root = root(pos, state);
        for (int part = 0; part < parts(); part++) {
            var other = partPos(root, front(state), part);
            if (other.equals(pos)) continue;
            if (!server.hasChunkAt(other)) server.getChunkAt(other);
            var member = server.getBlockState(other);
            if (member.is(this) && member.getValue(PART) == part && front(member) == front(state)) {
                level.removeBlock(other, false);
            }
        }
    }

    @SubscribeEvent
    public static void protectCounter(BlockEvent.BreakEvent event) {
        if (event.getState().getBlock() instanceof TradeCounter && !event.getPlayer().hasPermissions(2)) {
            event.setCanceled(true);
        }
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == 0 ? new TradeCounterData(pos, state) : null;
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(PART) == 1 && !market ? box(0, 0, 0, 16, 8, 16) : Shapes.block();
    }

    @Override protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (!market) return getShape(state, level, pos, context);
        return state.getValue(PART) % 2 == 0 ? box(0, 0, 0, 16, 15, 16) : box(0, 12, 0, 16, 16, 16);
    }

    static int offerAt(BlockState state, BlockPos pos, BlockHitResult hit, Player player) {
        if (!(state.getBlock() instanceof TradeCounter counter) || hit.getDirection() != front(state)) return -1;
        var origin = root(pos, state);
        var local = hit.getLocation().subtract(Vec3.atCenterOf(origin));
        var right = Vec3.atLowerCornerOf(front(state).getClockWise().getNormal());
        var ray = hit.getLocation().subtract(player.getEyePosition());
        double inward = -ray.dot(Vec3.atLowerCornerOf(front(state).getNormal()));
        if (inward <= 0) return -1;
        double x = 16 * (local.dot(right) + .5);
        double y = 16 * (local.y + .5);
        double dx = ray.dot(right) / inward, dy = ray.y / inward;
        double nearest = Double.POSITIVE_INFINITY;
        int selected = -1;
        for (int slot = 0; slot < Merchant.SLOTS; slot++) {
            var display = TradeDisplay.slot(counter.market, slot);
            double z = display.plateZ();
            if (Math.abs(x + dx*z - display.x()) <= display.plateWidth()/2
                    && Math.abs(y + dy*z - display.plateY()) <= 1.5 && z < nearest) {
                nearest = z;
                selected = slot;
            }
            // Intersect the ray with the inclined tray, allowing for the thickness of a displayed block.
            double divisor = TradeDisplay.SLOPE - dy;
            if (divisor <= 0) continue;
            double surface = (y - display.trayY() + display.trayZ()*TradeDisplay.SLOPE) / divisor;
            double reach = counter.market ? 5.5 : 2.4;
            z = Math.clamp(surface, display.trayZ()-reach, display.trayZ()+reach);
            double above = (surface-z)*divisor;
            if (above >= -.01 && above <= (counter.market ? 6.8 : 4.7)
                    && Math.abs(x + dx*z - display.x()) <= (counter.market ? 4.4 : 6)
                    && z < nearest) {
                nearest = z;
                selected = slot;
            }
        }
        return selected;
    }

    public static boolean handleTradeClick(ServerPlayer player, InteractionHand hand, BlockPos pos, BlockHitResult hit) {
        if (player.isSpectator() || player.isSecondaryUseActive()) return false;
        var held = player.getItemInHand(hand);
        if (player.hasPermissions(2) && held.is(Personnel.TERMINAL.get()) && Merchant.JOB.equals(Terminal.profession(held)))
            return false;
        var level = player.serverLevel();
        int slot = offerAt(level.getBlockState(pos), pos, hit, player);
        if (slot < 0) return false;
        var counter = find(level, pos);
        var offer = counter == null ? null : counter.offer(slot);
        if (offer == null) return false;
        // The client may send a fallback offhand packet before the display update arrives.
        if (hand == InteractionHand.OFF_HAND) return true;
        if (counter.buying() && !Merchant.matches(held, offer)
                && Merchant.matches(player.getOffhandItem(), offer)) hand = InteractionHand.OFF_HAND;
        Merchant.trade(player, hand, counter, slot);
        return true;
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return InteractionResult.PASS;
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                        Player player, InteractionHand hand, BlockHitResult hit) {
        var counter = find(level, pos);
        if (counter == null) return ItemInteractionResult.FAIL;
        if (stack.is(Personnel.TERMINAL.get()) && player.hasPermissions(2) && Merchant.JOB.equals(Terminal.profession(stack))) {
            if (player instanceof ServerPlayer sp) Merchant.selectCounter(sp, stack, counter);
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        int slot = offerAt(state, pos, hit, player);
        if (slot >= 0 && counter.offer(slot) != null)
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        boolean spray = stack.getItem() instanceof PanelPainterItem;
        DyeColor color = spray ? PanelPainterItem.color(stack)
                : stack.getItem() instanceof DyeItem dye ? dye.getDyeColor() : null;
        if (color == null) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if (!player.hasPermissions(2)) return ItemInteractionResult.FAIL;
        if (player instanceof ServerPlayer sp && !paint(sp, counter, color, spray, stack, hand, hit))
            return ItemInteractionResult.FAIL;
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    private boolean paint(ServerPlayer player, TradeCounterData counter, DyeColor color, boolean spray,
                          ItemStack stack, InteractionHand hand, BlockHitResult hit) {
        ServerLevel level = player.serverLevel();
        var root = counter.getBlockPos();
        var state = counter.getBlockState();
        Direction front = front(state);
        if (state.getValue(COLOR) == color) return true;
        for (int part = 0; part < parts(); part++) {
            if (!CityProtectionManager.canModify(level, player, partPos(root, front, part))) return false;
        }
        for (int part = 0; part < parts(); part++) {
            var pos = partPos(root, front, part);
            level.setBlock(pos, level.getBlockState(pos).setValue(COLOR, color), UPDATE_CLIENTS);
        }
        if (spray) PaintSprayFeedback.send(player, hand, hit.getLocation(), color);
        else stack.consume(1, player);
        return true;
    }
}

