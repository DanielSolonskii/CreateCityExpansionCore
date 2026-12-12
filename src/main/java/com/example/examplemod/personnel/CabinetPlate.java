package com.example.examplemod.personnel;

import com.example.examplemod.city.CityProtectionManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.NonNullList;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class CabinetPlate extends BaseContainerBlockEntity {
    private boolean instruments;
    static final int DISPLAY_SLOTS = 4;
    private final NonNullList<ItemStack> displayed = NonNullList.withSize(DISPLAY_SLOTS,ItemStack.EMPTY);
    static final int MAX_LENGTH = 32;
    private NonNullList<ItemStack> samples = NonNullList.withSize(54,ItemStack.EMPTY);
    private String label = "";

    CabinetPlate(BlockPos pos, BlockState state) { super(StaffBench.PLATE_TYPE.get(),pos,state); }
    @Override public int getContainerSize() { return samples.size(); }
    private CityResearch research;
    void connect(ServerLevel world,boolean create){
        var data=CityResearch.get(world);
        var key=CityResearch.key(world,worldPosition);
        var stock=data.cabinets.get(key);
        if(stock==null && create){
            stock=new net.minecraft.world.SimpleContainer(54);
            for(int i=0;i<samples.size();i++)stock.getItems().set(i,samples.get(i));
            data.cabinets.put(key,stock);data.setDirty();
        }
        if(stock!=null){research=data;samples=stock.getItems();refreshDisplay();}
    }
    @Override public void onLoad(){
        super.onLoad();
        if(level instanceof ServerLevel world){connect(world,false);CityGrowth.queue(this);}
    }
    @Override protected NonNullList<ItemStack> getItems() { return samples; }
    @Override protected void setItems(NonNullList<ItemStack> items) { samples = items; }
    @Override protected Component getDefaultName() { return Component.translatable("container.createcityexpansioncore.sample_cabinet"); }
    @Override protected CabinetMenu createMenu(int id, Inventory inventory) { return new CabinetMenu(id,inventory,this); }

    boolean showsInstruments() { return instruments; }
    void showInstruments(boolean value) {
        if (instruments==value) return;
        instruments=value;
        setChanged();
        if (level!=null) level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }

    final net.minecraft.world.level.block.entity.ChestLidController doors = new net.minecraft.world.level.block.entity.ChestLidController();
    private final net.minecraft.world.level.block.entity.ContainerOpenersCounter viewers = new net.minecraft.world.level.block.entity.ContainerOpenersCounter() {
        @Override protected void onOpen(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
            level.playSound(null,pos,net.minecraft.sounds.SoundEvents.CHEST_OPEN,net.minecraft.sounds.SoundSource.BLOCKS,.45f,.9f);
        }
        @Override protected void onClose(net.minecraft.world.level.Level level, BlockPos pos, BlockState state) {
            level.playSound(null,pos,net.minecraft.sounds.SoundEvents.CHEST_CLOSE,net.minecraft.sounds.SoundSource.BLOCKS,.45f,.9f);
        }
        @Override protected void openerCountChanged(net.minecraft.world.level.Level level, BlockPos pos, BlockState state,int old,int count) {
            if ((old==0)!=(count==0)) level.sendBlockUpdated(pos,state,state,2);
        }
        @Override protected boolean isOwnContainer(net.minecraft.world.entity.player.Player player) {
            return player.containerMenu instanceof ChestMenu menu && menu.getContainer()==CabinetPlate.this;
        }
    };
    @Override public void startOpen(net.minecraft.world.entity.player.Player player) {
        if (!isRemoved() && !player.isSpectator() && level!=null && !level.isClientSide)
            viewers.incrementOpeners(player,level,worldPosition,getBlockState());
    }
    @Override public void stopOpen(net.minecraft.world.entity.player.Player player) {
        if (!isRemoved() && !player.isSpectator() && level!=null && !level.isClientSide && viewers.getOpenerCount()>0)
            viewers.decrementOpeners(player,level,worldPosition,getBlockState());
    }
    void recheckViewers() {
        if (viewers.getOpenerCount()>0) viewers.recheckOpeners(level,worldPosition,getBlockState());
    }

    ItemStack displayItem(int slot) { return displayed.get(slot); }

    private boolean refreshDisplay() {
        boolean changed=false;
        for (int slot=0;slot<DISPLAY_SLOTS;slot++) {
            ItemStack stack=samples.get(slot);
            if (!ItemStack.isSameItemSameComponents(stack,displayed.get(slot))) {
                displayed.set(slot,stack.copyWithCount(1));
                changed=true;
            }
        }
        return changed;
    }
    @Override public void setChanged() {
        super.setChanged();
        CityGrowth.queue(this);
        if(research!=null)research.setDirty();
        if ((level==null || !level.isClientSide) && refreshDisplay() && !instruments && level!=null)
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }
    @Override public void clearContent() {
        super.clearContent();
        setChanged();
    }
    @Override public ItemStack removeItemNoUpdate(int slot) {
        ItemStack removed=super.removeItemNoUpdate(slot);
        if (!removed.isEmpty()) setChanged();
        return removed;
    }

    String label() { return label; }
    void setLabel(String value) {
        if (label.equals(value)) return;
        label = value;
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag,registries);
        ContainerHelper.saveAllItems(tag,samples,registries);
        tag.putBoolean("Instruments",instruments);
        tag.putString("label",label);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag,registries);
        samples = NonNullList.withSize(54,ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag,samples,registries);
        if (tag.contains("Display",10)) {
            displayed.clear();
            ContainerHelper.loadAllItems(tag.getCompound("Display"),displayed,registries);
        } else refreshDisplay();
        instruments=tag.getBoolean("Instruments");
        label = tag.getString("label");
        doors.shouldBeOpen(tag.getBoolean("open"));
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag=new CompoundTag();
        tag.putBoolean("Instruments",instruments);
        tag.putString("label",label);
        tag.putBoolean("open",viewers.getOpenerCount()>0);
        var display=new CompoundTag();
        if (!instruments) ContainerHelper.saveAllItems(display,displayed,registries);
        tag.put("Display",display);
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }

    private static StaffNpc editorTarget(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        if (!player.canInteractWithBlock(pos,1) || !level.hasChunkAt(pos)) return null;
        var state = level.getBlockState(pos);
        if (!state.is(StaffWorkBlocks.CABINET.get())) return null;
        var base = SampleCabinet.lower(pos,state);
        if (!SampleCabinet.complete(level,base) || !CityProtectionManager.canModify(level,player,base)) return null;
        var owner = StaffComputers.get(level).cabinetOwner(level,base);
        return owner != null && level.getEntity(owner) instanceof StaffNpc npc && CityStaff.mayEdit(level,player,npc) ? npc : null;
    }

    static void open(ServerPlayer player, BlockPos pos) {
        var npc = editorTarget(player,pos);
        if (npc == null) {
            player.displayClientMessage(Component.literal("Табличка этого NPC недоступна для редактирования"),true);
            return;
        }
        var tag = new CompoundTag();
        tag.putLong("pos",pos.asLong());
        tag.putString("dimension",player.level().dimension().location().toString());
        tag.putUUID("npc",npc.getUUID());
        tag.putString("original",StaffComputers.get(player.serverLevel()).cabinetName(npc.getUUID()));
        tag.putString("profession",npc.settings().getString("profession"));
        StaffNetwork.send(player,"label_open",tag);
    }

    static boolean validName(String name) {
        return name.length() <= MAX_LENGTH && net.minecraft.util.StringUtil.filterText(name).equals(name);
    }

    static void save(ServerPlayer player, CompoundTag data) {
        if (!data.hasUUID("npc") || !data.contains("label",8) || !player.level().dimension().location().toString().equals(data.getString("dimension"))) return;
        var pos = BlockPos.of(data.getLong("pos"));
        var npc = editorTarget(player,pos);
        if (npc == null || !npc.getUUID().equals(data.getUUID("npc"))) {
            player.displayClientMessage(Component.literal("Шкаф или его владелец больше недоступен"),true);
            return;
        }
        var claims = StaffComputers.get(player.serverLevel());
        if (!claims.cabinetName(npc.getUUID()).equals(data.getString("original"))) {
            player.displayClientMessage(Component.literal("Надпись уже изменилась. Откройте табличку снова"),true);
            return;
        }
        String label = data.getString("label").strip();
        if (!validName(label)) return;
        claims.rename(player.serverLevel(),npc,label);
    }
}
