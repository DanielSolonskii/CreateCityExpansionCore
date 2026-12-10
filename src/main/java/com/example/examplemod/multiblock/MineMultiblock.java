package com.example.examplemod.multiblock;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.machine.MachinePanels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.ArrayList;
import java.util.List;

public class MineMultiblock {

    /*
     * Размер структуры.
     */
    public static final int WIDTH = 10;
    public static final int HEIGHT = 3;
    public static final int DEPTH = 10;

    /*
     * Положение Controller внутри структуры.
     *
     * X = 4
     * Y = 1
     * Z = 0
     */
    private static final int CONTROLLER_X = 4;
    private static final int CONTROLLER_Y = 1;
    private static final int CONTROLLER_Z = 0;

    /*
     * =========================================================
     * ОСНОВНАЯ ПРОВЕРКА
     * =========================================================
     */

    public static boolean isAssembled(
            ServerLevel level,
            BlockPos controllerPos
    ) {

        ValidationResult result =
                validate(
                        level,
                        controllerPos
                );

        return result.assembled();
    }

    /*
     * =========================================================
     * ПОЛНАЯ ПРОВЕРКА
     * =========================================================
     */

    private static final class Memo {
        final StructureWatch watch = new StructureWatch();
        ValidationResult result;
    }

    // Server and client validate independently. Values never hold a controller or its level.
    private static final ThreadLocal<java.util.WeakHashMap<net.minecraft.world.level.block.entity.BlockEntity, Memo>>
            VALIDATIONS = ThreadLocal.withInitial(java.util.WeakHashMap::new);

    public static ValidationResult validate(Level level, BlockPos controllerPos) {
        var controller = level.getChunkSource().getChunkNow(controllerPos.getX() >> 4, controllerPos.getZ() >> 4);
        if (controller == null) return ValidationResult.failed("Часть структуры не загружена.");
        var entity = controller.getBlockEntity(controllerPos, net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.CHECK);
        var state = level.getBlockState(controllerPos);
        if (entity == null || !state.is(CreateCityExpansionCore.MINE_CONTROLLER.get()))
            return scan(level, controllerPos);
        var layout = MineBlueprints.current();
        var face = state.getValue(BlockStateProperties.HORIZONTAL_FACING);
        var memo = VALIDATIONS.get().computeIfAbsent(entity, ignored -> new Memo());
        if (memo.result != null && memo.watch.fresh(level, layout, controllerPos, face)) return memo.result;
        var result = scan(level, controllerPos);
        memo.result = result.assembled() ? result : null;
        if (memo.result != null) {
            var origin = getOrigin(controllerPos, face);
            memo.watch.remember(level, layout, controllerPos, face, add -> {
                if (layout.legacyBase()) {
                    for (int x = 0; x < WIDTH; x++)
                        for (int z = 0; z < DEPTH; z++)
                            for (int y = 0; y < HEIGHT; y++)
                                add.accept(getWorldPosition(origin, face, x, y, z));
                } else {
                    for (var p : layout.blocks(BlueprintCatalog.Tier.I).keySet())
                        add.accept(getWorldPosition(origin, face, p.getX(), p.getY(), p.getZ()));
                }
            });
        }
        return result;
    }

