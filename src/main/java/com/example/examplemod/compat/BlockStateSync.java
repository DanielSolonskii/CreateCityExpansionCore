package com.example.examplemod.compat;

import com.mojang.logging.LogUtils;
import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.IdMapper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.configuration.ICustomConfigurationTask;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;

/** Compare the actual vanilla wire IDs after NeoForge's frozen registry sync, before play. */
@EventBusSubscriber(modid = "createcityexpansioncore")
public final class BlockStateSync implements ICustomConfigurationTask {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "block_states");
    private static final ConfigurationTask.Type TASK = new ConfigurationTask.Type(ID);

    record Range(ResourceLocation block, int count) {
        static final StreamCodec<ByteBuf, Range> CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, Range::block, ByteBufCodecs.VAR_INT, Range::count, Range::new);
    }

    record Table(List<Range> ranges, String digest) implements CustomPacketPayload {
        static final Type<Table> TYPE = new Type<>(ID);
        static final StreamCodec<ByteBuf, Table> CODEC = StreamCodec.composite(
                Range.CODEC.apply(ByteBufCodecs.list(32768)), Table::ranges,
                ByteBufCodecs.stringUtf8(64), Table::digest, Table::new);
        public Type<Table> type() { return TYPE; }
    }

    record Ready() implements CustomPacketPayload {
        static final Type<Ready> TYPE = new Type<>(ID.withSuffix("_ready"));
        public Type<Ready> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").configurationToClient(Table.TYPE, Table.CODEC, BlockStateSync::receive)
                .configurationToServer(Ready.TYPE, StreamCodec.unit(new Ready()),
                        (ready, context) -> context.finishCurrentTask(TASK));
    }

    @SubscribeEvent
    public static void configure(RegisterConfigurationTasksEvent event) {
        event.register(new BlockStateSync());
    }

    public ConfigurationTask.Type type() { return TASK; }

    private static volatile Table serverTable;

    @SubscribeEvent
    public static void started(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        serverTable = snapshot(Block.BLOCK_STATE_REGISTRY);
        LOG.info("CCEC server block states: {} entries, sha256={}", Block.BLOCK_STATE_REGISTRY.size(), serverTable.digest());
    }

    @SubscribeEvent
    public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        serverTable = null;
    }

    public void run(Consumer<CustomPacketPayload> sender) {
        var table = serverTable;
        sender.accept(table != null ? table : snapshot(Block.BLOCK_STATE_REGISTRY));
    }

    static Table snapshot(IdMapper<BlockState> ids) {
        var ranges = new ArrayList<Range>();
        for (int i = 0; i < ids.size();) {
            Block block = ids.byId(i).getBlock();
            int start = i++;
            while (i < ids.size() && ids.byId(i).getBlock() == block) i++;
            ranges.add(new Range(BuiltInRegistries.BLOCK.getKey(block), i - start));
        }
        return new Table(List.copyOf(ranges), digest(ids));
    }

    private static String digest(Iterable<BlockState> states) {
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            for (var state : states) {
                hash.update(state.toString().getBytes(StandardCharsets.UTF_8));
                hash.update((byte) 0);
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static void receive(Table table, IPayloadContext context) {
        try {
            boolean repaired = reconcile(Block.BLOCK_STATE_REGISTRY, table);
            LOG.info("CCEC block states: {} entries, sha256={}, reordered={}",
                    Block.BLOCK_STATE_REGISTRY.size(), table.digest(), repaired);
            context.reply(new Ready());
        } catch (IllegalStateException mismatch) {
            LOG.error("CCEC block state mismatch: {}", mismatch.getMessage());
            context.disconnect(Component.literal("CCEC: различаются состояния блоков (" + mismatch.getMessage()
                    + "). Восстановите сборку в лаунчере."));
        }
    }

    static boolean reconcile(IdMapper<BlockState> ids, Table table) {
        if (digest(ids).equals(table.digest())) return false;
        // Never install a partial mapping or invent a state for an unknown wire ID.
        var ordered = new ArrayList<BlockState>(ids.size());
        var seen = Collections.newSetFromMap(new IdentityHashMap<Block, Boolean>());
        for (Range range : table.ranges()) {
            var block = BuiltInRegistries.BLOCK.getOptional(range.block()).orElse(null);
            if (block == null || !seen.add(block))
                throw new IllegalStateException("ID " + ordered.size() + ": " + range.block());
            var states = block.getStateDefinition().getPossibleStates();
            if (states.size() != range.count())
                throw new IllegalStateException(range.block() + ": server=" + range.count() + ", client=" + states.size());
            ordered.addAll(states);
        }
        if (ordered.size() < ids.size() || ids.byId(ids.size()) != null ||
                !seen.containsAll(idsToBlocks(ids)) || !digest(ordered).equals(table.digest()))
            throw new IllegalStateException("server=" + ordered.size() + ", client=" + ids.size() + ", SHA-256 mismatch");
        for (int i = 0; i < ordered.size(); i++) ids.addMapping(ordered.get(i), i);
        return true;
    }

    private static java.util.Set<Block> idsToBlocks(IdMapper<BlockState> ids) {
        var blocks = Collections.newSetFromMap(new IdentityHashMap<Block, Boolean>());
        for (var state : ids) blocks.add(state.getBlock());
        return blocks;
    }
}
