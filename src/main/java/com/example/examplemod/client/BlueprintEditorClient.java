package com.example.examplemod.client;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.client.screen.BlueprintEditorScreen;
import com.example.examplemod.devtools.BlueprintEditorAccess;
import com.example.examplemod.devtools.BlueprintEditorFiles;
import com.example.examplemod.devtools.BlueprintEditorFiles.Project;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.devtools.BlueprintEditorWorld.Capture;
import com.example.examplemod.devtools.BlueprintEditorWorld.Placement;
import com.example.examplemod.multiblock.BlueprintCatalog.Plan;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID, value = Dist.CLIENT)
public final class BlueprintEditorClient {
    private enum Mode { IDLE, SELECT, PLACE }

    private static Mode mode = Mode.IDLE;
    private static ClientLevel world;
    private static Project project;
    private static BlockPos first;
    private static int selectionHeight;
    private static Tier tier = Tier.I;
    private static Placement placement;
    private record PreviewCell(BlockPos offset, BlockState state) {}
    private static List<PreviewCell> previewCells = List.of();
    private static Direction facing;
    private static boolean held;
    private static boolean busy;

    private BlueprintEditorClient() {}

    public static Project project() {
        return project;
    }

    public static boolean busy() {
        return busy;
    }

    public static void selectProject(Path path, Consumer<Component> feedback, Runnable refresh) {
        submit(player -> {
            Project selected = BlueprintEditorFiles.open(path);
            com.example.examplemod.defense.DefensePlans.override(selected.defenseSources().isEmpty()?null:new com.example.examplemod.defense.DefensePlans(selected.defenseSources()));
            com.example.examplemod.climate.ClimateBlueprints.override(selected.climatePlans());
            MineBlueprints.setLocalOverride(selected.layout());
            com.example.examplemod.crystal.CrystalPlan.override(com.example.examplemod.crystal.CrystalPlan.parse(selected.crystalSource()));
            com.example.examplemod.agro.AgroPlan.override(selected.agroSource()==null?null:new com.example.examplemod.agro.AgroPlan(MineBlueprints.decode(selected.agroSource())));
            com.example.examplemod.livestock.FishPlan.override(selected.fishSource()==null?null:new com.example.examplemod.livestock.FishPlan(MineBlueprints.decode(selected.fishSource())));
            com.example.examplemod.livestock.FishPlan.overrideCoop(selected.coopSource()==null?null:new com.example.examplemod.livestock.FishPlan(MineBlueprints.decode(selected.coopSource())));
            com.example.examplemod.livestock.FishPlan.overrideBarn(selected.barnSource()==null?null:new com.example.examplemod.livestock.FishPlan(MineBlueprints.decode(selected.barnSource())));
            com.example.examplemod.quarry.QuarryPlan.override(selected.quarrySource()==null?null:new com.example.examplemod.quarry.QuarryPlan(MineBlueprints.decode(selected.quarrySource())));
            var domes=new java.util.ArrayList<com.example.examplemod.multiblock.BlueprintCatalog.Plan>();
            for(var entry:selected.sawSource().entrySet())
                domes.add(com.example.examplemod.sawmill.SawmillPlan.from(MineBlueprints.decode(entry.getValue()),entry.getKey()));
            com.example.examplemod.sawmill.SawmillPlan.override(null);
            domes.forEach(com.example.examplemod.sawmill.SawmillPlan::override);
            return selected;
        }, selected -> {
            project = selected;
            refresh.run();
            feedback.accept(label("project_loaded"));
        }, feedback);
    }

    public static void save(Tier selectedTier, Capture capture, Consumer<Component> feedback, Runnable refresh) {
        Project selectedProject = project;
        if (selectedProject == null) {
            feedback.accept(label("choose_first"));
            return;
        }
        submit(player -> BlueprintEditorFiles.replace(selectedProject, selectedTier, capture), updated -> {
            project = updated;
            refresh.run();
            feedback.accept(label("saved", BlueprintEditorFiles.relativeFile(capture.structure(),selectedTier)));
        }, feedback);
    }