    private static ValidationResult scan(
            Level level,
            BlockPos controllerPos
    ) {

        /*
         * 1. Controller действительно существует.
         */
        BlockState controllerState =
                level.getBlockState(
                        controllerPos
                );

        if (!controllerState.is(
                CreateCityExpansionCore.MINE_CONTROLLER.get()
        )) {

            return ValidationResult.failed(
                    "Контроллер отсутствует."
            );
        }

        /*
         * 2. Получаем направление машины.
         */
        Direction facing =
                controllerState.getValue(
                        BlockStateProperties.HORIZONTAL_FACING
                );

        /*
         * 3. Находим начало структуры.
         */
        BlockPos origin =
                getOrigin(
                        controllerPos,
                        facing
                );
        MineBlueprints.Layout blueprint = MineBlueprints.current();
        if (!blueprint.legacyBase()) {
            return validateBlueprint(level, origin, facing, blueprint);
        }

        /*
         * 4. Проверяем всю структуру.
         */
        int correctBlocks = 0;
        int requiredBlocks = 0;

        List<BlockPos> incorrectBlocks =
                new ArrayList<>();

        // Shared by server validation and the client visual guard. Never load chunks.
        for (int x : new int[]{0, WIDTH - 1}) {
            for (int z : new int[]{0, DEPTH - 1}) {
                if (!level.hasChunkAt(getWorldPosition(origin, facing, x, 0, z))) {
                    return ValidationResult.failed("Часть структуры не загружена.");
                }
            }
        }
        List<BlockPos> detectedPowerPorts = findAllPowerPorts(level, origin, facing);
        int[] powerLocal = detectedPowerPorts.size() == 1
                ? findLocalInterfacePosition(origin, facing, detectedPowerPorts.getFirst())
                : new int[]{-1, -1};
        for (int y = 0; y < HEIGHT; y++) {

            for (int x = 0; x < WIDTH; x++) {

                for (int z = 0; z < DEPTH; z++) {

                    /*
                     * Controller уже находится
                     * внутри структуры.
                     */
                    BlockPos pos =
                            getWorldPosition(
                                    origin,
                                    facing,
                                    x,
                                    y,
                                    z
                            );

                    if (isPowerServicePosition(x, y, z, powerLocal[0], powerLocal[1])) {
                        continue;
                    }

                    requiredBlocks++;

                    if (matchesBlueprintCell(blueprint, new BlockPos(x, y, z), level.getBlockState(pos), facing)) {

                        correctBlocks++;

                    } else {

                        incorrectBlocks.add(pos);
                    }
                }
            }
        }

        /*
         * =====================================================
         * POWER PORT
         * =====================================================
         */

        List<BlockPos> powerPorts = detectedPowerPorts;

        if (powerPorts.size() != 1) {

            return ValidationResult.failed(
                    "Необходим ровно один Power Port.",
                    correctBlocks,
                    requiredBlocks,
                    incorrectBlocks
            );
        }

        BlockPos powerPort =
                powerPorts.get(0);

        /*
         * =====================================================
         * GATEWAY
         * =====================================================
         */

        List<BlockPos> gateways =
                findAllGateways(
                        level,
                        origin,
                        facing
                );

        if (gateways.size() != 1) {

            return ValidationResult.failed(
                    "Необходим ровно один Gateway.",
                    correctBlocks,
                    requiredBlocks,
                    incorrectBlocks
            );
        }

        for (BlockPos port : List.of(powerPort, gateways.get(0))) {
            var role = port.equals(powerPort)
                    ? com.example.examplemod.machine.MachineDisplaySource.Role.ENERGY
                    : com.example.examplemod.machine.MachineDisplaySource.Role.OUTPUT;
            if (com.example.examplemod.machine.MachineDisplayBlock.adjacentDisplay(port, role,
                    pos -> level.hasChunkAt(pos) ? level.getBlockState(pos) : null) == null) {
                return ValidationResult.failed("Рядом с каждым портом нужен соответствующий технический экран.",
                        correctBlocks, requiredBlocks, List.of(port));
            }
        }

        /*
         * =====================================================
         * ПРОВЕРКА КОНТРОЛЛЕРА
         * =====================================================
         */

        BlockPos expectedController =
                getWorldPosition(
                        origin,
                        facing,
                        CONTROLLER_X,
                        CONTROLLER_Y,
                        CONTROLLER_Z
                );

        if (!expectedController.equals(
                controllerPos
        )) {

            return ValidationResult.failed(
                    "Контроллер находится не в правильной позиции.",
                    correctBlocks,
                    requiredBlocks,
                    incorrectBlocks
            );
        }

        /*
         * =====================================================
         * ФИНАЛ
         * =====================================================
         */

        if (!incorrectBlocks.isEmpty()) {

            return ValidationResult.failed(
                    "В конструкции есть неправильные блоки.",
                    correctBlocks,
                    requiredBlocks,
                    incorrectBlocks
            );
        }

        return ValidationResult.success(
                correctBlocks,
                requiredBlocks,
                powerPort,
                gateways.get(0)
        );
    }

