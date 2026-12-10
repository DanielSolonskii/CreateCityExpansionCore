package com.example.examplemod.sawmill;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class VineNode extends BlockEntity {
    List<VineLink> visible=List.of();
    private int planting = -1;

    int planting() { return planting; }

    void setPlanting(int value) {
        if (planting != value) {
            planting = value;
            setChanged();
        }
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registry) {
        super.saveAdditional(tag, registry);
        if (planting >= 0) tag.putInt("SelectedPlanting", planting);
    }
    VineNode(BlockPos pos,BlockState state){super(Sawmill.NODE.get(),pos,state);}
    @Override public void onLoad(){
        super.onLoad();
        // Reconcile old saves and the two loaded sides of a chunk boundary.
        if(level instanceof ServerLevel server && getBlockState().getBlock() instanceof BiotechBlock casing)
            casing.queueJunction(server,worldPosition);
    }
    public CompoundTag getUpdateTag(HolderLookup.Provider registry){
        var tag=new CompoundTag();var list=new ListTag();
        if(level instanceof ServerLevel server)for(var link:VineGarden.get(server).links(worldPosition))list.add(link.save());
        tag.put("Links",list);return tag;
    }
    protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registry){
        super.loadAdditional(tag,registry);
        planting = tag.contains("SelectedPlanting", net.minecraft.nbt.Tag.TAG_INT) ? tag.getInt("SelectedPlanting") : -1;
        if (planting < 0 || planting > 2) planting = -1;
        visible=tag.getList("Links",Tag.TAG_COMPOUND).stream().map(e->VineLink.read((CompoundTag)e)).toList();
    }
    public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
}
