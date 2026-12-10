package com.example.examplemod.defense;

import com.example.examplemod.city.*;
import com.example.examplemod.machine.*;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.multiblock.BlueprintMaterials;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class DefenseMachine extends BlockEntity implements MachineDisplaySource {
    private final com.example.examplemod.multiblock.PlanPositions coordinates = new com.example.examplemod.multiblock.PlanPositions();
    public static final ResourceLocation PRODUCT=ResourceLocation.parse("createcityexpansioncore:ward_shell");
    private MachineTelemetry status=MachineTelemetry.EMPTY;
    private long nextScan;
    DefenseMachine(BlockPos pos,BlockState state){super(DefenseBattery.MACHINE.get(),pos,state);}

    void tick(ServerLevel level){
        if(level.getGameTime()<nextScan)return;
        nextScan=level.getGameTime()+60;
        var city=DefenseBattery.city(level,worldPosition);
        int tier=city==null?0:inspect(level,city);
        String mode="ward_incomplete";
        long minutes=0;
        if(tier>0){
            var r=city.defense();
            minutes=(r.remaining(System.currentTimeMillis())+59999)/60000;
            mode=r.paused?"ward_paused":minutes==0?"ward_empty":"ward_active";
            var panel=DefensePlans.current().world(DefensePlans.current().screen,worldPosition,r.facing);
            if(level.hasChunkAt(panel) && level.getBlockEntity(panel) instanceof MachineDisplayBlockEntity screen)screen.bind(worldPosition);
        }
        var state=new MachineTelemetry(tier>0,Math.max(1,tier),PRODUCT,mode,
                Component.translatable("gui.createcityexpansioncore.machine.state."+mode).getString(),
                tier==0?MachineTelemetry.Status.INCOMPLETE:mode.equals("ward_active")?MachineTelemetry.Status.READY:MachineTelemetry.Status.WARNING,
                MachineTelemetry.EMPTY.power(),new MachineTelemetry.Production(0,0,0,(int)minutes,5760,true));
        if(!state.equals(status)){status=state;level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);}
    }
    private int inspect(ServerLevel level,City city){
        var r=city.defense();
        if(r.anchor!=null && !r.anchor.equals(worldPosition))return 0;
        var facing=getBlockState().getValue(HorizontalDirectionalBlock.FACING);
        int unlocked=city.getUnlockedBlueprintTier(Structure.DEFENSE), assembled=0;
        if(unlocked>0){
            // Both versions share the same controller, gateway and screen positions.
            var lintel=worldPosition.above(3);
            boolean original=level.getBlockState(lintel).is(net.minecraft.world.level.block.Blocks.POLISHED_DEEPSLATE);
            var plan=DefensePlans.forAssembly(Tier.values()[unlocked-1],original);
            int limit=unlocked;
            for (int index=0; index<plan.parts().size(); index++) {
                var part=plan.parts().get(index);
                int added=part.addedIn().level();
                if(added>limit)continue;
                var pos=coordinates.at(plan,worldPosition,facing,index);
                if(!city.ownsBlock(level.dimension().location(),pos.getX(),pos.getZ())
                        || (level.hasChunkAt(pos)?!BlueprintMaterials.matches(part.state(),level.getBlockState(pos))
                        :added>r.tier || facing!=r.facing)){
                    limit=added-1;
                    if(limit==0)break;
                }
            }
            assembled=limit;
        }
        if(assembled!=r.tier || assembled>0 && facing!=r.facing){
            r.configure(assembled,r.paused,System.currentTimeMillis());
            if(assembled>0){r.anchor=worldPosition.immutable();r.facing=facing;}
            CityManager.get(level).setDirty();
        }
        return assembled;
    }
    void refresh(){nextScan=0;}
    @Override public MachineTelemetry telemetry(){return status;}
    @Override public Role displayRole(){return Role.CONTROLLER;}
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider lookup){return status.save();}
    @Override public void handleUpdateTag(CompoundTag tag,HolderLookup.Provider lookup){status=MachineTelemetry.read(tag);}
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}
    @Override public void onDataPacket(net.minecraft.network.Connection c,ClientboundBlockEntityDataPacket p,HolderLookup.Provider lookup){handleUpdateTag(p.getTag(),lookup);}
}
