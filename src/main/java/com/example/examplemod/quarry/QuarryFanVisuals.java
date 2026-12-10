package com.example.examplemod.quarry;

import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import net.minecraft.core.BlockPos;

import java.util.concurrent.ConcurrentHashMap;

/** Visual drive only. The quarry never injects speed into Create's kinetic network. */
public final class QuarryFanVisuals {
    private static final ConcurrentHashMap<BlockPos,QuarryMachine> running=new ConcurrentHashMap<>();

    static void setRunning(QuarryMachine machine,boolean active){
        if(!active){
            // After a controller turn or blueprint reload the old outlets can be elsewhere.
            running.forEach((pos,owner)->{
                if(owner==machine && running.remove(pos,owner))refresh(machine,pos);
            });
            return;
        }
        var plan=QuarryPlan.current();
        var facing=machine.getBlockState().getValue(QuarryController.FACING);
        for(var mount:plan.fans){
            var pos=plan.plan.worldPosition(mount,machine.getBlockPos(),facing);
            if(running.put(pos,machine)!=machine)refresh(machine,pos);
        }
    }

    private static void refresh(QuarryMachine machine,BlockPos pos){
        var level=machine.getLevel();
        if(level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof EncasedFanBlockEntity fan)
            fan.requestModelDataUpdate();
    }

    public static float speed(EncasedFanBlockEntity fan,float kineticSpeed){
        var machine=running.get(fan.getBlockPos());
        return machine!=null && machine.getLevel()==fan.getLevel() && kineticSpeed==0 ? 12 : kineticSpeed;
    }
}
