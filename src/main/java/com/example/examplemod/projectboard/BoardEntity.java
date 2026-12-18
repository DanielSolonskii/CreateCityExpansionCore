package com.example.examplemod.projectboard;

import java.util.*;
import com.example.examplemod.auth.PlayerNames;
import com.example.examplemod.community.CommunityInbox;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityManager;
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
    BoardScope scope = BoardScope.PRIVATE;
    UUID cityId;
    String cityName = "";
    boolean completed;
    final Map<UUID,String> members = new LinkedHashMap<>();
    final Map<UUID,String> invitations = new LinkedHashMap<>();
    int revision;
    UUID accountId=UUID.randomUUID();
    boolean linked, ledgerConflict, needsAccountId;
    BoardOrders orders = new BoardOrders();

    BoardEntity(BlockPos pos, BlockState state) { super(ProjectBoards.ENTITY.get(), pos, state); }

    @Override public void onLoad(){
        super.onLoad();
        if(owner!=null && level instanceof net.minecraft.server.level.ServerLevel server){
            if(needsAccountId){
                String key="board:"+server.dimension().location()+":"+worldPosition.asLong()+":"+owner+":"+cityId;
                accountId=UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                needsAccountId=false;
            }
            var economy=com.example.examplemod.economy.EconomyManager.get(server.getServer().overworld());
            ledgerConflict=!economy.projects().boards().attach(this,false);
            if(ledgerConflict){
                com.mojang.logging.LogUtils.getLogger().error("Project account {} does not match site {}",accountId,worldPosition);
                return;
            }
            if(orders.facility!=BoardFacility.NONE)completed=orders.commissioned;
        }
        updateMapPin();
    }
    @Override public void setChanged(){
        super.setChanged();
        if(linked && level instanceof net.minecraft.server.level.ServerLevel server)
            com.example.examplemod.economy.EconomyManager.get(server.getServer().overworld()).setDirty();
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

    private City localCity(ServerPlayer player) {
        var city = CityManager.get(player.getServer().overworld()).getMemberCity(player.getUUID());
        return city != null && city.getOwner().equals(player.getUUID())
                && city.ownsBlock(level.dimension().location(), worldPosition.getX(), worldPosition.getZ())
                ? city : null;
    }

    boolean manages(ServerPlayer player) {
        return switch (scope) {
            case PRIVATE -> player.getUUID().equals(owner);
            case SERVER -> player.hasPermissions(2);
            case CITY -> {
                var city = localCity(player);
                yield city != null && city.getId().equals(cityId);
            }
        };
    }

    boolean finance(ServerPlayer player){
        if(orders.legacy() && player.getUUID().equals(owner))return true;
        if(scope!=BoardScope.CITY)return manages(player);
        if(cityId==null)return false;
        var city=CityManager.get(player.getServer().overworld()).getCity(cityId);
        return city!=null && city.hasPrimaryMember(player.getUUID())
                && com.example.examplemod.community.CityAuthority.finance(city,player.getUUID())
                && city.ownsBlock(level.dimension().location(),worldPosition.getX(),worldPosition.getZ());
    }

    boolean draft() {
        return title.isBlank() && scope == BoardScope.PRIVATE && !orders.hasStage()
                && orders.finishedCount() == 0 && !orders.hasAssets() && members.isEmpty() && invitations.isEmpty();
    }

    boolean publish(ServerPlayer player, BoardScope requested, String name, String details, int expected) {
        if (completed || revision != expected || name.isBlank() || !manages(player)) return false;
        if (requested != scope) {
            if (!draft()) return false;
            if (requested == BoardScope.CITY) {
                var city = localCity(player);
                if (city == null) return false;
                cityId = city.getId();
                cityName = city.getName();
            } else if (requested != BoardScope.SERVER || !player.hasPermissions(2)) return false;
            scope = requested;
        }
        saveText(name, details);
        return true;
    }

    boolean chooseFacility(ServerPlayer player,String choice,int expected){
        if(completed || ledgerConflict || scope==BoardScope.PRIVATE || revision!=expected || !manages(player))return false;
        var type=BoardFacility.read(choice);
        if(!type.name().equals(choice) || orders.milestones>0)return false;
        orders.facility=type;
        revision++;
        setChanged();
        return true;
    }

    String deliveryAddress(){return "build-"+accountId.toString().substring(0,18);}

    boolean complete(ServerPlayer player, int expected) {
        if (completed || ledgerConflict || !manages(player) || revision != expected || title.isBlank()
                || orders.facility!=BoardFacility.NONE && (scope==BoardScope.PRIVATE || !linked)
                || !orders.commission()) return false;
        completed = true;
        invitations.clear();
        revision++;
        setChanged();
        return true;
    }

    public Component displayTitle() {
        return title.isBlank() ? Component.translatable("block.createcityexpansioncore.project_board") : Component.literal(title);
    }

    void open(ServerPlayer viewer) {
        open(viewer,false);
    }

    void open(ServerPlayer viewer,boolean depotView) {
        if(ledgerConflict){
            viewer.displayClientMessage(Component.translatable("board.ccec.ledger_conflict"),true);
            return;
        }
        var provider = new SimpleMenuProvider((id, inv, player) -> new BoardMenu(id, inv, this), displayTitle());
        var playerData=viewer.getPersistentData();
        var persisted=playerData.getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        boolean first=!persisted.getBoolean("CCECBoardGuideSeen");
        var opened=viewer.openMenu(provider, buffer -> {
            buffer.writeBlockPos(worldPosition);
            var state=snapshot(viewer);
            state.putBoolean("DepotView",depotView);
            state.putBoolean("FirstVisit",first);
            buffer.writeNbt(state);
        });
        if(first && opened.isPresent()){
            persisted.putBoolean("CCECBoardGuideSeen",true);
            playerData.put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,persisted);
        }
    }

    CompoundTag snapshot(ServerPlayer viewer) {
        var data = snapshot(viewer.getUUID());
        data.putBoolean("Owner", !completed && manages(viewer));
        var depot=ProjectDepot.below(this);
        data.putBoolean("Depot",depot!=null);
        data.putString("Address",deliveryAddress());
        data.putBoolean("Output",depot!=null && depot.exports(this));
        boolean purse=!completed && !draft() && finance(viewer);
        data.putBoolean("Purse",purse);
        if(purse){
            var economy=com.example.examplemod.economy.EconomyManager.get(viewer.serverLevel().getServer().overworld());
            data.putLong("AvailableBudget",orders.legacy()?0:switch(scope){
                case PRIVATE -> economy.accounts().balance(com.example.examplemod.cargo.center.OwnerRef.player(owner));
                case CITY -> economy.accounts().balance(new com.example.examplemod.cargo.center.OwnerRef(com.example.examplemod.cargo.center.OwnerRef.Kind.CITY,cityId));
                case SERVER -> economy.projects().serverAvailable();
            });
        }
        if (draft() && viewer.getUUID().equals(owner)) {
            var city = localCity(viewer);
            if (city != null) data.putString("AvailableCity", city.getName());
            data.putBoolean("CanServer", viewer.hasPermissions(2));
        }
        return data;
    }

    private void writeProject(CompoundTag data) {
        data.putString("Scope", scope.name());
        if (cityId != null) data.putUUID("ProjectCity",cityId);
        data.putString("CityName",cityName);
        data.putBoolean("Completed",completed);
    }

    CompoundTag snapshot(UUID viewer) {
        var data = new CompoundTag();
        writeProject(data);
        data.putBoolean("Draft",draft());
        data.putUUID("Viewer",viewer);
        data.putBoolean("Purse",!completed && viewer.equals(owner));
        data.putBoolean("HasAssets",orders.hasAssets());
        data.putString("Title", title);
        data.putString("Description", description);
        data.putString("OwnerName", PlayerNames.historical(level == null ? null : level.getServer(), owner, ownerName));
        data.putBoolean("Owner", viewer.equals(owner));
        data.putBoolean("Invited", invitations.containsKey(viewer));
        data.putBoolean("Member", members.containsKey(viewer));
        data.putInt("Revision",revision);
        data.put("Trade",orders.display());
        if(owner!=null)data.putUUID("Author",owner);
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
        data.putUUID("BoardAccount",accountId);
        data.putBoolean("LedgerLinked",linked);
        writeProject(data);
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
        scope = BoardScope.read(data.getString("Scope"));
        cityId = data.hasUUID("ProjectCity") ? data.getUUID("ProjectCity") : null;
        cityName = data.getString("CityName");
        completed = data.getBoolean("Completed");
        title = data.getString("Title");
        owner = data.hasUUID("Owner") ? data.getUUID("Owner") : null;
        needsAccountId=!data.hasUUID("BoardAccount");
        accountId=needsAccountId?UUID.randomUUID():data.getUUID("BoardAccount");
        linked=data.getBoolean("LedgerLinked");
        ownerName = data.getString("OwnerName");
        description = data.getString("Description");
        readNames(data.getCompound("Members"),members);
        readNames(data.getCompound("Invitations"),invitations);
        orders=new BoardOrders();
        orders.load(data.getCompound("Trade"));
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup) {
        var tag = new CompoundTag();
        tag.putString("Title",title);
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
}
