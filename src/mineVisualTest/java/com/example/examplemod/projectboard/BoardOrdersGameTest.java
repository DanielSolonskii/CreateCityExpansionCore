package com.example.examplemod.projectboard;

import java.util.UUID;
import com.example.examplemod.cargo.center.OwnerRef;
import com.example.examplemod.economy.EconomyManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class BoardOrdersGameTest {
    private static boolean action(BoardEntity board,ServerPlayer actor,BoardTrade.Action action,UUID id,int n,long price){
        return board.orders.apply(new BoardTrade.Request(0,0,action,id,n,price,0,BuiltInRegistries.ITEM.getKey(Items.GLASS)),board,actor);
    }
    @GameTest(template="auger_empty")
    public static void fundedPartialDelivery(GameTestHelper test){
        var level=test.getLevel();
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"BoardOwner"));
        var supplier=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"GlassMaker"));
        var builder=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"Builder"));
        var pos=new BlockPos(1,1,1);
        test.setBlock(pos,ProjectBoards.BLOCK.get());
        var board=(BoardEntity)level.getBlockEntity(test.absolutePos(pos));
        board.owner=owner.getUUID();
        test.assertTrue(board.orders.startStage("Canopy","Platform roof"),"first stage created");
        board.invite(owner,builder.getUUID(),"Builder");
        test.assertTrue(board.snapshot(builder.getUUID()).getBoolean("Invited"),"builder receives invitation");
        board.respond(builder.getUUID(),false);
        test.assertTrue(!board.snapshot(builder.getUUID()).getBoolean("Invited"),"declined invitation cleared");
        board.invite(owner,builder.getUUID(),"Builder");
        board.respond(builder.getUUID(),true);
        test.assertTrue(board.snapshot(builder.getUUID()).getBoolean("Member"),"accepted builder is a member");
        var accounts=EconomyManager.get(level.getServer().overworld()).accounts();
        accounts.credit(OwnerRef.player(owner.getUUID()),20);
        owner.getInventory().setItem(0,new ItemStack(Items.GLASS));
        supplier.getInventory().setItem(0,new ItemStack(Items.GLASS,9));
        test.assertTrue(action(board,owner,BoardTrade.Action.CREATE,null,8,2),"publish with empty purse");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.CREATE,null,8,2),"only owner publishes");
        var id=board.orders.save().getList("Orders",10).getCompound(0).getUUID("Id");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.DELIVER,id,9,0),"unfunded delivery rejected");
        test.assertTrue(action(board,owner,BoardTrade.Action.FUND,null,0,7),"manual deposit");
        board.saveText("Glassworks","");
        var copy=new BoardEntity(board.getBlockPos(),board.getBlockState());
        copy.loadWithComponents(board.saveWithoutMetadata(level.registryAccess()),level.registryAccess());
        test.assertTrue(copy.title.equals("Glassworks") && copy.members.containsKey(builder.getUUID()) && copy.orders.save().equals(board.orders.save()),"block data round trip preserves identity, team and purse");
        var index=BoardMapIndex.get(level);
        var query=new BoardMapNetwork.Query(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),-1,null);
        var active=index.page(query).rows().stream().filter(pin->pin.pos().equals(board.getBlockPos())).findFirst().orElseThrow();
        test.assertTrue(active.title().equals("Glassworks") && active.accepting(),"funded board advertised at its coordinates");
        var feed=BoardMapIndex.communityFeed(level.getServer(),true).getCompound(0);
        var demand=feed.getList("Requests",10).getCompound(0);
        test.assertTrue(feed.getString("Title").equals("Glassworks") && feed.getLong("Pos")==board.getBlockPos().asLong()
                && feed.getString("Dimension").equals(level.dimension().location().toString()),"dashboard map destination");
        test.assertTrue(demand.getString("Item").equals("minecraft:glass") && demand.getInt("Remaining")==8
                && demand.getLong("Price")==2 && demand.getInt("Payable")==3,"dashboard shows actual demand and affordable quantity");
        test.assertTrue(action(board,supplier,BoardTrade.Action.DELIVER,id,9,0),"partly affordable delivery");
        test.assertTrue(accounts.balance(OwnerRef.player(supplier.getUUID()))==6 && supplier.getInventory().getItem(0).getCount()==6,"paid only for three");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.TAKE,id,3,0),"public cannot collect stock");
        test.assertTrue(action(board,builder,BoardTrade.Action.TAKE,id,2,0),"builder collects two");
        var restored=new BoardOrders();
        restored.load(board.orders.save());
        var state=restored.save();
        var order=state.getList("Orders",10).getCompound(0);
        test.assertTrue(state.getLong("Balance")==1 && order.getInt("Stock")==1 && order.getInt("Delivered")==3,"persistent independent progress and stock");
        test.assertTrue(action(board,owner,BoardTrade.Action.REFUND,null,0,1) && accounts.balance(OwnerRef.player(owner.getUUID()))==14,"refund unspent coin");
        board.setChanged();
        test.assertTrue(index.page(query).rows().stream().anyMatch(pin->pin.pos().equals(board.getBlockPos()) && !pin.accepting()),"unfunded board no longer pulses");
        test.assertTrue(BoardMapIndex.communityFeed(level.getServer(),true).isEmpty(),"empty purse excludes project from reminders");
        test.assertTrue(BoardMapIndex.communityFeed(level.getServer(),false).getCompound(0).getList("Requests",10).getCompound(0).getInt("Remaining")==5,"partial delivery updates home feed");
        test.assertTrue(board.orders.finishStage(),"finish with open demand");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.DELIVER,id,1,0),"finished stage rejects deliveries");
        test.assertTrue(action(board,builder,BoardTrade.Action.TAKE,id,1,0),"old stock remains collectible");
        restored.load(board.orders.save());
        var archived=restored.save().getList("History",10).getCompound(0);
        test.assertTrue(!restored.hasStage() && archived.getString("Name").equals("Canopy") && !archived.getString("End").isEmpty() && !archived.getString("Start").isEmpty(),"dated stage survives reload");
        test.assertTrue(restored.startStage("Track","") && !restored.startStage("Duplicate",""),"one active stage");
        test.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR);
        test.assertTrue(index.page(query).rows().stream().noneMatch(pin->pin.pos().equals(board.getBlockPos())),"removed board leaves map");
        test.assertTrue(BoardMapIndex.communityFeed(level.getServer(),false).isEmpty(),"removed board leaves home feed");
        test.succeed();
    }
}
