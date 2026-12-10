package com.example.examplemod.agro;

import com.example.examplemod.city.CityProtectionManager;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.UUID;

final class ChalkDrawing extends BlockEntity {
    static final int SIDE=16, SIZE=SIDE*SIDE;
    private byte[] ink=new byte[SIZE];
    private UUID version=UUID.randomUUID();
    private boolean initialized;

    ChalkDrawing(BlockPos pos,BlockState state) { super(Agro.DRAWING.get(),pos,state); }
    UUID version() { return version; }
    byte[] copy() { return ink.clone(); }
    byte at(int x,int y) { return ink[y*SIDE+x]; }
    static int color(int index) { return DyeColor.byId(index-1).getTextureDiffuseColor() | 0xff000000; }

    private static boolean valid(byte[] data) {
        if (data.length!=SIZE) return false;
        for (byte b:data) if (b<0 || b>16) return false;
        return true;
    }

    void initialize(int symbol) {
        if (initialized) return;
        byte[] pixels=new byte[SIZE];
        String[] pattern=symbol==3 ? new String[]{
            ".........gggg.","..GGG...ggggg.","..GGGG.ggggg..","...GGGggggg...",
            "....GGggg.....","......g.......","......g.......","......g.......",
            "......g.......",".....gg.......","..yyyyyyyyyy.."} : new String[]{
            "......x.......",".....xxx......",".....xxx......","....xxxxx.....",
            "...xxxxxxx....","..xxxxxxxxx...","..xxwxxxxxx...",".xxwwxxxxxxx..",
            ".xxwxxxxxxxx..",".xxwwxxxxxxx..","..xxwwxxxxx...","...xxxxxxx....",".....xxx......"};
        for (int y=0;y<pattern.length;y++) for (int x=0;x<pattern[y].length();x++) {
            DyeColor dye=switch(pattern[y].charAt(x)) {
                case 'x' -> symbol==1?DyeColor.LIGHT_BLUE:DyeColor.LIME;
                case 'w' -> DyeColor.WHITE;
                case 'G' -> DyeColor.GREEN;
                case 'g' -> DyeColor.LIME;
                case 'y' -> DyeColor.YELLOW;
                default -> null;
            };
            if (dye!=null) pixels[(y+(SIDE-pattern.length)/2)*SIDE+x+1]=(byte)(1+dye.getId());
        }
        apply(pixels);
    }

    void apply(byte[] data) {
        if (!valid(data)) return;
        initialized=true;
        ink=data.clone();
        version=UUID.randomUUID();
        setChanged();
        if (level!=null) level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }

    protected void saveAdditional(CompoundTag t,HolderLookup.Provider r) {
        super.saveAdditional(t,r);
        t.putUUID("Revision",version);
        if (initialized) t.putByteArray("Ink",ink);
    }
    protected void loadAdditional(CompoundTag t,HolderLookup.Provider r) {
        super.loadAdditional(t,r);
        if (t.hasUUID("Revision")) version=t.getUUID("Revision");
        var data=t.getByteArray("Ink");
        initialized=valid(data);
        ink=initialized?data:new byte[SIZE];
    }
    public CompoundTag getUpdateTag(HolderLookup.Provider r) { return saveWithoutMetadata(r); }
    public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    record Save(BlockPos pos,UUID revision,byte[] data) implements CustomPacketPayload {
        static final Type<Save> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(Agro.ID,"chalk_save"));
        public Type<Save> type() { return TYPE; }
        static final StreamCodec<RegistryFriendlyByteBuf,Save> CODEC=StreamCodec.of(
            (buf,s)->{ buf.writeBlockPos(s.pos); buf.writeUUID(s.revision); buf.writeByteArray(s.data); },
            buf->new Save(buf.readBlockPos(),buf.readUUID(),buf.readByteArray(SIZE)));

        void handle(ServerPlayer player) {
            var l=player.serverLevel();
            if (!valid(data) || player.isSpectator() || !player.mayBuild() || !player.canInteractWithBlock(pos,1)
                    || !l.hasChunkAt(pos) || !(l.getBlockEntity(pos) instanceof ChalkDrawing board)
                    || !l.mayInteract(player,pos) || !CityProtectionManager.canModify(l,player,pos)) return;
            if (board.version.equals(revision)) board.apply(data);
            else player.displayClientMessage(Component.translatable("chalkboard.stale"),true);
        }
    }
    static void network(RegisterPayloadHandlersEvent e) {
        e.registrar("1").playToServer(Save.TYPE,Save.CODEC,(msg,ctx)->msg.handle((ServerPlayer)ctx.player()));
    }
}