    /*
     * =========================================================
     * EXPECTED BLOCK
     * =========================================================
     */

    private static ValidationResult validateBlueprint(Level level, BlockPos origin, Direction facing,
                                                       MineBlueprints.Layout blueprint) {
        var blocks = blueprint.blocks(BlueprintCatalog.Tier.I);
        var rotation = MineBlueprints.rotation(facing);
        List<BlockPos> incorrect = new ArrayList<>();
        for (var entry : blocks.entrySet()) {
            BlockPos local = entry.getKey();
            BlockPos pos = getWorldPosition(origin, facing, local.getX(), local.getY(), local.getZ());
            if (!level.hasChunkAt(pos)) return ValidationResult.failed("Часть структуры не загружена.");
            if (!matchesState(entry.getValue(), level.getBlockState(pos), rotation)) incorrect.add(pos);
        }
        int total = blocks.size();
        if (!incorrect.isEmpty()) {
            return ValidationResult.failed("В конструкции есть неправильные блоки.",
                    total - incorrect.size(), total, List.copyOf(incorrect));
        }
        BlockPos power = blueprint.powerPort();
        BlockPos gateway = blueprint.gateway();
        return ValidationResult.success(total, total,
                getWorldPosition(origin, facing, power.getX(), power.getY(), power.getZ()),
                getWorldPosition(origin, facing, gateway.getX(), gateway.getY(), gateway.getZ()));
    }

    private static boolean matchesBlueprintCell(MineBlueprints.Layout blueprint, BlockPos local, BlockState actual, Direction facing) {
        if (MineBlueprints.isInterface(local)) {
            return isCorrectInterfaceBlock(actual);
        }
        return matchesState(blueprint.baseState(local), actual, MineBlueprints.rotation(facing));
    }

    private static boolean matchesState(BlockState expected, BlockState actual, net.minecraft.world.level.block.Rotation rotation) {
        if (expected.getBlock() instanceof com.example.examplemod.electrical.DrillUnitBlock
                || expected.getBlock() instanceof com.example.examplemod.machine.MachineDisplayBlock
                || expected.getBlock() instanceof com.example.examplemod.electrical.MinePowerPortBlock) {
            return MachinePanels.withoutColor(actual)
                    == MachinePanels.withoutColor(MineBlueprints.rotate(expected, rotation));
        }
        return expected.isAir() || BlueprintMaterials.matches(expected, actual);
    }

    private static boolean isCorrectInterfaceBlock(BlockState state) {
        return state.is(CreateCityExpansionCore.MINE_FRAME.get())
                || state.is(CreateCityExpansionCore.MINE_POWER_PORT.get())
                || state.is(CreateCityExpansionCore.MINE_GATEWAY.get());
    }

    /*
     * =========================================================
     * POWER PORT
     * =========================================================
     */

    private static List<BlockPos> findAllPowerPorts(
            Level level,
            BlockPos origin,
            Direction facing
    ) {

        List<BlockPos> result =
                new ArrayList<>();

        for (int x = 0; x < WIDTH; x++) {

            for (int z = 0; z < DEPTH; z++) {

                if (!isOuterPosition(
                        x,
                        z
                )) {

                    continue;
                }

                /*
                 * Controller position.
                 */
                if (x == CONTROLLER_X
                        && z == CONTROLLER_Z) {

                    continue;
                }

                BlockPos pos =
                        getWorldPosition(
                                origin,
                                facing,
                                x,
                                1,
                                z
                        );

                if (level.getBlockState(pos)
                        .is(
                                CreateCityExpansionCore
                                        .MINE_POWER_PORT
                                        .get()
                        )) {

                    result.add(pos);
                }
            }
        }

        return result;
    }

