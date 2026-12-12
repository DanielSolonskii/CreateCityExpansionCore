package com.example.examplemod.noticeboard;

import static com.example.examplemod.noticeboard.NoticeBoardLayout.CHARS;
import static com.example.examplemod.noticeboard.NoticeBoardLayout.LINES;
import static com.example.examplemod.noticeboard.NoticeBoardLayout.SIDE;

import com.example.examplemod.city.CityProtectionManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class NoticeBoardEntity extends BlockEntity {
    // Each panel keeps its own part of the text. Placing or removing a neighbour never rewrites it.
    private final String[] text = new String[LINES];
    private final UUID[] authors = new UUID[LINES];
    private final long[] revisions = new long[LINES];
    private UUID panelId = UUID.randomUUID();
    private Snapshot cached;
    private long cachedTick = Long.MIN_VALUE;

    NoticeBoardEntity(BlockPos pos, BlockState state) {
        super(NoticeBoards.ENTITY.get(), pos, state);
        java.util.Arrays.fill(text, "");
    }

    int occupiedRows() {
        int mask = 0;
        for (int i = 0; i < LINES; i++) {
            if (!text[i].isEmpty()) mask |= 1 << i;
        }
        return mask;
    }

    record Snapshot(NoticeBoardLayout layout, List<List<NoticeBoardEntity>> panels, long stamp) {
        String text(int line) {
            StringBuilder result = new StringBuilder();
            for (var panel : panels.get(line / LINES)) result.append(panel.text[line % LINES]);
            return result.toString();
        }

        long revision(int line) {
            long version = 0;
            for (var panel : panels.get(line / LINES)) version = 31 * version + panel.revisions[line % LINES];
            return version;
        }

        boolean canEdit(Player player, int line) {
            if (player.hasPermissions(2)) return true;
            for (var panel : panels.get(line / LINES)) {
                UUID author = panel.authors[line % LINES];
                if (author != null && !author.equals(player.getUUID())) return false;
            }
            return true;
        }
    }

    Snapshot snapshot() {
        if (level == null || isRemoved()) return null;
        long tick = level.getGameTime();
        if (level.isClientSide && cachedTick == tick) return cached;
        var facing = getBlockState().getValue(NoticeBoard.FACING);
        var layout = NoticeBoardLayout.scan(level, worldPosition, facing);
        if (layout == null) return null;
        List<List<NoticeBoardEntity>> panels = new ArrayList<>();
        long stamp = facing.get3DDataValue();
        for (var strip : layout.strips()) {
            List<NoticeBoardEntity> row = new ArrayList<>();
            for (BlockPos pos : strip) {
                if (!(level.getBlockEntity(pos) instanceof NoticeBoardEntity panel)) return null;
                row.add(panel);
                stamp = 31 * stamp + pos.asLong();
                stamp = 31 * stamp + panel.panelId.getMostSignificantBits();
                stamp = 31 * stamp + panel.panelId.getLeastSignificantBits();
            }
            panels.add(row);
        }
        Snapshot snapshot = new Snapshot(layout, panels, stamp);
        if (level.isClientSide) {
            for (var strip : panels) {
                for (var panel : strip) {
                    panel.cached = snapshot;
                    panel.cachedTick = tick;
                }
            }
        }
        return snapshot;
    }

    private void update() {
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("Panel", panelId);
        tag.putLongArray("Revisions", revisions.clone());
        for (int i = 0; i < LINES; i++) {
            if (text[i].isEmpty()) continue;
            tag.putString("Line" + i, text[i]);
            tag.putUUID("Author" + i, authors[i]);
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("Panel")) panelId = tag.getUUID("Panel");
        var stored = tag.getLongArray("Revisions");
        if (stored.length == LINES) System.arraycopy(stored, 0, revisions, 0, LINES);
        for (int i = 0; i < LINES; i++) {
            String value = tag.getString("Line" + i);
            text[i] = tag.hasUUID("Author" + i) && NoticeBoardLayout.valid(value, CHARS) ? value : "";
            authors[i] = text[i].isEmpty() ? null : tag.getUUID("Author" + i);
        }
        cachedTick = Long.MIN_VALUE;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    record Edit(int line, long revision, String value) {}

    record Save(BlockPos origin, long stamp, List<Edit> edits) implements CustomPacketPayload {
        static final Type<Save> TYPE = new Type<>(NoticeBoards.ID.withSuffix("_save"));
        static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeBlockPos(msg.origin);
                    buf.writeLong(msg.stamp);
                    buf.writeCollection(msg.edits, (out, edit) -> {
                        out.writeVarInt(edit.line);
                        out.writeLong(edit.revision);
                        out.writeUtf(edit.value, SIDE * CHARS);
                    });
                },
                buf -> new Save(buf.readBlockPos(), buf.readLong(),
                        buf.readCollection(FriendlyByteBuf.limitValue(ArrayList::new, SIDE * SIDE * LINES),
                                in -> new Edit(in.readVarInt(), in.readLong(), in.readUtf(SIDE * CHARS)))));

        @Override public Type<Save> type() {
            return TYPE;
        }

        private Snapshot validate(ServerPlayer player) {
            ServerLevel level = player.serverLevel();
            if (edits.isEmpty() || !player.isAlive() || player.isSpectator() || !player.mayBuild()
                    || !player.canInteractWithBlock(origin, 1) || !level.hasChunkAt(origin)
                    || !(level.getBlockEntity(origin) instanceof NoticeBoardEntity board)
                    || !permitted(player, origin)) return null;
            Snapshot current = board.snapshot();
            if (current == null || current.stamp != stamp) {
                player.displayClientMessage(Component.translatable("notice_board.stale"), true);
                return null;
            }
            Set<Integer> lines = new HashSet<>();
            Set<BlockPos> checked = new HashSet<>();
            for (Edit edit : edits) {
                if (edit.line < 0 || edit.line >= current.layout.lineCount() || !lines.add(edit.line)
                        || !NoticeBoardLayout.valid(edit.value, current.layout.capacity(edit.line))) return null;
                if (edit.revision != current.revision(edit.line)) {
                    player.displayClientMessage(Component.translatable("notice_board.stale"), true);
                    return null;
                }
                if (!current.canEdit(player, edit.line)) {
                    player.displayClientMessage(Component.translatable("notice_board.denied"), true);
                    return null;
                }
                for (BlockPos pos : current.layout.strips().get(edit.line / LINES)) {
                    if (checked.add(pos) && !permitted(player, pos)) return null;
                }
            }
            return current;
        }

        private static boolean permitted(ServerPlayer player, BlockPos pos) {
            ServerLevel level = player.serverLevel();
            if (level.mayInteract(player, pos) && CityProtectionManager.canInteract(level, player, pos)) return true;
            player.displayClientMessage(Component.translatable("notice_board.denied"), true);
            return false;
        }

        void handle(ServerPlayer player) {
            if (validate(player) == null) return;
            ServerLevel level = player.serverLevel();
            player.getTextFilter().processMessageBundle(edits.stream().map(Edit::value).toList())
                    .whenCompleteAsync((filtered, error) -> {
                        if (!player.connection.isAcceptingMessages() || player.serverLevel() != level) return;
                        if (error != null || filtered.size() != edits.size()
                                || filtered.stream().anyMatch(FilteredText::isFiltered)) {
                            player.displayClientMessage(Component.translatable("notice_board.denied"), true);
                            return;
                        }
                        // Permissions, composition and revisions may have changed while filtering.
                        Snapshot current = validate(player);
                        if (current != null) apply(current, player.getUUID());
                    }, level.getServer());
        }

        private void apply(Snapshot current, UUID author) {
            Set<NoticeBoardEntity> changed = new HashSet<>();
            for (Edit edit : edits) {
                var strip = current.panels.get(edit.line / LINES);
                int row = edit.line % LINES;
                String value = edit.value.strip();
                for (int x = 0; x < strip.size(); x++) {
                    var panel = strip.get(x);
                    String part = NoticeBoardLayout.fragment(value, x);
                    if (panel.text[row].equals(part) && (part.isEmpty() || author.equals(panel.authors[row]))) continue;
                    panel.text[row] = part;
                    panel.authors[row] = part.isEmpty() ? null : author;
                    panel.revisions[row]++;
                    changed.add(panel);
                }
            }
            changed.forEach(NoticeBoardEntity::update);
        }
    }

    static void registerPackets(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Save.TYPE, Save.CODEC, (msg, ctx) -> msg.handle((ServerPlayer)ctx.player()));
    }
}
