package com.example.examplemod.projectboard;

import java.util.*;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.community.CommunityInbox;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class BoardEntity extends BlockEntity {
    UUID owner;
    String ownerName = "";
    String title = "";
    String description = "";
    final Map<UUID,String> members = new LinkedHashMap<>();
    final Map<UUID,String> invitations = new LinkedHashMap<>();
    int revision;
    final BoardOrders orders = new BoardOrders();

    BoardEntity(BlockPos pos, BlockState state) { super(ProjectBoards.ENTITY.get(), pos, state); }

    @Override public void onLoad(){
        super.onLoad();
        updateMapPin();
    }
    @Override public void setChanged(){
        super.setChanged();
        updateMapPin();
    }
    private void updateMapPin(){
        if(!isRemoved() && level instanceof net.minecraft.server.level.ServerLevel serverLevel)
            BoardMapIndex.get(serverLevel).update(this);
    }

    void place(ServerPlayer player) {
        owner = player.getUUID();
        ownerName = PlayerNames.name(player);
        setChanged();
    }

    public Component displayTitle() {
        return title.isBlank() ? Component.translatable("block.createcityexpansioncore.project_board") : Component.literal(title);
    }

    void open(ServerPlayer viewer) {
        var provider = new SimpleMenuProvider((id, inv, player) -> new BoardMenu(id, inv, this), displayTitle());
        var playerData=viewer.getPersistentData();
        var persisted=playerData.getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        boolean first=!persisted.getBoolean("CCECBoardGuideSeen");
        var opened=viewer.openMenu(provider, buffer -> {
            buffer.writeBlockPos(worldPosition);
            var state=snapshot(viewer.getUUID());
            state.putBoolean("FirstVisit",first);
            buffer.writeNbt(state);
        });
        if(first && opened.isPresent()){
            persisted.putBoolean("CCECBoardGuideSeen",true);
            playerData.put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,persisted);
        }
    }

    CompoundTag snapshot(UUID viewer) {
        var data = new CompoundTag();
        data.putString("Title", title);
        data.putString("Description", description);
        data.putString("OwnerName", ownerName);
        data.putBoolean("Owner", viewer.equals(owner));
        data.putBoolean("Invited", invitations.containsKey(viewer));
        data.putBoolean("Member", members.containsKey(viewer));
        data.putInt("Revision",revision);
        data.put("Trade",orders.save());
        data.putLong("MaxPayment",com.example.examplemod.Config.ECONOMY_MAX_TRANSACTION.get());
        return data;
    }

    void saveText(String name, String details) {
        title = name.strip();
        description = details.strip();
        revision++;
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    void invite(ServerPlayer sender, UUID target, String name) {
        if (target.equals(owner) || members.containsKey(target) || invitations.putIfAbsent(target,name) != null) return;
        String address = displayTitle().getString() + " · " + worldPosition.toShortString() + " · " + level.dimension().location();
        CommunityInbox.get(sender.getServer()).add(target, UUID.randomUUID(), "board_invite", null, null, null, address, System.currentTimeMillis());
        var online = sender.getServer().getPlayerList().getPlayer(target);
        if (online != null) online.sendSystemMessage(Component.translatable("board.ccec.notice", address));
        revision++;
        setChanged();
    }

    void respond(UUID player, boolean accept) {
        var name = invitations.remove(player);
        if (name == null) return;
        if (accept) members.put(player, name);
        revision++;
        setChanged();
    }

    private static CompoundTag names(Map<UUID,String> people) {
        var tag = new CompoundTag();
        people.forEach((id,name) -> tag.putString(id.toString(),name));
        return tag;
    }
    private static void readNames(CompoundTag tag, Map<UUID,String> people) {
        people.clear();
        for (String key : tag.getAllKeys()) people.put(UUID.fromString(key),tag.getString(key));
    }
    @Override protected void saveAdditional(CompoundTag data, HolderLookup.Provider lookup) {
        super.saveAdditional(data, lookup);
        if (owner != null) data.putUUID("Owner",owner);
        data.putString("OwnerName",ownerName);
        data.putString("Title",title);
        data.putString("Description",description);
        data.put("Members",names(members));
        data.put("Invitations",names(invitations));
        data.put("Trade",orders.save());
    }
    @Override protected void loadAdditional(CompoundTag data, HolderLookup.Provider lookup) {
        super.loadAdditional(data, lookup);
        title = data.getString("Title");
        owner = data.hasUUID("Owner") ? data.getUUID("Owner") : null;
        ownerName = data.getString("OwnerName");
        description = data.getString("Description");
        readNames(data.getCompound("Members"),members);
        readNames(data.getCompound("Invitations"),invitations);
        orders.load(data.getCompound("Trade"));
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
        var tag = new CompoundTag();
        tag.putString("Title",title);
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
