package com.example.examplemod.defense;

import com.example.examplemod.city.*;
import com.example.examplemod.devtools.BlueprintEditorWorld;
import com.example.examplemod.multiblock.BlueprintCatalog.*;
import com.example.examplemod.mine.MineGatewayBlockEntity;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import java.util.UUID;

@net.neoforged.neoforge.gametest.GameTestHolder("createcityexpansioncore")
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class DefenseGameTest {
    @GameTest(template="auger_empty")
    public static void reserveClock(GameTestHelper h){
        var r=new DefenseReserve();
        r.anchor=BlockPos.ZERO;
        r.configure(1,false,1000);
        h.assertTrue(r.load(100,true,1000)==96 && r.remaining(1000)==0,"simulation mutated balance");
        r.load(100,false,1000);
        long now=1000+DefenseReserve.HOUR/2;
        h.assertTrue(r.load(1,false,now)==0,"accepted partial hour");
        r.configure(2,true,now);
        var saved=new DefenseReserve(); saved.read(r.save());
        h.assertTrue(saved.remaining(now+900000)==r.remaining(now),"lost paused reserve");
        saved.configure(2,false,now);
        var loaded=new DefenseReserve();loaded.read(saved.save());
        h.assertTrue(loaded.remaining(now+DefenseReserve.HOUR)==saved.remaining(now)-DefenseReserve.HOUR,"offline deadline");
        h.succeed();
    }
    @GameTest(template="auger_empty")
    public static void assemblyAndSpawns(GameTestHelper h){
        var level=h.getLevel(); var manager=CityManager.get(level);
        var raw=h.absolutePos(BlockPos.ZERO);
        var anchor=new BlockPos(Math.floorDiv(raw.getX(),50)*50+25,raw.getY()+140,Math.floorDiv(raw.getZ(),50)*50+25);
        var city=manager.createCity("WardTest",UUID.randomUUID(),anchor);
        manager.unlockBlueprintTier(city.getId(),Structure.DEFENSE,Tier.IV);
        var plan=DefenseBattery.plan(Tier.IV);
        for(var part:plan.parts())level.getChunkAt(plan.worldPosition(part.position(),anchor,Direction.EAST));
        BlueprintEditorWorld.place(level,plan,anchor,Direction.EAST);
        var machine=(DefenseMachine)level.getBlockEntity(anchor);
        machine.tick(level);
        h.assertTrue(city.defense().tier==4,"rotated battery assembly");
        var gate=(MineGatewayBlockEntity)level.getBlockEntity(anchor.south());
        var shell=new ItemStack(DefenseBattery.SHELL.get(),3);
        h.assertTrue(gate.itemHandler().insertItem(0,shell,false).isEmpty(),"gateway rejected shells");
        for(var tier:DefensePlans.TIERS){
            long now=System.currentTimeMillis();int floor=DefenseBattery.floor(tier.level());
            city.defense().configure(tier.level(),false,now);
            h.assertTrue(DefenseBattery.protectedAt(city,floor,now) && !DefenseBattery.protectedAt(city,floor-1,now),"inclusive tier floor "+tier);
        }
        var bounds=net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingPositions(
                plan.parts().stream().map(p->plan.worldPosition(p.position(),anchor,Direction.EAST)).toList()).orElseThrow();
        var capture=BlueprintEditorWorld.capture(level,new BlockPos(bounds.minX(),bounds.minY(),bounds.minZ()),
                new BlockPos(bounds.maxX(),bounds.maxY(),bounds.maxZ()));
        h.assertTrue(capture.structure()==Structure.DEFENSE,"creative capture lost battery");
        try{
            var addition=com.example.examplemod.multiblock.MineBlueprints.decode(DefensePlans.current().additions(Tier.IV,capture.blocks()));
            h.assertTrue(addition.size()==plan.parts().stream().filter(p->p.addedIn()==Tier.IV).count(),"tier IV round-trip");
        }catch(Exception e){throw new AssertionError("rotated battery capture",e);}
        var mob=EntityType.ZOMBIE.create(level);
        mob.setPos(anchor.getX()+.5,-64,anchor.getZ()+.5);
        for(var type:MobSpawnType.values()){
            var e=new MobSpawnEvent.PositionCheck(mob,level,type,null);
            DefenseBattery.spawning(e);
            h.assertTrue((e.getResult()==MobSpawnEvent.PositionCheck.Result.FAIL)==(type==MobSpawnType.NATURAL),"spawn reason "+type);
        }
        level.setBlockAndUpdate(anchor.south(),Blocks.AIR.defaultBlockState());
        h.assertTrue(city.defense().tier==0 && city.defense().remaining(System.currentTimeMillis())>0,"break must suspend");
        h.succeed();
    }
}
