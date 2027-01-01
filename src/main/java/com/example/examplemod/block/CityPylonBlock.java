package com.example.examplemod.block;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityClaims;
import com.example.examplemod.city.CityColors;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityRelocation;
import com.example.examplemod.city.CityDevelopmentRequirements;
import com.example.examplemod.mine.MineControllerBlockEntity;
import com.example.examplemod.menu.CityPylonMenu;
import com.mojang.serialization.MapCodec;
import com.example.examplemod.city.CityMember;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class CityPylonBlock extends BaseEntityBlock {

    public static final MapCodec<CityPylonBlock> CODEC =
            simpleCodec(CityPylonBlock::new);

    /**
     * Модель Astra имеет фронтальную сторону: экран, лампы и селектор
     * обращены в -Z (north). Без этого свойства модель всегда смотрела бы
     * на north.
     *
     * <p>Значение по умолчанию — NORTH, то есть ровно то, что было до
     * добавления свойства. Уже установленные пилоны в сохранённых мирах
     * получат NORTH и потому будут выглядеть так же, как раньше.
     */
    public static final DirectionProperty FACING =
            BlockStateProperties.HORIZONTAL_FACING;

    /**
     * Максимальная удалённость соседнего города от пилона,
     * чтобы он мог попасть в кадр карты. Совпадает с
     * MAX_PAN_DISTANCE панели карты.
     */
    public static final int MAP_PEER_RANGE = 512;

    /**
     * Габариты collision/selection из integration_manifest.json.
     * Тело пилона: основание 1..15, корпус 2..13, верхний модуль 13..15.9.
     */
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(1.0D, 0.0D, 1.0D, 15.0D, 2.85D, 15.0D),
            Block.box(2.0D, 2.85D, 3.0D, 14.0D, 13.0D, 14.0D),
            Block.box(4.5D, 13.0D, 5.5D, 11.5D, 15.9D, 12.5D)
    );

    public CityPylonBlock(
            BlockBehaviour.Properties properties
    ) {
        super(properties.strength(2.0F, 3600000.0F).requiresCorrectToolForDrops()
                .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));
        /*
         * NORTH — значение по умолчанию. Оно же сохраняет текущий
         * внешний вид для всех пилонов, установленных до этого изменения.
         */
        this.registerDefaultState(
                this.stateDefinition.any()
                        .setValue(FACING, Direction.NORTH)
        );
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        boolean protectedPylon = level instanceof ServerLevel serverLevel
                ? hasCity(serverLevel, pos)
                : level.getBlockEntity(pos) instanceof CityPylonBlockEntity pylon && pylon.isActive();
        return protectedPylon ? 0.0F : super.getDestroyProgress(state, player, level, pos);
    }

    public static boolean hasCity(ServerLevel level, BlockPos pos) {
        return CityManager.get(level.getServer().overworld())
                .getCityByPylon(level.dimension().location(), pos) != null;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    /**
     * BaseEntityBlock по умолчанию возвращает INVISIBLE, потому что рассчитывает
     * на полностью кастомный рендерер. Здесь корпус рисует обычный blockstate,
     * поэтому возвращаем MODEL: анимированные части добавляет BlockEntityRenderer.
     */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected void createBlockStateDefinition(
            net.minecraft.world.level.block.state.StateDefinition.Builder<
                    net.minecraft.world.level.block.Block,
                    BlockState
                    > builder
    ) {
        builder.add(FACING);
    }

    @Override
    protected VoxelShape getShape(
            BlockState state,
            BlockGetter level,
            BlockPos pos,
            CollisionContext context
    ) {
        return SHAPE;
    }

    @Override
    protected VoxelShape getCollisionShape(
            BlockState state,
            BlockGetter level,
            BlockPos pos,
            CollisionContext context
    ) {
        return SHAPE;
    }

    @Override
    public BlockState getStateForPlacement(
            BlockPlaceContext context
    ) {
        // A rejected destination must leave the carried pylon in the player's hand.
        if (context.getLevel() instanceof ServerLevel level && CityRelocation.containsTicket(context.getItemInHand())) {
            if (!(context.getPlayer() instanceof ServerPlayer player) || player.serverLevel() != level) return null;
            String rejection = CityRelocation.validateItem(player, context.getClickedPos(), context.getItemInHand(), false);
            if (!rejection.isEmpty()) {
                player.sendSystemMessage(Component.literal(rejection));
                return null;
            }
        }
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState previous, boolean moving) {
        super.onPlace(state, level, pos, previous, moving);
        if (level instanceof ServerLevel && !level.restoringBlockSnapshots && !level.captureBlockSnapshots
                && level.getChunkAt(pos).getBlockEntity(pos) instanceof CityPylonBlockEntity pylon) {
            pylon.finishPlacement();
        }
    }

    @Override
    public BlockEntity newBlockEntity(
            BlockPos pos,
            BlockState state
    ) {
        return new CityPylonBlockEntity(pos, state);
    }

    /**
     * Вычисляет, активен ли пилон, по данным CityManager.
     *
     * <p>Чистая функция чтения: не обращается к BlockEntity и ничего
     * не меняет. Это принципиально, потому что вызывается из
     * {@code BlockEntity#setLevel}, то есть в момент регистрации
     * самого BlockEntity. Любой {@code level.getBlockEntity(pos)}
     * здесь вызвал бы повторную регистрацию и переполнение стека.
     *
     * @return true, если за позицией стоит город и пилон активен
     */
    public static boolean computeActive(
            Level level,
            BlockPos pos
    ) {
        if (level.isClientSide || !(level instanceof ServerLevel serverLevel)) {
            return false;
        }
        City city = CityManager.get(serverLevel.getServer().overworld())
                .getCityByPylon(serverLevel.dimension().location(), pos);
        return city != null && city.isPylonActive();
    }

    /**
     * Обновляет флаг активности уже существующего BlockEntity.
     *
     * <p>Безопасно вызывать только когда BlockEntity уже зарегистрирован
     * в чанке, то есть снаружи setLevel/addAndRegisterBlockEntity.
     * Используется при размещении блока.
     */
    public static void refreshActive(
            Level level,
            BlockPos pos
    ) {
        if (level.isClientSide) {
            return;
        }
        if (level.getBlockEntity(pos) instanceof CityPylonBlockEntity pylon) {
            pylon.setActive(computeActive(level, pos));
        }
    }

    @Override
    public MenuProvider getMenuProvider(
            BlockState state,
            Level level,
            BlockPos pos
    ) {
        return new SimpleMenuProvider(
                (containerId, inventory, player) ->
                        new CityPylonMenu(
                                containerId,
                                inventory,
                                pos
                        ),
                Component.translatable(
                        "menu.createcityexpansioncore.city_pylon"
                )
        );
    }

    @Override
    public InteractionResult useWithoutItem(
            BlockState state,
            Level level,
            BlockPos pos,
            Player player,
            BlockHitResult hit
    ) {

        if (!level.isClientSide
                && player instanceof ServerPlayer serverPlayer) {

            ServerLevel overworld =
                    serverPlayer
                            .serverLevel()
                            .getServer()
                            .overworld();

            CityManager cityManager =
                    CityManager.get(overworld);

            City city = cityManager.getCityByPylon(
                    serverPlayer.serverLevel().dimension().location(), pos
            );

            if (city != null) {
                cityManager.markPylonActive(city);
                // Синхронизируем визуальный флаг с моделью города.
                refreshActive(serverPlayer.serverLevel(), pos);
            }

            serverPlayer.openMenu(
                    state.getMenuProvider(
                            level,
                            pos
                    ),
                    data -> {

                        /*
                         * =================================
                         * ПОЗИЦИЯ ПИЛОНА
                         * =================================
                         */

                        data.writeBlockPos(pos);
                        data.writeResourceLocation(
                                serverPlayer.serverLevel().dimension().location()
                        );

                        /*
                         * =================================
                         * ЕСТЬ ЛИ ГОРОД
                         * =================================
                         */

                        data.writeBoolean(
                                city != null
                        );

                        /*
                         * =================================
                         * НАЗВАНИЕ
                         * =================================
                         */

                        data.writeUtf(
                                city != null
                                        ? city.getName()
                                        : ""
                        );

                        /*
                         * =================================
                         * УРОВЕНЬ
                         * =================================
                         */

                        data.writeVarInt(
                                city != null
                                        ? city.getLevel()
                                        : 1
                        );

                        /*
                         * =================================
                         * ТЕРРИТОРИЯ И ЦВЕТ
                         * =================================
                         *
                         * Старый квадратный territorySize больше не
                         * передаётся: вкладка «Территория» показывает
                         * реальное число участков 50×50, собственный
                         * цвет города и право им управлять.
                         */

                        data.writeVarInt(
                                city != null
                                        ? city.getClaimedPlotCount()
                                        : 0
                        );

                        data.writeVarInt(
                                city != null
                                        ? city.getColorRgb()
                                        : CityColors.defaultColor(
                                        CityClaims.pylonPlot(
                                                serverPlayer.serverLevel().dimension().location(),
                                                pos
                                        ).packedXZ())
                        );

                        data.writeBoolean(
                                city != null && city.isAdmin(serverPlayer.getUUID())
                        );

                        /*
                         * =================================
                         * ЕСТЬ ЛИ ВЛАДЕЛЕЦ
                         * =================================
                         */

                        data.writeBoolean(
                                city != null
                        );

                        /*
                         * =================================
                         * UUID ВЛАДЕЛЬЦА
                         * =================================
                         */

                        if (city != null) {

                            data.writeUUID(
                                    city.getOwner()
                            );
                        }

                        /*
                         * =================================
                         * УЧАСТНИКИ
                         * =================================
                         */

                        if (city != null) {

                            data.writeVarInt(
                                    city.getMembers().size()
                            );

                            for (var member : city.getMembers()) {
                                data.writeUUID(member.getPlayerId());
                                data.writeVarInt(member.getRole().ordinal());
                                data.writeUtf(com.example.examplemod.auth.PlayerNames.name(serverPlayer.getServer(), member.getPlayerId()), 64);
                            }

                        } else {

                            data.writeVarInt(0);
                        }

                        data.writeVarInt(city != null ? city.plotLimit() : 1);
                        data.writeBoolean(city == null || city.isPylonActive());
                        // Project lists can exceed the menu opening packet. Send them in the normal state sync.
                        data.writeVarInt(0);
                        data.writeBoolean(false);
                        data.writeVarInt(0);
                    }
            );

            /*
             * =========================================
             * СОСЕДНИЕ ГОРОДА ДЛЯ КАРТЫ
             * =========================================
             *
             * Отдельный разовый пакет: список городов не влезает в
             * данные меню, потому что меню открывается на конкретного
             * игрока, а карта интересует всем, кто на неё смотрит.
             *
             * Передаётся ТОЛЬКО визуальная информация: имя, позиция
             * пилона, цвет и реально заявленные участки 50×50. Ни прав,
             * ни экономики, ни проектов чужих городов клиент не
             * получает.
             *
             * Список строится один раз из CityManager.getCities(),
             * то есть из канонического хранилища городов. Собственного
             * хранилища «соседей» не заводится. Тот же снимок
             * пересылается после каждого claim участка и смены цвета,
             * поэтому карта обновляется без повторного открытия пилона.
             */
            if (city != null && !city.getProjects().isEmpty()) {
                PacketDistributor.sendToPlayer(serverPlayer, com.example.examplemod.city.CityProjectNetworkHandlers
                        .createState(serverPlayer.server,city,serverPlayer));
            }
            com.example.examplemod.city.CityTerritoryHandlers.sendTerritories(serverPlayer, city);
        }

        return InteractionResult.sidedSuccess(
                level.isClientSide
        );
    }

    /**
     * Список соседних городов отправляется общим обработчиком
     * {@link com.example.examplemod.city.CityTerritoryHandlers#sendTerritories}:
     * при открытии пилона и после каждого изменения территории он
     * собирается одинаково, поэтому карта не может показать одно, а
     * сервер считать другое.
     */
    @Override
    public void setPlacedBy(
            Level level,
            BlockPos pos,
            BlockState state,
            LivingEntity placer,
            ItemStack stack
    ) {
        super.setPlacedBy(level, pos, state, placer, stack);
        /*
         * Обновляем визуальный флаг активности сразу после установки,
         * чтобы лампы были корректны и для нового пилона.
         */
        refreshActive(level, pos);
        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel)
                || !(placer instanceof ServerPlayer player)) {
            return;
        }
        CityManager manager = CityManager.get(serverLevel.getServer().overworld());
        var dimension = serverLevel.dimension().location();
        if (CityRelocation.containsTicket(stack)) {
            var carried = stack.copyWithCount(1);
            var position = pos.immutable();
            Runnable finish = () -> {
                String rejection = player.serverLevel() == serverLevel
                        ? CityRelocation.validateItem(player, position, carried, true)
                        : "Пилон можно перенести только в пределах одного измерения.";
                if (!rejection.isEmpty()) {
                    if (serverLevel.removeBlock(position, false) && !player.getAbilities().instabuild) {
                        player.getInventory().placeItemBackInInventory(carried, false);
                    }
                    player.sendSystemMessage(Component.literal(rejection));
                    return;
                }
                refreshActive(serverLevel, position);
                player.sendSystemMessage(Component.literal("Пилон установлен. Границы города обновлены."));
            };
            // NeoForge can still cancel a placement after setPlacedBy. Its committed onPlace
            // is only called after all event listeners accepted the captured snapshot.
            if (serverLevel.captureBlockSnapshots && serverLevel.getBlockEntity(pos) instanceof CityPylonBlockEntity pylon) {
                pylon.afterPlacement(finish);
            } else {
                finish.run();
            }
            return;
        }
        UUID linkedCityId = com.example.examplemod.city.CityPylonItemData.read(stack).orElse(null);
        City target = linkedCityId == null
                ? manager.getMemberCity(player.getUUID())
                : manager.getCity(linkedCityId);

        if (linkedCityId != null && (target == null
                || !target.isAdmin(player.getUUID()))) {
            rejectPlacement(serverLevel, pos, player, stack,
                    "message.createcityexpansioncore.pylon.restore.not_owner");
            return;
        }
        City existingAtPosition = manager.getCityByPylon(dimension, pos);
        if (linkedCityId == null && existingAtPosition != null
                && !existingAtPosition.isAdmin(player.getUUID())) {
            rejectPlacement(serverLevel, pos, player, stack,
                    "message.createcityexpansioncore.pylon.restore.foreign_city");
            return;
        }
        if (target == null || !target.isAdmin(player.getUUID())) {
            return;
        }
        // Repair saves where an explosion/command removed the old block without
        // playerWillDestroy. Never interpret an unloaded chunk as a missing pylon.
        if (target.isPylonActive()) {
            var oldLevel = serverLevel.getServer().getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, target.getPylonDimension()));
            var oldPos = target.getPylonPos();
            if (oldLevel != null && oldLevel.hasChunkAt(oldPos)
                    && !oldLevel.getBlockState(oldPos).is(this)) {
                manager.markPylonRelocating(target);
            } else if (dimension.equals(target.getPylonDimension()) && pos.equals(oldPos)) {
                // This is the newly placed block at the saved position, not a
                // surviving old pylon (placement necessarily replaced that cell).
                manager.markPylonRelocating(target);
            }
        }
        if (target.isPylonActive()) {
            rejectPlacement(serverLevel, pos, player, stack,
                    "message.createcityexpansioncore.pylon.restore.already_active");
            return;
        }
        if (!manager.rebindPylon(target, dimension, pos)) {
            rejectPlacement(serverLevel, pos, player, stack,
                    "message.createcityexpansioncore.pylon.restore.failed");
            return;
        }
        // rebindPylon переводит город в активное состояние — обновляем лампы.
        refreshActive(serverLevel, pos);
        player.sendSystemMessage(Component.translatable(
                "message.createcityexpansioncore.pylon.restore.complete", target.getName()
        ));
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moving) {
        if (!state.is(replacement.getBlock()) && level instanceof ServerLevel serverLevel) {
            var manager = CityManager.get(serverLevel.getServer().overworld());
            var city = manager.getCityByPylon(serverLevel.dimension().location(), pos);
            if (city != null) manager.markPylonRelocating(city);
        }
        super.onRemove(state, level, pos, replacement, moving);
    }

    private static void rejectPlacement(
            ServerLevel level,
            BlockPos pos,
            Player player,
            ItemStack source,
            String message
    ) {
        level.removeBlock(pos, false);
        if (!player.getAbilities().instabuild) {
            ItemStack refund = source.copy();
            refund.setCount(1);
            Block.popResource(level, pos, refund);
        }
        player.sendSystemMessage(Component.translatable(message));
    }

    @Override
    public BlockState playerWillDestroy(
            Level level,
            BlockPos pos,
            BlockState state,
            Player player
    ) {
        if (!level.isClientSide() && level instanceof ServerLevel serverLevel) {
            CityManager manager = CityManager.get(serverLevel.getServer().overworld());
            City city = manager.getCityByPylon(serverLevel.dimension().location(), pos);
            if (player.getAbilities().instabuild) {
                Block.popResource(serverLevel, pos, transferableStack(city));
            }
            if (city != null) {
                manager.markPylonRelocating(city);
                // Пилон снят -> лампы должны погаснуть сразу.
                refreshActive(serverLevel, pos);
                player.sendSystemMessage(Component.translatable(
                        "message.createcityexpansioncore.pylon.relocating", city.getName()
                ));
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public void playerDestroy(
            Level level,
            Player player,
            BlockPos pos,
            BlockState state,
            net.minecraft.world.level.block.entity.BlockEntity blockEntity,
            net.minecraft.world.item.ItemStack tool
    ) {

        super.playerDestroy(
                level,
                player,
                pos,
                state,
                blockEntity,
                tool
        );

        if (!level.isClientSide && level instanceof ServerLevel serverLevel
                && !player.getAbilities().instabuild) {
            City city = CityManager.get(serverLevel.getServer().overworld())
                    .getCityByPylon(serverLevel.dimension().location(), pos);
            Block.popResource(serverLevel, pos, transferableStack(city));
        }
    }

    public static ItemStack transferableStack(City city) {
        ItemStack result = new ItemStack(CreateCityExpansionCore.CITY_PYLON_ITEM.get());
        if (city != null) {
            com.example.examplemod.city.CityPylonItemData.write(result, city.getId());
        }
        return result;
    }
}
