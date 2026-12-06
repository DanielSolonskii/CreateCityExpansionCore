package com.example.examplemod.cutscene;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.client.cutscene.CutsceneClientPackets;
import com.google.common.hash.Hashing;
import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.Util;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

@EventBusSubscriber(modid = CreateCityExpansionCore.MODID)
public final class CutsceneNetwork {
    public static final int CATALOG_MAX_ROWS = 12;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final StreamCodec<ByteBuf, String> ID = ByteBufCodecs.stringUtf8(64);
    private static final StreamCodec<ByteBuf, String> REVISION = ByteBufCodecs.stringUtf8(64);
    private static final StreamCodec<ByteBuf, String> JSON = ByteBufCodecs
            .byteArray(CutsceneJson.MAX_JSON_BYTES)
            .map(bytes -> new String(bytes, StandardCharsets.UTF_8), value -> value.getBytes(StandardCharsets.UTF_8));
    private static final Map<ServerPlayer, Long> NEXT_REPLAY = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> NEXT_CATALOG = new WeakHashMap<>();

    private CutsceneNetwork() {
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("cutscene-1").optional();
        registrar.playToServer(SaveRequest.TYPE, SaveRequest.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) {
                handleSave(player, packet);
            }
        });
        registrar.playToClient(Editor.TYPE, Editor.CODEC, (packet, context) -> CutsceneClientPackets.open(packet));
        registrar.playToClient(SaveResult.TYPE, SaveResult.CODEC, (packet, context) -> CutsceneClientPackets.saved(packet));
        registrar.playToClient(Play.TYPE, Play.CODEC, (packet, context) -> CutsceneClientPackets.play(packet, context.connection()));
        registrar.playToClient(Stop.TYPE, Stop.CODEC, (packet, context) -> CutsceneClientPackets.stop());
        var catalog = event.registrar("cutscene-catalog-1").optional();
        catalog.playToServer(CatalogRequest.TYPE, CatalogRequest.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                    && player.connection.hasChannel(CatalogResult.TYPE)) {
                handleCatalog(player, packet);
            }
        });
        catalog.playToServer(ReplayRequest.TYPE, ReplayRequest.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player && !(player instanceof FakePlayer)
                    && player.connection.hasChannel(ReplayResult.TYPE)) {
                replayPublished(player, packet);
            }
        });
        catalog.playToClient(CatalogResult.TYPE, CatalogResult.CODEC, (packet, context) -> CutsceneClientPackets.catalog(packet));
        catalog.playToClient(ReplayResult.TYPE, ReplayResult.CODEC, (packet, context) -> CutsceneClientPackets.replay(packet));
    }

    private static void handleCatalog(ServerPlayer player, CatalogRequest request) {
        boolean admin = request.admin();
        if ((admin || !request.sceneId().isEmpty()) && !player.hasPermissions(2)) {
            PacketDistributor.sendToPlayer(player, new CatalogResult(request.requestId(), 0, 0, List.of(), "denied"));
            return;
        }
        long now = Util.getMillis();
        if (!admin && now < NEXT_CATALOG.getOrDefault(player, 0L)) {
            PacketDistributor.sendToPlayer(player, new CatalogResult(request.requestId(), 0, 0, List.of(), "wait"));
            return;
        }
        if (!admin) NEXT_CATALOG.put(player, now + 250);
        var server = player.serverLevel().getServer();
        var publication = CutscenePublication.get(server);
        String status = "";
        if (admin && !request.sceneId().isEmpty()) {
            try {
                publication.setReady(server, request.sceneId(), request.ready());
            } catch (IOException | IllegalArgumentException e) {
                LOGGER.debug("Could not change publication of cutscene {}", request.sceneId(), e);
                status = "publish_error";
            }
        }
        try {
            var entries = publication.catalog(server, admin);
            int rows = Math.clamp(request.rows(), 1, CATALOG_MAX_ROWS);
            int pages = Math.ceilDiv(entries.size(), rows);
            int page = Math.clamp(request.page(), 0, Math.max(0, pages - 1));
            int start = page * rows;
            PacketDistributor.sendToPlayer(player, new CatalogResult(request.requestId(), page, pages,
                    entries.subList(start, Math.min(start + rows, entries.size())), status));
        } catch (IOException e) {
            LOGGER.warn("Could not list cutscenes", e);
            PacketDistributor.sendToPlayer(player, new CatalogResult(request.requestId(), 0, 0, List.of(), "error"));
        }
    }

    private static void replayPublished(ServerPlayer player, ReplayRequest request) {
        int requestId = request.requestId();
        long now = Util.getMillis();
        if (now < NEXT_REPLAY.getOrDefault(player, 0L)) {
            sendReplayResult(player, requestId, "wait");
            return;
        }
        NEXT_REPLAY.put(player, now + 2_000);
        var server = player.serverLevel().getServer();
        try {
            String json = CutscenePublication.get(server).publishedJson(server, request.sceneId());
            if (json == null) {
                sendReplayResult(player, requestId, "missing");
                return;
            }
            Cutscene scene = CutsceneJson.decode(json);
            if (!player.isAlive() || !player.level().dimension().location().equals(scene.dimension())) {
                sendReplayResult(player, requestId, "location");
                return;
            }
            CutsceneChunks.authorize(player, json);
            PacketDistributor.sendToPlayer(player, new ReplayResult(requestId, "", json));
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.debug("Could not replay published cutscene {}", request.sceneId(), e);
            sendReplayResult(player, requestId, "error");
        }
    }

    private static void sendReplayResult(ServerPlayer player, int requestId, String status) {
        PacketDistributor.sendToPlayer(player, new ReplayResult(requestId, status, ""));
    }

    public static void save(String id, Cutscene scene, String revision) {
        if (!CutsceneClientPackets.canSave()) {
            throw new IllegalArgumentException("Сервер не поддерживает сохранение кат-сцен.");
        }
        PacketDistributor.sendToServer(new SaveRequest(id, revision, CutsceneJson.encode(scene)));
    }

    static boolean canEdit(ServerPlayer player) {
        return player.connection.hasChannel(Editor.TYPE) && player.connection.hasChannel(SaveResult.TYPE)
                && player.connection.hasChannel(SaveRequest.TYPE);
    }

    static void open(ServerPlayer player, String id, Cutscene scene) {
        boolean exists = scene != null;
        Cutscene draft = exists ? scene : new Cutscene(Cutscene.CURRENT_VERSION, player.level().dimension().location(),
                200, List.of(), List.of(), List.of());
        String json = CutsceneJson.encode(draft);
        PacketDistributor.sendToPlayer(player, new Editor(id, exists, exists ? revision(json) : "", json));
    }

    static boolean canPlay(ServerPlayer player) {
        return player.connection.hasChannel(Play.TYPE) && player.connection.hasChannel(Stop.TYPE);
    }

    static void play(ServerPlayer player, String json, boolean intro) {
        CutsceneChunks.authorize(player, json);
        PacketDistributor.sendToPlayer(player, new Play(json, intro));
    }

    static void stop(ServerPlayer player) {
        CutsceneChunks.stop(player);
        PacketDistributor.sendToPlayer(player, new Stop());
    }

    static void requireContent(Cutscene scene) {
        if (scene.camera().isEmpty() && scene.sounds().isEmpty() && scene.texts().isEmpty()) {
            throw new IllegalArgumentException("Добавьте хотя бы одну точку камеры, звук или текст.");
        }
    }

    private static void handleSave(ServerPlayer player, SaveRequest request) {
        if (!player.connection.hasChannel(SaveResult.TYPE)) {
            return;
        }
        if (!player.hasPermissions(2)) {
            sendSaveResult(player, request.id(), false, "Для сохранения нужны права оператора уровня 2.", "");
            return;
        }

        try {
            var server = player.serverLevel().getServer();
            Cutscene scene = CutsceneJson.decode(request.json());
            requireContent(scene);
            if (server.levelKeys().stream().noneMatch(level -> level.location().equals(scene.dimension()))) {
                throw new IllegalArgumentException("Измерение сцены отсутствует на сервере.");
            }
            Cutscene stored = CutsceneStore.load(server, request.id());
            String currentRevision = stored == null ? "" : revision(CutsceneJson.encode(stored));
            if (!currentRevision.equals(request.revision())) {
                sendSaveResult(player, request.id(), false,
                        "Сцена изменилась на сервере. Скопируйте черновик в JSON и откройте сцену заново.", "");
                return;
            }
            String savedRevision = revision(CutsceneJson.encode(scene));
            CutsceneStore.save(server, request.id(), scene);
            if (!savedRevision.equals(currentRevision)) {
                CutscenePublication.get(server).setReady(server, request.id(), false);
            }
            sendSaveResult(player, request.id(), true, "Сцена сохранена на сервере.", savedRevision);
        } catch (IllegalArgumentException e) {
            sendSaveResult(player, request.id(), false, e.getMessage(), "");
        } catch (IOException e) {
            LOGGER.warn("Could not save cutscene {}", request.id(), e);
            sendSaveResult(player, request.id(), false, "Сервер не смог записать JSON сцены. Подробности в журнале.", "");
        }
    }

    private static void sendSaveResult(ServerPlayer player, String id, boolean success, String message, String revision) {
        String feedback = message == null ? "Ошибка сохранения сцены." : message;
        if (feedback.length() > 512) {
            feedback = feedback.substring(0, 512);
        }
        PacketDistributor.sendToPlayer(player, new SaveResult(id, success, feedback, revision));
    }

    static String revision(String json) {
        return Hashing.sha256().hashString(json, StandardCharsets.UTF_8).toString();
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(CreateCityExpansionCore.MODID, path));
    }

    public record SaveRequest(String id, String revision, String json) implements CustomPacketPayload {
        public static final Type<SaveRequest> TYPE = CutsceneNetwork.type("cutscene_save");
        private static final StreamCodec<RegistryFriendlyByteBuf, SaveRequest> CODEC = StreamCodec.composite(
                ID, SaveRequest::id, REVISION, SaveRequest::revision, JSON, SaveRequest::json, SaveRequest::new);

        @Override
        public Type<SaveRequest> type() {
            return TYPE;
        }
    }

    public record Editor(String id, boolean exists, String revision, String json) implements CustomPacketPayload {
        private static final Type<Editor> TYPE = CutsceneNetwork.type("cutscene_editor");
        private static final StreamCodec<RegistryFriendlyByteBuf, Editor> CODEC = StreamCodec.composite(
                ID, Editor::id, ByteBufCodecs.BOOL, Editor::exists,
                REVISION, Editor::revision, JSON, Editor::json, Editor::new);

        @Override
        public Type<Editor> type() {
            return TYPE;
        }
    }

    public record SaveResult(String id, boolean success, String message, String revision) implements CustomPacketPayload {
        private static final Type<SaveResult> TYPE = CutsceneNetwork.type("cutscene_save_result");
        private static final StreamCodec<RegistryFriendlyByteBuf, SaveResult> CODEC = StreamCodec.composite(
                ID, SaveResult::id, ByteBufCodecs.BOOL, SaveResult::success,
                ByteBufCodecs.stringUtf8(512), SaveResult::message, REVISION, SaveResult::revision, SaveResult::new);

        @Override
        public Type<SaveResult> type() {
            return TYPE;
        }
    }

    public record Play(String json, boolean intro) implements CustomPacketPayload {
        private static final Type<Play> TYPE = CutsceneNetwork.type("cutscene_play");
        private static final StreamCodec<RegistryFriendlyByteBuf, Play> CODEC = StreamCodec.composite(
                JSON, Play::json, ByteBufCodecs.BOOL, Play::intro, Play::new);

        @Override
        public Type<Play> type() {
            return TYPE;
        }
    }

    public record Stop() implements CustomPacketPayload {
        private static final Type<Stop> TYPE = CutsceneNetwork.type("cutscene_stop");
        private static final StreamCodec<RegistryFriendlyByteBuf, Stop> CODEC = StreamCodec.unit(new Stop());

        @Override
        public Type<Stop> type() {
            return TYPE;
        }
    }

    public record CatalogEntry(String id, boolean ready) {
        private static final StreamCodec<ByteBuf, CatalogEntry> CODEC =
                StreamCodec.composite(ID, CatalogEntry::id, ByteBufCodecs.BOOL, CatalogEntry::ready, CatalogEntry::new);
    }

    public record CatalogRequest(int requestId, boolean admin, int page, int rows, String sceneId, boolean ready)
            implements CustomPacketPayload {
        public static final Type<CatalogRequest> TYPE = CutsceneNetwork.type("cutscene_catalog_request");
        private static final StreamCodec<RegistryFriendlyByteBuf, CatalogRequest> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, CatalogRequest::requestId, ByteBufCodecs.BOOL, CatalogRequest::admin,
                ByteBufCodecs.VAR_INT, CatalogRequest::page, ByteBufCodecs.VAR_INT, CatalogRequest::rows,
                ID, CatalogRequest::sceneId, ByteBufCodecs.BOOL, CatalogRequest::ready, CatalogRequest::new);

        @Override
        public Type<CatalogRequest> type() {
            return TYPE;
        }
    }

    public record CatalogResult(int requestId, int page, int pages, List<CatalogEntry> entries, String status)
            implements CustomPacketPayload {
        private static final Type<CatalogResult> TYPE = CutsceneNetwork.type("cutscene_catalog_result");
        private static final StreamCodec<RegistryFriendlyByteBuf, CatalogResult> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, CatalogResult::requestId, ByteBufCodecs.VAR_INT, CatalogResult::page,
                ByteBufCodecs.VAR_INT, CatalogResult::pages, CatalogEntry.CODEC.apply(ByteBufCodecs.list(CATALOG_MAX_ROWS)),
                CatalogResult::entries, ID, CatalogResult::status, CatalogResult::new);

        @Override
        public Type<CatalogResult> type() {
            return TYPE;
        }
    }

    public record ReplayRequest(int requestId, String sceneId) implements CustomPacketPayload {
        public static final Type<ReplayRequest> TYPE = CutsceneNetwork.type("cutscene_replay_request");
        private static final StreamCodec<RegistryFriendlyByteBuf, ReplayRequest> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ReplayRequest::requestId, ID, ReplayRequest::sceneId, ReplayRequest::new);

        @Override
        public Type<ReplayRequest> type() {
            return TYPE;
        }
    }

    public record ReplayResult(int requestId, String status, String json) implements CustomPacketPayload {
        private static final Type<ReplayResult> TYPE = CutsceneNetwork.type("cutscene_catalog_replay_result");
        private static final StreamCodec<RegistryFriendlyByteBuf, ReplayResult> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ReplayResult::requestId, ID, ReplayResult::status,
                JSON, ReplayResult::json, ReplayResult::new);

        @Override
        public Type<ReplayResult> type() {
            return TYPE;
        }
    }
}