    public static void beginPlacement(Plan selectedPlan) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        tier = selectedPlan.tier();
        placement = new Placement(selectedPlan);
        orientPlacement(minecraft.player.getDirection().getOpposite());
        mode = Mode.PLACE;
        minecraft.setScreen(null);
        actionBar(label("place_controls"));
    }

    private static void orientPlacement(Direction orientation) {
        facing = orientation;
        var plan = placement.plan();
        var rotation = MineBlueprints.rotation(facing);
        previewCells = plan.parts().stream().map(part -> new PreviewCell(
                plan.worldPosition(part.position(), BlockPos.ZERO, facing),
                MineBlueprints.rotate(part.state(), rotation))).toList();
    }

    @SubscribeEvent
    public static void use(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!event.isUseItem() || minecraft.player == null || minecraft.screen != null
                || !minecraft.player.getItemInHand(event.getHand()).is(CreateCityExpansionCore.BLUEPRINT_EDITOR.get())) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (held || busy) {
            return;
        }
        held = true;
        if (minecraft.player.isShiftKeyDown()) {
            submit(player -> true, ignored -> {
                mode = mode == Mode.SELECT ? Mode.IDLE : Mode.SELECT;
                first = null;
                selectionHeight = 0;
                placement = null;
                previewCells = List.of();
                actionBar(label(mode == Mode.SELECT ? "select_first" : "selection_cancelled"));
            }, BlueprintEditorClient::actionBar);
        } else if (mode == Mode.SELECT) {
            pickPoint(minecraft);
        } else if (mode == Mode.PLACE) {
            Placement selected = placement;
            Direction orientation = facing;
            submit(player -> {
                var target = selected.target(BlueprintEditorWorld.aimHit(player));
                BlueprintEditorWorld.place(player.serverLevel(), selected.plan(), target, orientation);
                return true;
            }, ignored -> {
                mode = Mode.IDLE;
                placement = null;
                previewCells = List.of();
                actionBar(label("placed", selected.plan().tier().name()));
            }, BlueprintEditorClient::actionBar);
        } else {
            submit(player -> true, ignored -> minecraft.setScreen(new BlueprintEditorScreen(tier, null)),
                    BlueprintEditorClient::actionBar);
        }
    }

    private static void pickPoint(Minecraft minecraft) {
        BlockPos start = first;
        int height = selectionHeight;
        if (start == null) {
            submit(player -> BlueprintEditorWorld.aim(player, false).above(height), point -> {
                first = point;
                selectionHeight = 0;
                actionBar(label("select_second", point.toShortString()));
            }, BlueprintEditorClient::actionBar);
        } else {
            submit(player -> BlueprintEditorWorld.capture(player.serverLevel(), start, BlueprintEditorWorld.aim(player, false).above(height)),
                    capture -> {
                        mode = Mode.IDLE;
                        first = null;
                        selectionHeight = 0;
                        minecraft.setScreen(new BlueprintEditorScreen(tier, capture));
                    }, BlueprintEditorClient::actionBar);
        }
    }

    @SubscribeEvent
    public static void rotate(InputEvent.Key event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (busy || minecraft.screen != null || !holdingEditor(minecraft)) {
            return;
        }
        if (mode == Mode.PLACE && event.getKey() == GLFW.GLFW_KEY_R && event.getAction() == GLFW.GLFW_PRESS) {
            orientPlacement(facing.getClockWise());
        }
        if (mode == Mode.SELECT && (event.getModifiers() & GLFW.GLFW_MOD_SHIFT) != 0
                && (event.getAction() == GLFW.GLFW_PRESS || event.getAction() == GLFW.GLFW_REPEAT)
                && (event.getKey() == GLFW.GLFW_KEY_UP || event.getKey() == GLFW.GLFW_KEY_DOWN)) {
            int step = event.getKey() == GLFW.GLFW_KEY_UP ? 1 : -1;
            int height = minecraft.level == null ? 0 : minecraft.level.getHeight() - 1;
            selectionHeight = Math.clamp(selectionHeight + step, -height, height);
            actionBar(label("selection_height", selectionHeight));
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (world != minecraft.level) {
            world = minecraft.level;
            resetPlacement();
        }
        if (!minecraft.options.keyUse.isDown()) {
            held = false;
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        resetPlacement();
        project = null;
        com.example.examplemod.defense.DefensePlans.override(null);
        com.example.examplemod.climate.ClimateBlueprints.override(null);
        com.example.examplemod.crystal.CrystalPlan.override(null);
        com.example.examplemod.agro.AgroPlan.override(null);
        com.example.examplemod.livestock.FishPlan.override(null);
        com.example.examplemod.livestock.FishPlan.overrideCoop(null);
        com.example.examplemod.livestock.FishPlan.overrideBarn(null);
        com.example.examplemod.quarry.QuarryPlan.override(null);
        com.example.examplemod.sawmill.SawmillPlan.override(null);
        tier = Tier.I;
        world = null;
    }

    private static void resetPlacement() {
        mode = Mode.IDLE;
        first = null;
        selectionHeight = 0;
        placement = null;
        previewCells = List.of();
        busy = false;
        held = false;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || mode == Mode.IDLE
                || !holdingEditor(minecraft)
                || !(minecraft.player.pick(BlueprintEditorWorld.REACH, 1.0F, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || minecraft.level == null) {
            return;
        }
        var camera = event.getCamera().getPosition();
        var buffer = minecraft.renderBuffers().bufferSource();
        var poses = event.getPoseStack();
        AABB bounds;
        List<BlockPos> blocked = new ArrayList<>();
        if (mode == Mode.SELECT) {
            BlockPos end = hit.getBlockPos().above(selectionHeight);
            bounds = box(first == null ? end : first, end);
        } else {
            BlockPos target = placement.target(hit);
            BlockPos min = target;
            BlockPos max = target;
            var layer = BlueprintPlacement.GHOST_LAYER;
            var ghost = BlueprintPlacement.tinted(buffer.getBuffer(layer), 220, 243, 255, 100);
            for (var cell : previewCells) {
                BlockPos pos = target.offset(cell.offset());
                min = new BlockPos(Math.min(min.getX(), pos.getX()), Math.min(min.getY(), pos.getY()), Math.min(min.getZ(), pos.getZ()));
                max = new BlockPos(Math.max(max.getX(), pos.getX()), Math.max(max.getY(), pos.getY()), Math.max(max.getZ(), pos.getZ()));
                if (minecraft.level.isOutsideBuildHeight(pos) || !minecraft.level.getWorldBorder().isWithinBounds(pos)
                        || !minecraft.level.hasChunkAt(pos) || !BlueprintEditorWorld.canPlace(cell.state(), minecraft.level.getBlockState(pos))) {
                    blocked.add(pos);
                }
                if (!cell.state().isAir()) {
                    poses.pushPose();
                    try {
                        poses.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
                        minecraft.getBlockRenderer().renderSingleBlock(cell.state(), poses, ghost, LightTexture.FULL_BRIGHT,
                                OverlayTexture.NO_OVERLAY);
                    } finally {
                        poses.popPose();
                    }
                }
            }
            buffer.endBatch(layer);
            if (!blocked.isEmpty()) {
                var fill = buffer.getBuffer(RenderType.debugFilledBox());
                for (var pos : blocked) {
                    var box = new AABB(pos).inflate(.006).move(-camera.x, -camera.y, -camera.z);
                    LevelRenderer.addChainedFilledBoxVertices(poses, fill, box.minX, box.minY, box.minZ,
                            box.maxX, box.maxY, box.maxZ, 1f, .04f, .04f, .48f);
                }
                buffer.endBatch(RenderType.debugFilledBox());
            }
            bounds = box(min, max);
        }
        var lines = buffer.getBuffer(RenderType.lines());
        LevelRenderer.renderLineBox(event.getPoseStack(), lines, bounds.move(-camera.x, -camera.y, -camera.z),
                blocked.isEmpty() ? 0.35f : 1f, blocked.isEmpty() ? 0.85f : 0.3f, 0.35f, 1f);
        for (BlockPos pos : blocked) {
            LevelRenderer.renderLineBox(event.getPoseStack(), lines, new AABB(pos).inflate(.009).move(-camera.x, -camera.y, -camera.z),
                    1f, 0.25f, 0.25f, 0.9f);
        }
        buffer.endBatch(RenderType.lines());
    }

    private static AABB box(BlockPos a, BlockPos b) {
        return new AABB(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1);
    }

    private static boolean holdingEditor(Minecraft minecraft) {
        return minecraft.player != null && (minecraft.player.getMainHandItem().is(CreateCityExpansionCore.BLUEPRINT_EDITOR.get())
                || minecraft.player.getOffhandItem().is(CreateCityExpansionCore.BLUEPRINT_EDITOR.get()));
    }

    @FunctionalInterface
    private interface ServerAction<T> {
        T run(ServerPlayer player) throws Exception;
    }

    private static <T> void submit(ServerAction<T> action, Consumer<T> done, Consumer<Component> failure) {
        Minecraft minecraft = Minecraft.getInstance();
        var server = minecraft.getSingleplayerServer();
        ClientLevel activeWorld = minecraft.level;
        if (busy) {
            return;
        }
        if (server == null || minecraft.player == null || activeWorld == null) {
            failure.accept(label("access_denied"));
            return;
        }
        var id = minecraft.player.getUUID();
        busy = true;
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (!BlueprintEditorAccess.canUse(player) || !player.serverLevel().dimension().equals(activeWorld.dimension())) {
                finish(minecraft, activeWorld, () -> failure.accept(label("access_denied")));
                return;
            }
            try {
                T result = action.run(player);
                finish(minecraft, activeWorld, () -> done.accept(result));
            } catch (Exception exception) {
                String reason = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
                finish(minecraft, activeWorld, () -> failure.accept(label("error", reason)));
            }
        });
    }

    private static void finish(Minecraft minecraft, ClientLevel activeWorld, Runnable action) {
        minecraft.execute(() -> {
            if (minecraft.level == activeWorld) {
                busy = false;
                action.run();
            }
        });
    }

    private static void actionBar(Component component) {
        var player = Minecraft.getInstance().player;
        if (player != null) {
            player.displayClientMessage(component, true);
        }
    }

    public static Component label(String suffix, Object... args) {
        return Component.translatable(BlueprintEditorAccess.MESSAGE + suffix, args);
    }
}