    /*
     * =========================================================
     * GATEWAY
     * =========================================================
     */

    private static List<BlockPos> findAllGateways(
            Level level,
            BlockPos origin,
            Direction facing
    ) {

        List<BlockPos> result =
                new ArrayList<>();

        for (int x = 0; x < WIDTH; x++) {

            for (int z = 0; z < DEPTH; z++) {

                if (!isOuterPosition(
                        x,
                        z
                )) {

                    continue;
                }

                /*
                 * Controller.
                 */
                if (x == CONTROLLER_X
                        && z == CONTROLLER_Z) {

                    continue;
                }

                BlockPos pos =
                        getWorldPosition(
                                origin,
                                facing,
                                x,
                                1,
                                z
                        );

                if (level.getBlockState(pos)
                        .is(
                                CreateCityExpansionCore
                                        .MINE_GATEWAY
                                        .get()
                        )) {

                    result.add(pos);
                }
            }
        }

        return result;
    }

    /*
     * =========================================================
     * OUTER POSITION
     * =========================================================
     */

    private static boolean isOuterPosition(
            int x,
            int z
    ) {

        return x == 0
                || x == WIDTH - 1
                || z == 0
                || z == DEPTH - 1;
    }

    private static boolean isServiceSpace(
            ServerLevel level,
            BlockPos origin,
            Direction facing,
            int x,
            int y,
            int z
    ) {
        if (y != 1) {
            return false;
        }
        List<BlockPos> ports = findAllPowerPorts(level, origin, facing);
        if (ports.size() != 1) {
            return false;
        }
        int[] local = findLocalInterfacePosition(origin, facing, ports.get(0));
        return isPowerServicePosition(x, y, z, local[0], local[1]);
    }

    static boolean isPowerServicePosition(int x, int y, int z, int portX, int portZ) {
        if (y != 1 || portX < 0 || portZ < 0) {
            return false;
        }
        if (portZ == 0 || portZ == DEPTH - 1) {
            return z == portZ && Math.abs(x - portX) == 1;
        }
        if (portX == 0 || portX == WIDTH - 1) {
            return x == portX && Math.abs(z - portZ) == 1;
        }
        return false;
    }

