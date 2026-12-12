package com.example.examplemod.presentation;

import com.example.examplemod.city.CityProtectionManager;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class PresentationDisplay extends BlockEntity {
    private UUID identity = UUID.randomUUID();
    private UUID revision = UUID.randomUUID();
    private PresentationDeck deck;

    PresentationDisplay(BlockPos pos, BlockState state) {
        super(CityDisplays.DISPLAY.get(), pos, state);
        deck = PresentationDeck.initial(isPoster());
    }

    boolean isPoster() {
        return getBlockState().is(CityDisplays.POSTER.get());
    }

    UUID identity() { return identity; }
    UUID revision() { return revision; }
    PresentationDeck deck() { return deck; }

    boolean canControl(ServerPlayer player) {
        var server = player.serverLevel();
        return !player.isSpectator() && player.mayBuild() && server == level
                && server.mayInteract(player, worldPosition)
                && CityProtectionManager.canInteract(server, player, worldPosition)
                && CityProtectionManager.canModify(server, player, worldPosition);
    }

    void advance(ServerPlayer player) {
        if (isPoster() || !canControl(player)) {
            player.displayClientMessage(Component.translatable("presentation.denied"), true);
            return;
        }
        apply(deck.step(player.isShiftKeyDown()));
        player.serverLevel().playSound(null, worldPosition, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.6f, 1.0f);
        player.displayClientMessage(Component.translatable("presentation.position", deck.current() + 1,
                deck.slides().size(), deck.slide().title()), true);
    }

    private void apply(PresentationDeck next) {
        deck = next;
        revision = UUID.randomUUID();
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("Display", identity);
        tag.putUUID("Revision", revision);
        deck.save(tag);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("Display")) identity = tag.getUUID("Display");
        if (tag.hasUUID("Revision")) revision = tag.getUUID("Revision");
        deck = PresentationDeck.load(tag, isPoster());
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    record Save(BlockPos clicked, UUID revision, List<String> slides, int current) implements CustomPacketPayload {
        static final Type<Save> TYPE = new Type<>(CityDisplays.id("presentation_save"));
        static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.of(
                (buffer, save) -> save.encode(buffer), Save::decode);

        @Override
        public Type<Save> type() { return TYPE; }

        private void encode(RegistryFriendlyByteBuf buffer) {
            buffer.writeBlockPos(clicked);
            buffer.writeUUID(revision);
            buffer.writeVarInt(current);
            buffer.writeVarInt(slides.size());
            for (String id : slides) buffer.writeUtf(id, PresentationDeck.MAX_ID_LENGTH);
        }

        private static Save decode(RegistryFriendlyByteBuf buffer) {
            BlockPos pos = buffer.readBlockPos();
            UUID revision = buffer.readUUID();
            int current = buffer.readVarInt();
            int size = buffer.readVarInt();
            if (size < 0 || size > PresentationDeck.MAX_SLIDES) throw new DecoderException("Invalid slide count");
            var ids = new ArrayList<String>(size);
            for (int i = 0; i < size; i++) ids.add(buffer.readUtf(PresentationDeck.MAX_ID_LENGTH));
            return new Save(pos, revision, ids, current);
        }

        private void handle(ServerPlayer player) {
            var level = player.serverLevel();
            if (!player.canInteractWithBlock(clicked, 1)) return;
            var display = DisplayPanelBlock.find(level, clicked);
            if (display == null || !display.revision.equals(revision)) {
                player.displayClientMessage(Component.translatable("presentation.stale"), true);
                return;
            }
            if (!display.canControl(player) || !level.mayInteract(player, clicked)
                    || !CityProtectionManager.canInteract(level, player, clicked)) {
                player.displayClientMessage(Component.translatable("presentation.denied"), true);
                return;
            }
            PresentationDeck next = PresentationDeck.fromEditor(display.isPoster(), slides, current);
            if (next != null) display.apply(next);
        }
    }

    static void registerPackets(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Save.TYPE, Save.CODEC,
                (save, context) -> save.handle((ServerPlayer) context.player()));
    }
}
