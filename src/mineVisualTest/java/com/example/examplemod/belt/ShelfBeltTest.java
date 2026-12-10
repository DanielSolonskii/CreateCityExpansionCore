package com.example.examplemod.belt;

import com.simibubi.create.content.kinetics.belt.*;
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class ShelfBeltTest {
    @GameTest(template="auger_empty")
    public static void transport(GameTestHelper h){
        var level=h.getLevel();var bottom=h.absolutePos(BlockPos.ZERO).above(60);
        var shaft=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:shaft")).defaultBlockState()
                .setValue(BlockStateProperties.AXIS,Direction.Axis.X);
        var top=bottom.above(3);
        level.setBlockAndUpdate(bottom,shaft);level.setBlockAndUpdate(top,shaft);
        BeltConnectorItem.createBelts(level,bottom,top);
        BeltBlock.initBelt(level,bottom);
        var line=new BeltBlockEntity[4];
        for(int i=0;i<4;i++){
            var belt=(BeltBlockEntity)level.getBlockEntity(bottom.above(i));line[i]=belt;
            h.assertTrue(((ShelfCarrier)belt).ccec$shelf()==null,"normal belt marked");
            ((ShelfCarrier)belt).ccec$install();
            belt.setSpeed(120);ShelfSegment.vertical(belt).tick(belt);
        }
        var mid=line[1];var shelf=ShelfSegment.vertical(mid);
        var direct=mid.getBehaviour(DirectBeltInputBehaviour.TYPE);
        h.assertTrue(!direct.canInsertFromSide(Direction.EAST) && direct.canInsertFromSide(shelf.intake.getOpposite()),"input faces");
        var armType=new com.simibubi.create.content.kinetics.mechanicalArm.AllArmInteractionPointTypes.BeltType();
        h.assertTrue(armType.canCreatePoint(level,mid.getBlockPos(),mid.getBlockState()),"arm cannot select vertical segment");
        h.assertTrue(level.getRecipeManager().byKey(ResourceLocation.parse("createcityexpansioncore:sequenced_assembly/shelf_belt")).isPresent(),"missing assembly recipe");
        var port=level.getCapability(Capabilities.ItemHandler.BLOCK,mid.getBlockPos(),shelf.intake);
        var payload=new ItemStack(Items.COPPER_INGOT,18);
        h.assertTrue(port!=null && port.insertItem(0,payload,true).isEmpty() && shelf.cargo.isEmpty(),"capability simulation");
        h.assertTrue(direct.handleInsertion(payload,shelf.intake.getOpposite(),false).isEmpty(),"direct belt input");
        level.setBlockAndUpdate(top.above(),Blocks.STONE.defaultBlockState());
        // Exercise the real world clock. Calling tick repeatedly in the same game tick
        // must never advance a carrier or its cargo.
        double start=shelf.travel(mid,0);
        for(int i=0;i<8;i++)shelf.tick(mid);
        h.assertTrue(shelf.travel(mid,0)==start && shelf.cargo.getCount()==18,"same-tick travel");
        h.onEachTick(()->{
            int rpm=h.getTick()<25?120:-120;
            for(var part:line)part.setSpeed(rpm);
            for(var part:line)ShelfSegment.vertical(part).tick(part);
        });
        h.runAfterDelay(20,()->{
            var upper=ShelfSegment.vertical(line[3]);
            h.assertTrue(upper.cargo.getCount()==18 && upper.isWaiting(),"blocked top lost load");
        });
        h.succeedWhen(()->{
            h.assertTrue(h.getTick()>25 && ShelfSegment.vertical(line[2]).cargo.getCount()==18,"waiting for return");
            h.assertTrue(!ShelfSegment.vertical(line[3]).accepts(line[3],Direction.UP),"reverse accepted cargo");
            var restored=new ShelfSegment();
            var tag=new net.minecraft.nbt.CompoundTag();
            ShelfSegment.vertical(line[2]).save(tag,level.registryAccess());
            restored.load(tag,level.registryAccess());
            h.assertTrue(restored.cargo.getCount()==18 && restored.intake==shelf.intake,"reload changed cargo");
            level.destroyBlock(mid.getBlockPos(),true);
            var drops=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,net.minecraft.world.phys.AABB.encapsulatingFullBlocks(bottom,top).inflate(2));
            h.assertTrue(drops.stream().filter(e->e.getItem().is(Items.COPPER_INGOT)).mapToInt(e->e.getItem().getCount()).sum()==18,"break lost or duplicated cargo");
            h.assertTrue(drops.stream().anyMatch(e->e.getItem().is(BuiltInRegistries.ITEM.get(ShelfConnector.ID))),"regular connector dropped from shelf belt");
        });
    }
}