    private static int[] findLocalInterfacePosition(
            BlockPos origin,
            Direction facing,
            BlockPos target
    ) {
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z < DEPTH; z++) {
                if (getWorldPosition(origin, facing, x, 1, z).equals(target)) {
                    return new int[]{x, z};
                }
            }
        }
        return new int[]{-1, -1};
    }

    /** Canonical member positions; wire service cells are deliberately excluded. */
    public static List<BlockPos> visualMembers(BlockPos controller, Direction facing, BlockPos powerPort) {
        BlockPos origin = getOrigin(controller, facing);
        int[] power = findLocalInterfacePosition(origin, facing, powerPort);
        List<BlockPos> members = new ArrayList<>();
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                for (int z = 0; z < DEPTH; z++) {
                    if (!isPowerServicePosition(x, y, z, power[0], power[1])) {
                        members.add(getWorldPosition(origin, facing, x, y, z));
                    }
                }
            }
        }
        return List.copyOf(members);
    }

    /** Corner gateway priority matches the validator's north/south service convention. */
    public static Direction interfaceOutward(BlockPos controller, Direction facing, BlockPos port) {
        int[] local = findLocalInterfacePosition(getOrigin(controller, facing), facing, port);
        if (local[1] == 0) return facing;
        if (local[1] == DEPTH - 1) return facing.getOpposite();
        if (local[0] == 0) return facing.getCounterClockWise();
        if (local[0] == WIDTH - 1) return facing.getClockWise();
        throw new IllegalArgumentException("Interface is not on the canonical perimeter: " + port);
    }

    /*
     * =========================================================
     * ORIGIN
     * =========================================================
     */

    public static BlockPos getOrigin(
            BlockPos controllerPos,
            Direction facing
    ) {

        Direction right =
                facing.getClockWise();

        return controllerPos
                .below(CONTROLLER_Y)
                .relative(
                        right.getOpposite(),
                        CONTROLLER_X
                );
    }

    /*
     * =========================================================
     * WORLD POSITION
     * =========================================================
     */

    public static BlockPos getWorldPosition(
            BlockPos origin,
            Direction facing,
            int x,
            int y,
            int z
    ) {

        Direction right =
                facing.getClockWise();

        Direction backward =
                facing.getOpposite();

        BlockPos result =
                origin.above(y);

        result =
                result.relative(
                        right,
                        x
                );

        result =
                result.relative(
                        backward,
                        z
                );

        return result;
    }

    /*
     * =========================================================
     * PROGRESS
     * =========================================================
     */

    public static float getAssemblyProgress(
            ServerLevel level,
            BlockPos controllerPos
    ) {
        if (!MineBlueprints.current().legacyBase()) {
            var result = validate(level, controllerPos);
            return result.requiredBlocks() == 0 ? 0 : (float) result.correctBlocks() / result.requiredBlocks();
        }

        BlockState controller =
                level.getBlockState(
                        controllerPos
                );

        if (!controller.is(
                CreateCityExpansionCore
                        .MINE_CONTROLLER
                        .get()
        )) {

            return 0.0F;
        }

        Direction facing =
                controller.getValue(
                        BlockStateProperties.HORIZONTAL_FACING
                );

        BlockPos origin =
                getOrigin(
                        controllerPos,
                        facing
                );

        int correct = 0;
        int total = 0;
        MineBlueprints.Layout blueprint = MineBlueprints.current();

        for (int y = 0; y < HEIGHT; y++) {

            for (int x = 0; x < WIDTH; x++) {

                for (int z = 0; z < DEPTH; z++) {

                    if (isServiceSpace(level, origin, facing, x, y, z)) {
                        continue;
                    }

                    total++;

                    BlockPos pos =
                            getWorldPosition(
                                    origin,
                                    facing,
                                    x,
                                    y,
                                    z
                            );

                    BlockState actual = level.getBlockState(pos);
                    if (matchesBlueprintCell(blueprint, new BlockPos(x, y, z), actual, facing)) {

                        correct++;
                    }
                }
            }
        }

        return total == 0
                ? 0.0F
                : (float) correct / total;
    }

    /*
     * =========================================================
     * VALIDATION RESULT
     * =========================================================
     */

    public record ValidationResult(
            boolean assembled,
            String message,
            int correctBlocks,
            int requiredBlocks,
            BlockPos powerPort,
            BlockPos gateway,
            List<BlockPos> incorrectBlocks
    ) {

        public static ValidationResult success(
                int correctBlocks,
                int requiredBlocks,
                BlockPos powerPort,
                BlockPos gateway
        ) {

            return new ValidationResult(
                    true,
                    "Мультиблок собран.",
                    correctBlocks,
                    requiredBlocks,
                    powerPort,
                    gateway,
                    List.of()
            );
        }

        public static ValidationResult failed(
                String message
        ) {

            return new ValidationResult(
                    false,
                    message,
                    0,
                    0,
                    null,
                    null,
                    List.of()
            );
        }

        public static ValidationResult failed(
                String message,
                int correctBlocks,
                int requiredBlocks,
                List<BlockPos> incorrectBlocks
        ) {

            return new ValidationResult(
                    false,
                    message,
                    correctBlocks,
                    requiredBlocks,
                    null,
                    null,
                    List.copyOf(
                            incorrectBlocks
                    )
            );
        }

        public float progress() {

            if (requiredBlocks <= 0) {
                return 0.0F;
            }

            return (float) correctBlocks
                    / requiredBlocks;
        }
    }

    /*
     * =========================================================
     * EXPECTED BLOCK ENUM
     * =========================================================
     */

}
