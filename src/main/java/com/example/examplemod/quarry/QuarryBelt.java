package com.example.examplemod.quarry;

import com.example.examplemod.belt.ShelfCarrier;
import com.example.examplemod.belt.ShelfSegment;
import com.example.examplemod.multiblock.BlueprintCatalog.Plan;
import com.example.examplemod.multiblock.MineBlueprints;
import com.simibubi.create.content.kinetics.belt.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

public final class QuarryBelt {
    private QuarryBelt() {}

    /** Creative blueprint placement must install the same shelf data as the survival connector. */
    public static void install(ServerLevel level,Plan plan,BlockPos origin,Direction facing){
        var segments=plan.parts().stream().filter(p->p.block() instanceof BeltBlock)
                .map(p->plan.worldPosition(p.position(),origin,facing)).toList();
        BeltBlock.initBelt(level,segments.getFirst());
        for(var pos:segments){
            if(!(level.getBlockEntity(pos) instanceof BeltBlockEntity belt) || belt.beltLength!=segments.size())
                throw new IllegalStateException("Не удалось соединить полочный ремень: "+pos);
            ((ShelfCarrier)belt).ccec$install();
            belt.setChanged();
            belt.sendData();
            level.invalidateCapabilities(pos);
        }
    }

    static boolean matches(ServerLevel level,BlockPos pos,QuarryPlan plan,BlockPos local,Direction facing){
        if(!(level.getBlockEntity(pos) instanceof BeltBlockEntity belt) || ShelfSegment.vertical(belt)==null
                || belt.beltLength!=plan.liftLength)return false;
        int height=local.getY()-plan.lift.getY();
        return belt.getBlockState().getValue(BeltBlock.HORIZONTAL_FACING).getAxis()==MineBlueprints.rotation(facing).rotate(plan.liftOutput).getAxis()
                && ShelfSegment.isEnd(belt,false)==(height==0) && ShelfSegment.isEnd(belt,true)==(height==plan.liftLength-1);
    }
}
