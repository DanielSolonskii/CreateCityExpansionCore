package com.example.examplemod.projectboard;

import java.util.UUID;
import com.example.examplemod.cargo.center.OwnerRef;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.cargo.CargoBlocks;
import com.example.examplemod.cargo.CargoTickerBlockEntity;
import com.simibubi.create.content.logistics.packager.PackagerBlockEntity;
import com.simibubi.create.content.logistics.packagerLink.LogisticallyLinkedBehaviour;
import com.simibubi.create.content.logistics.packagerLink.PackagerLinkBlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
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
        test.assertTrue(!action(board,owner,BoardTrade.Action.CREATE,null,8,2),"unfunded order rejected");
        test.assertTrue(action(board,owner,BoardTrade.Action.FUND,null,0,17),"manual deposit");
        test.assertTrue(action(board,owner,BoardTrade.Action.CREATE,null,8,2),"fully funded order");
        test.assertTrue(!action(board,owner,BoardTrade.Action.CREATE,null,1,2),"cannot double pledge money");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.CREATE,null,8,2),"only owner publishes");
        var id=board.orders.save().getList("Orders",10).getCompound(0).getUUID("Id");
        test.assertTrue(!action(board,owner,BoardTrade.Action.REFUND,null,0,2),"order holds reserve");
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
                && demand.getLong("Price")==2 && demand.getInt("Payable")==8,"dashboard shows guaranteed quantity");
        test.assertTrue(action(board,supplier,BoardTrade.Action.DELIVER,id,3,0),"partial delivery");
        test.assertTrue(accounts.balance(OwnerRef.player(supplier.getUUID()))==6 && supplier.getInventory().getItem(0).getCount()==6,"paid only for three");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.TAKE,id,3,0),"public cannot collect stock");
        test.assertTrue(action(board,builder,BoardTrade.Action.TAKE,id,2,0),"builder collects two");
        var restored=new BoardOrders();
        restored.load(board.orders.save());
        var state=restored.save();
        var order=state.getList("Orders",10).getCompound(0);
        test.assertTrue(state.getLong("Balance")==11 && state.getLong("Reserved")==10 && state.getLong("Materials")==6 && order.getInt("Stock")==1 && order.getInt("Delivered")==3,"persistent independent progress and stock");
        test.assertTrue(action(board,owner,BoardTrade.Action.REFUND,null,0,1) && accounts.balance(OwnerRef.player(owner.getUUID()))==4,"refund free coin");
        board.setChanged();
        test.assertTrue(index.page(query).rows().stream().anyMatch(pin->pin.pos().equals(board.getBlockPos()) && pin.accepting()),"reserved funds still advertised");
        test.assertTrue(BoardMapIndex.communityFeed(level.getServer(),false).getCompound(0).getList("Requests",10).getCompound(0).getInt("Remaining")==5,"partial delivery updates home feed");
        test.assertTrue(board.orders.finishStage(),"finish with open demand");
        test.assertTrue(action(board,owner,BoardTrade.Action.REFUND,null,0,10) && accounts.balance(OwnerRef.player(owner.getUUID()))==14,"closing stage releases remaining coin");
        board.setChanged();
        test.assertTrue(BoardMapIndex.communityFeed(level.getServer(),true).isEmpty(),"finished stage no longer advertised");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.DELIVER,id,1,0),"finished stage rejects deliveries");
        test.assertTrue(action(board,builder,BoardTrade.Action.TAKE,id,1,0),"old stock remains collectible");
        restored.load(board.orders.save());
        var archived=restored.save().getList("History",10).getCompound(0);
        test.assertTrue(!restored.hasStage() && archived.getString("Name").equals("Canopy") && !archived.getString("End").isEmpty() && !archived.getString("Start").isEmpty(),"dated stage survives reload");
        test.assertTrue(restored.startStage("Track","") && !restored.startStage("Duplicate",""),"one active stage");
        test.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR);
        test.assertTrue(index.page(query).rows().stream().noneMatch(pin->pin.pos().equals(board.getBlockPos())),"removed board leaves map");
        test.assertTrue(BoardMapIndex.communityFeed(level.getServer(),false).isEmpty(),"removed board leaves home feed");
        checkLogistics(test,pos,owner,supplier);
        checkProjectTypes(test,pos);
    }

    private static void checkLogistics(GameTestHelper test,BlockPos pos,ServerPlayer owner,ServerPlayer supplier){
        var level=test.getLevel();
        var air=net.minecraft.world.level.block.Blocks.AIR;
        var target=test.absolutePos(pos.below());
        var side=net.minecraft.core.Direction.EAST;
        var bottom=net.minecraft.core.Direction.DOWN;
        var cap=net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK;
        test.setBlock(pos,ProjectBoards.BLOCK.get());
        var board=(BoardEntity)level.getBlockEntity(test.absolutePos(pos));
        board.place(owner);
        test.assertTrue(board.publish(owner,BoardScope.PRIVATE,"Delivery dock","",0) && board.orders.startStage("Build",""),"supply site");
        test.assertTrue(!board.chooseFacility(owner,"STATION",board.revision),"private board not eligible");
        test.assertTrue(!action(board,owner,BoardTrade.Action.SUPPLY,null,8,0),"physical dock required");
        test.setBlock(pos.below(),ProjectDepot.BLOCK.get());
        var input=level.getCapability(cap,target,side);
        var output=level.getCapability(cap,target,bottom);
        var pack=com.simibubi.create.api.packager.unpacking.UnpackingHandler.REGISTRY.get(level.getBlockState(target));
        test.assertTrue(input!=null && output!=null && pack!=null && board.snapshot(owner).getBoolean("Depot"),"registered dock");
        var stack=new ItemStack(Items.GLASS,6);
        test.assertTrue(!action(board,supplier,BoardTrade.Action.SUPPLY,null,8,0) && !action(board,owner,BoardTrade.Action.CREATE,null,8,0),"only manager may request free supply");
        test.assertTrue(action(board,owner,BoardTrade.Action.SUPPLY,null,8,0),"request without budget");
        test.assertTrue(board.orders.publicRequests().isEmpty() && !board.orders.accepting(),"internal demand excluded from public jobs");
        var row=board.orders.save().getList("Orders",10).getCompound(0);
        var id=row.getUUID("Id");
        test.assertTrue(!action(board,supplier,BoardTrade.Action.DELIVER,id,5,0),"manual sales cannot use free requests");
        var wrong=new ItemStack(Items.STONE);
        var named=stack.copy();
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,net.minecraft.network.chat.Component.literal("Keep"));
        var untouched=board.orders.save();
        int rev=board.revision;
        test.assertTrue(input.insertItem(0,wrong,false)==wrong && input.insertItem(0,named,false)==named,"only unmodified requested material");
        test.assertTrue(input.insertItem(0,stack,true).isEmpty() && output.insertItem(0,stack,false)==stack,"input simulation, bottom not an input");
        test.assertTrue(!pack.unpack(level,target,level.getBlockState(target),side,java.util.List.of(stack,wrong),null,false),"reject whole mixed box");
        test.assertTrue(!pack.unpack(level,target,level.getBlockState(target),side,java.util.List.of(stack,stack),null,true),"sum duplicate stacks before acceptance");
        var box=java.util.List.of(stack.copyWithCount(2),stack.copyWithCount(3));
        test.assertTrue(pack.unpack(level,target,level.getBlockState(target),side,box,null,true) && board.revision==rev && board.orders.save().equals(untouched),"simulation has no side effects");
        var machine=target.relative(side);
        level.setBlockAndUpdate(machine,BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:packager")).defaultBlockState()
                .setValue(com.simibubi.create.content.logistics.packager.PackagerBlock.FACING,side));
        var packager=(com.simibubi.create.content.logistics.packager.PackagerBlockEntity)level.getBlockEntity(machine);
        var parcel=com.simibubi.create.content.logistics.box.PackageItem.containing(box);
        test.assertTrue(packager.unwrapBox(parcel,true) && board.revision==rev,"Create packager simulates the real box");
        test.assertTrue(packager.unwrapBox(parcel,false) && board.revision==rev+1,"Create unpack commits once");
        level.setBlockAndUpdate(machine,air.defaultBlockState());
        var left=net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(input,stack,false);
        test.assertTrue(left.getCount()==3 && stack.getCount()==6 && input.insertItem(0,stack,true)==stack,"hopper returns excess and stops");
        row=board.orders.save().getList("Orders",10).getCompound(0);
        test.assertTrue(row.getInt("Automated")==8 && row.getInt("Stock")==8 && row.getInt("Delivered")==8,"shared stock");
        test.assertTrue(input.extractItem(0,8,false).isEmpty() && output.extractItem(0,8,false).isEmpty() && !action(board,supplier,BoardTrade.Action.OUTPUT,null,0,0),"stock private by default");
        test.assertTrue(action(board,owner,BoardTrade.Action.OUTPUT,null,0,0) && output.extractItem(0,2,true).getCount()==2
                && output.extractItem(0,3,false).getCount()==3 && output.getStackInSlot(0).getCount()==5,"opt-in bottom extraction");
        test.setBlock(pos.below(),air);
        test.assertTrue(output.extractItem(0,5,false).isEmpty() && !board.snapshot(owner).getBoolean("Depot"),"stale dock disconnected");
        test.setBlock(pos.below(),ProjectDepot.BLOCK.get());
        test.assertTrue(level.getCapability(cap,target,bottom).extractItem(0,5,false).isEmpty(),"new dock starts locked");
        test.assertTrue(action(board,owner,BoardTrade.Action.TAKE,id,5,0) && !board.orders.hasAssets(),"manual withdrawal uses same stock");
        input=level.getCapability(cap,target,side);
        test.assertTrue(action(board,owner,BoardTrade.Action.FUND,null,0,10) && action(board,owner,BoardTrade.Action.CREATE,null,5,2),"paid demand");
        var paid=board.orders.save().getList("Orders",10).getCompound(0).getUUID("Id");
        test.assertTrue(input.insertItem(0,stack,false)==stack && !action(board,supplier,BoardTrade.Action.INTAKE,paid,0,0),"paid order protected");
        test.assertTrue(action(board,owner,BoardTrade.Action.INTAKE,paid,0,0),"opt in");
        var accounts=EconomyManager.get(level.getServer().overworld()).accounts();
        long wallet=accounts.balance(OwnerRef.player(supplier.getUUID()));
        test.assertTrue(input.insertItem(0,stack.copyWithCount(2),false).isEmpty() && board.orders.free()==4 && board.orders.reserved()==6
                && board.orders.balance()==10 && accounts.balance(OwnerRef.player(supplier.getUUID()))==wallet,"anonymous deliveries release reserve without payment");
        test.assertTrue(action(board,supplier,BoardTrade.Action.DELIVER,paid,1,0) && accounts.balance(OwnerRef.player(supplier.getUUID()))==wallet+2,"manual supplier still paid once");
        var saved=new BoardOrders();saved.load(board.orders.save());
        test.assertTrue(saved.save().equals(board.orders.save()) && saved.depositSupply(stack,true)==2,"logistics survives reload");
        test.assertTrue(board.orders.finishStage() && input.insertItem(0,stack,false)==stack,"closed stage rejects deliveries");
        test.assertTrue(action(board,owner,BoardTrade.Action.TAKE,paid,3,0) && action(board,owner,BoardTrade.Action.REFUND,null,0,8),"recover all stock and balance");
        test.setBlock(pos,air);
        test.setBlock(pos.below(),air);
    }

    private static void checkProjectTypes(GameTestHelper test, BlockPos pos) {
        var level=test.getLevel();
        var server=level.getServer();
        var mayor=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ProjectMayor"));
        var guest=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"ProjectGuest"));
        test.setBlock(pos,ProjectBoards.BLOCK.get());
        var board=(BoardEntity)level.getBlockEntity(test.absolutePos(pos));
        board.place(mayor);
        var query=new BoardMapNetwork.Query(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),-1,null);
        var index=BoardMapIndex.get(level);
        test.assertTrue(index.page(query).rows().stream().noneMatch(p->p.pos().equals(board.getBlockPos())),"draft is private");
        test.assertTrue(!board.publish(mayor,BoardScope.CITY,"Harbor","",0),"claim required");
        test.assertTrue(!board.publish(mayor,BoardScope.SERVER,"Harbor","",0),"operator required");
        var manager=com.example.examplemod.city.CityManager.get(server.overworld());
        var city=manager.createCity("Docklands",mayor.getUUID(),level.dimension().location(),board.getBlockPos());
        test.assertTrue(city!=null && board.snapshot(mayor).getString("AvailableCity").equals("Docklands"),"mayor can publish in city");
        test.assertTrue(!board.publish(guest,BoardScope.CITY,"Harbor","",0),"outsider denied");
        test.assertTrue(board.publish(mayor,BoardScope.CITY,"Harbor","Pier",0),"city published");
        test.assertTrue(!board.publish(mayor,BoardScope.PRIVATE,"Convert","",1),"type locked");
        test.assertTrue(!board.publish(mayor,BoardScope.CITY,"Stale","",0),"stale save rejected");
        test.assertTrue(!board.complete(mayor,1),"cannot archive without work");
        board.orders.startStage("Pier","");
        board.setChanged();
        var pin=index.page(query).rows().stream().filter(p->p.pos().equals(board.getBlockPos())).findFirst().orElseThrow();
        test.assertTrue(pin.scope()==BoardScope.CITY && pin.city().equals("Docklands") && pin.stage().equals("Pier"),"typed map pin");
        var site=pin.pos();
        var route=pin.plan().draft(false,java.util.List.of(site,site.east(125)));
        test.assertTrue("permission".equals(index.edit(guest,site,route)),"visitor cannot overwrite a plan");
        test.assertTrue("ok".equals(index.edit(mayor,site,route)) && "stale".equals(index.edit(mayor,site,route)),"city plan revision");
        var resident=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"Surveyor"));
        city.addMember(resident.getUUID());
        var outline=route.next().draft(true,java.util.List.of(site,site.east(110),site.east(110).south(85),site.south(85)));
        test.assertTrue("ok".equals(index.edit(resident,site,outline)) && !board.manages(resident),"resident can draw outside but cannot manage");
        board.setChanged();
        var restoredAtlas=BoardMapIndex.load(index.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());
        test.assertTrue(restoredAtlas.page(query).rows().stream().anyMatch(p->p.pos().equals(site)
                && p.plan().equals(outline.next())),"plan survives board sync and atlas reload");
        var invalid=outline.next().draft(true,java.util.List.of(site,site.east(10).south(10),site.east(10),site.south(10)));
        test.assertTrue("invalid".equals(index.edit(resident,site,invalid)),"self crossing rejected");
        var neighbour=manager.createCity("Farport",UUID.randomUUID(),level.dimension().location(),site.west(220));
        test.assertTrue(neighbour!=null && "territory".equals(index.edit(mayor,site,outline.next().draft(false,
                java.util.List.of(site,site.west(440))))),"other city's intermediate plot blocks line");
        var erased=outline.next().draft(false,java.util.List.of());
        test.assertTrue("ok".equals(index.edit(mayor,site,erased)) && "stale".equals(index.edit(resident,site,outline)),
                "deleting an outline keeps revision");
        var buf=new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),level.registryAccess());
        try {
            var page=index.page(query);
            BoardMapNetwork.Page.CODEC.encode(buf,page);
            test.assertTrue(page.equals(BoardMapNetwork.Page.CODEC.decode(buf)) && !buf.isReadable(),"map packet round trip");
            var edit=new BoardMapNetwork.Edit(query.nonce(),query.view(),query.world(),site,outline);
            BoardMapNetwork.Edit.CODEC.encode(buf,edit);
            test.assertTrue(edit.equals(BoardMapNetwork.Edit.CODEC.decode(buf)) && !buf.isReadable(),"plan request round trip");
        } finally {buf.release();}
        var accounts=EconomyManager.get(server.overworld()).accounts();
        accounts.credit(OwnerRef.player(mayor.getUUID()),20);
        var treasury=new OwnerRef(OwnerRef.Kind.CITY,city.getId());
        accounts.credit(treasury,50);
        var economy=EconomyManager.get(server.overworld());
        test.assertTrue(!action(board,guest,BoardTrade.Action.FUND,null,0,10),"only finance role may fund");
        test.assertTrue(!board.snapshot(guest).contains("AvailableBudget"),"treasury privacy");
        var accountant=FakePlayerFactory.get(level,new GameProfile(UUID.randomUUID(),"Treasurer"));
        city.addMember(accountant.getUUID(),com.example.examplemod.city.CityMember.Role.TREASURER);
        test.assertTrue(board.snapshot(accountant).getBoolean("Purse") && !board.manages(accountant),"treasurer role separate from manager");
        test.assertTrue(action(board,accountant,BoardTrade.Action.FUND,null,0,10),"treasury deposit");
        test.assertTrue(economy.treasuryEscrow(city.getId())==10 && accounts.balance(treasury)==40 && accounts.balance(OwnerRef.player(mayor.getUUID()))==20,"city funds reserved separately");
        mayor.getInventory().setItem(0,new ItemStack(Items.GLASS));
        test.assertTrue(action(board,mayor,BoardTrade.Action.CREATE,null,2,2),"reserve for city materials");
        var offers=new BoardExchange.Query(UUID.randomUUID(),0,0,6,null,null);
        var orderRows=economy.projects().boards().exchange(guest,offers).getList("Rows",10);
        test.assertTrue(orderRows.size()==1 && orderRows.getCompound(0).getLong("Price")==2
                && orderRows.getCompound(0).getInt("Remaining")==2 && !orderRows.getCompound(0).contains("Balance"),"only funded public offers");
        var orderId=board.orders.save().getList("Orders",10).getCompound(0).getUUID("Id");
        test.assertTrue(!action(board,mayor,BoardTrade.Action.DELIVER,orderId,1,0),"manager cannot buy from self");
        test.assertTrue(!job(board,mayor,BoardTrade.Action.POST,null,7,"Pier"),"jobs cannot spend order funds");
        test.assertTrue(action(board,mayor,BoardTrade.Action.CLOSE,orderId,0,0) && board.orders.free()==10,"closed order releases money");
        test.assertTrue(economy.projects().boards().exchange(guest,offers).getInt("Total")==0,"closed request disappears");
        checkContracts(test,board,mayor,guest,6);
        board.setChanged(); // BoardMenu normally publishes a successful trade to the index.
        test.assertTrue(BoardMapIndex.forProfile(server,guest.getUUID()).stream().anyMatch(e->e.id().equals(board.accountId)
                && e.active() && e.roles()==2),"paid contractor in public profile");
        board.orders.finishStage();
        test.assertTrue(!board.complete(mayor,1),"balance blocks archive");
        test.assertTrue(!action(board,guest,BoardTrade.Action.REFUND,null,0,10),"no one else can withdraw");
        test.assertTrue(action(board,mayor,BoardTrade.Action.REFUND,null,0,4) && accounts.balance(treasury)==44 && economy.treasuryEscrow(city.getId())==0,"treasury refund");
        test.assertTrue(!board.complete(guest,board.revision) && board.complete(mayor,board.revision),"mayor archives");
        test.assertTrue("permission".equals(index.edit(mayor,site,erased.next())),"archive frozen");
        test.assertTrue(!board.publish(mayor,BoardScope.CITY,"Again","",2),"archive immutable");
        var saved=board.saveWithoutMetadata(level.registryAccess());
        var copy=new BoardEntity(board.getBlockPos(),board.getBlockState());
        copy.loadWithComponents(saved,level.registryAccess());
        test.assertTrue(copy.scope==BoardScope.CITY && copy.completed && copy.orders.finishedCount()==1,"archive persists");
        saved.remove("Scope");saved.remove("ProjectCity");saved.remove("Completed");
        copy.loadWithComponents(saved,level.registryAccess());
        test.assertTrue(copy.scope==BoardScope.PRIVATE && !copy.completed && copy.orders.finishedCount()==1,"legacy board");
        checkLegacy(test,board,mayor,guest,treasury);
        checkDevelopment(test,pos,mayor,guest);
        checkMega(test,pos,mayor,guest);
        test.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR);
        test.setBlock(pos,ProjectBoards.BLOCK.get());
        var publicBoard=(BoardEntity)level.getBlockEntity(test.absolutePos(pos));
        publicBoard.place(guest);
        // GameTestServer.getOperatorUserPermissionLevel() returns 0 even after op().
        server.getPlayerList().getOps().add(new net.minecraft.server.players.ServerOpListEntry(guest.getGameProfile(),2,false));
        try {
            test.assertTrue(guest.hasPermissions(2),"test operator has level 2");
            test.assertTrue(publicBoard.publish(guest,BoardScope.SERVER,"Express","",0),"operator publishes");
            test.assertTrue(publicBoard.chooseFacility(guest,"STATION",publicBoard.revision),"operator selects a service");
            test.assertTrue(!publicBoard.manages(mayor),"mayor cannot run server project");
            var projects=economy.projects();
            long available=projects.serverAvailable(), issued=projects.serverIssued();
            publicBoard.orders.startStage("Station","");
            test.assertTrue(!action(publicBoard,guest,BoardTrade.Action.FUND,null,0,available+1),"lifetime cap");
            test.assertTrue(action(publicBoard,guest,BoardTrade.Action.FUND,null,0,100) && projects.serverAvailable()==available-100,"server reserve");
            checkContracts(test,publicBoard,guest,mayor,75);
            test.assertTrue(projects.serverIssued()==issued+75 && projects.serverAvailable()==available-100,"reserve converted to issuance");
            var afterReload=new EconomyManager().projects();
            afterReload.load(projects.save());
            test.assertTrue(afterReload.serverIssued()==issued+75 && afterReload.serverAvailable()==available-100,"server cap survives reload");
            test.assertTrue(action(publicBoard,guest,BoardTrade.Action.REFUND,null,0,25) && projects.serverAvailable()==available-75,"only unused capacity released");
            var restored=new BoardEntity(publicBoard.getBlockPos(),publicBoard.getBlockState());
            restored.loadWithComponents(publicBoard.saveWithoutMetadata(level.registryAccess()),level.registryAccess());
            test.assertTrue(restored.scope==BoardScope.SERVER && restored.title.equals("Express"),"server board persisted");
        } finally {server.getPlayerList().deop(guest.getGameProfile());}
        test.assertTrue(!publicBoard.manages(guest),"revoked operator cannot edit");
        test.setBlock(pos,Blocks.AIR);
        test.setBlock(pos.below(),ProjectDepot.BLOCK.get());
        test.setBlock(pos,ProjectBoards.BLOCK.get());
        checkMixedSupply(test,(BoardEntity)level.getBlockEntity(site),mayor,guest);
    }

    private static void checkMixedSupply(GameTestHelper test,BoardEntity board,ServerPlayer mayor,ServerPlayer supplier){
        var level=test.getLevel();
        var depot=board.getBlockPos().below();
        board.place(mayor);
        mayor.setPos(net.minecraft.world.phys.Vec3.atCenterOf(board.getBlockPos().south()));
        test.assertTrue(board.publish(mayor,BoardScope.CITY,"Glass roof","",0) && board.orders.startStage("Roof",""),"split site");
        test.assertTrue(action(board,mayor,BoardTrade.Action.FUND,null,0,8),"fund shortfall");
        mayor.getInventory().setItem(0,new ItemStack(Items.GLASS));
        var tickerPos=depot.south();
        var tickerBlock=CargoBlocks.TICKER.get();
        level.setBlockAndUpdate(tickerPos,tickerBlock.defaultBlockState());
        tickerBlock.setPlacedBy(level,tickerPos,level.getBlockState(tickerPos),mayor,new ItemStack(tickerBlock));
        var ticker=(CargoTickerBlockEntity)level.getBlockEntity(tickerPos);
        var pack=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:packager"))
                .defaultBlockState().setValue(BlockStateProperties.FACING,Direction.EAST);
        var source=depot.east(4);
        level.setBlockAndUpdate(source.west(),Blocks.BARREL.defaultBlockState());
        var barrel=(net.minecraft.world.level.block.entity.BarrelBlockEntity)level.getBlockEntity(source.west());
        barrel.setItem(0,new ItemStack(Items.GLASS,6));
        level.setBlockAndUpdate(source,pack);
        level.setBlockAndUpdate(depot.east(),pack);
        var sender=(PackagerBlockEntity)level.getBlockEntity(source);
        var receiver=(PackagerBlockEntity)level.getBlockEntity(depot.east());
        var link=BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:stock_link"));
        level.setBlockAndUpdate(source.above(),link.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE,
                net.minecraft.world.level.block.state.properties.AttachFace.FLOOR));
        var entity=(PackagerLinkBlockEntity)level.getBlockEntity(source.above());
        LogisticallyLinkedBehaviour.remove(entity.behaviour);
        entity.behaviour.freqId=ticker.behaviour.freqId;
        LogisticallyLinkedBehaviour.keepAlive(entity.behaviour);
        test.startSequence().thenIdle(12).thenExecute(()->{
            test.assertTrue(!action(board,mayor,BoardTrade.Action.MIXED,null,11,2) && board.orders.reserved()==0
                    && barrel.getItem(0).getCount()==6,"reject before dispatch if remainder costs too much");
            test.assertTrue(action(board,mayor,BoardTrade.Action.MIXED,null,10,2),"split using stock ticker");
            var requests=board.orders.exchangeRows(0,supplier.getUUID());
            test.assertTrue(requests.size()==1 && requests.getCompound(0).getInt("Remaining")==4
                    && board.orders.reserved()==8 && board.orders.free()==0,"only four units listed");
        }).thenWaitUntil(()->test.assertTrue(!sender.inventory.extractItem(0,1,true).isEmpty(),"Create packed six items"))
          .thenExecute(()->{
            var box=sender.inventory.extractItem(0,1,false);
            test.assertTrue(receiver.unwrapBox(box,false),"Create unpacked into site depot");
            var rows=board.orders.display().getList("Orders",10);
            test.assertTrue(rows.getCompound(0).getInt("Automated")==6 && rows.getCompound(1).getInt("Delivered")==0
                    && board.orders.reserved()==8,"physical receipt does not spend the public reserve");
            supplier.getInventory().setItem(0,new ItemStack(Items.GLASS,4));
            test.assertTrue(action(board,supplier,BoardTrade.Action.DELIVER,rows.getCompound(1).getUUID("Id"),4,0)
                    && board.orders.balance()==0 && board.orders.exchangeRows(0,supplier.getUUID()).isEmpty(),"paid balance supplied by player");
        }).thenSucceed();
    }

    private static void checkMega(GameTestHelper test,BlockPos pos,ServerPlayer mayor,ServerPlayer visitor){
        var level=test.getLevel();
        var server=level.getServer();
        var original=visitor.position();
        for(var type:BoardFacility.values()){
            if(!type.large())continue;
            test.setBlock(pos,net.minecraft.world.level.block.Blocks.AIR);
            test.setBlock(pos.below(),ProjectDepot.BLOCK.get());
            test.setBlock(pos,ProjectBoards.BLOCK.get());
            var board=(BoardEntity)level.getBlockEntity(test.absolutePos(pos));
            board.place(mayor);
            test.assertTrue(BoardMapIndex.forProfile(server,mayor.getUUID()).stream().noneMatch(e->e.id().equals(board.accountId)),"draft stays private");
            test.assertTrue(board.publish(mayor,BoardScope.CITY,"Central","",0) && board.chooseFacility(mayor,type.name(),1),"large design");
            test.assertTrue(BoardMapIndex.communityFeed(server,false).getCompound(0).getString("Facility").equals(type.name())
                    && BoardMapIndex.communityFeed(server,true).isEmpty(),"visible without purchase reminders");
            var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                    board.getBlockPos().below(),net.minecraft.core.Direction.EAST);
            for(int i=0;i<type.count();i++){
                var goal=type.step(i);
                test.assertTrue(!board.complete(mayor,board.revision) && board.orders.startStage("Build "+i,""),"ordered phases");
                if(i==0){
                    test.assertTrue(action(board,mayor,BoardTrade.Action.FUND,null,0,1),"finance one delivery");
                    var key=BuiltInRegistries.ITEM.getKey(goal.item());
                    var plan=new BoardTrade.Request(0,0,BoardTrade.Action.CREATE,null,1,1,-1,key);
                    var wrong=new BoardTrade.Request(0,0,BoardTrade.Action.CREATE,null,1,1,-1,BuiltInRegistries.ITEM.getKey(Items.DIRT));
                    test.assertTrue(!board.orders.apply(wrong,board,mayor) && board.orders.apply(plan,board,mayor),"plan accepts only phase material");
                    test.assertTrue(board.orders.display().getInt("Unrequested")==goal.amount()-1,"subtract orders from requested quantity");
                    visitor.getInventory().setItem(0,new ItemStack(goal.item()));
                    var id=board.orders.save().getList("Orders",10).getCompound(0).getUUID("Id");
                    test.assertTrue(action(board,visitor,BoardTrade.Action.DELIVER,id,1,0) && action(board,mayor,BoardTrade.Action.TAKE,id,1,0),"paid sample");
                    board.setChanged();
                    test.assertTrue(BoardMapIndex.forProfile(server,visitor.getUUID()).stream().anyMatch(e->e.id().equals(board.accountId)
                            && e.active() && e.roles()==8) && !board.snapshot(visitor).getCompound("Trade").contains("Credits"),"supplier credit and board privacy");
                }
                mayor.getInventory().setItem(0,new ItemStack(goal.item()));
                var request=new BoardTrade.Request(0,0,BoardTrade.Action.SUPPLY,null,goal.amount()+1,0,0,BuiltInRegistries.ITEM.getKey(goal.item()));
                test.assertTrue(board.orders.apply(request,board,mayor),"construction supply order");
                test.assertTrue(!board.orders.apply(new BoardTrade.Request(0,0,BoardTrade.Action.SUPPLY,null,1,0,-1,
                        BuiltInRegistries.ITEM.getKey(goal.item())),board,mayor),"no duplicate plan request");
                int previous=i==0?1:0;
                for(int n=goal.amount()-1-previous;n>0;n-=64)input.insertItem(0,new ItemStack(goal.item(),Math.min(n,64)),false);
                test.assertTrue(!board.orders.finishStage() && board.orders.supplied()==goal.amount()-1,"no partial consumption");
                input.insertItem(0,new ItemStack(goal.item(),2),false);
                test.assertTrue(board.orders.finishStage() && !board.orders.finishStage() && !board.chooseFacility(mayor,"NONE",board.revision),"locked milestone");
                var copy=new BoardOrders();copy.load(board.orders.save());
                test.assertTrue(copy.milestones==i+1 && copy.progress()==100*(i+1)/type.count() && !copy.readyToComplete(),"restored phase and excess");
                var surplus=copy.save().getList("Orders",10).getCompound(0);
                mayor.getInventory().clearContent();
                test.assertTrue(surplus.getInt("Stock")==goal.amount()+1-previous
                        && action(board,mayor,BoardTrade.Action.TAKE,surplus.getUUID("Id"),goal.amount()+1,0)
                        && !board.orders.hasAssets(),"all phase materials available for building");
            }
            test.assertTrue(!board.orders.startStage("Extra","") && board.complete(mayor,board.revision),"open large facility");
            visitor.setPos(net.minecraft.world.phys.Vec3.atCenterOf(board.getBlockPos()));
            test.assertTrue(visitor.getActiveEffects().isEmpty(),"no project effects");
            test.assertTrue(BoardMapIndex.forProfile(server,mayor.getUUID()).stream().anyMatch(e->e.id().equals(board.accountId)
                    && !e.active() && e.roles()==1 && e.progress()==100 && e.site()==board.getBlockPos().asLong()),"profile archive");
            test.assertTrue(BoardMapIndex.communityFeed(server,false).isEmpty(),"commissioned project removed from work feed");
            var saved=BoardMapIndex.get(level).save(new net.minecraft.nbt.CompoundTag(),level.registryAccess());
            var restored=BoardMapIndex.load(saved,level.registryAccess());
            test.assertTrue(restored.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()).equals(saved),"index round trip including credits");
            var query=new BoardMapNetwork.Query(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),-1,null);
            var pin=restored.page(query).rows().stream().filter(p->p.pos().equals(board.getBlockPos())).findFirst().orElseThrow();
            test.assertTrue(pin.completed() && pin.author().equals(mayor.getUUID()) && pin.progress()==100,"restored atlas marker");
        }
        visitor.setPos(original);
        test.setBlock(pos.below(),net.minecraft.world.level.block.Blocks.AIR);
    }

    private static void checkDevelopment(GameTestHelper test,BlockPos pos,ServerPlayer mayor,ServerPlayer visitor){
        var level=test.getLevel();
        var air=net.minecraft.world.level.block.Blocks.AIR;
        var registry=level.registryAccess();
        var original=visitor.position();
        var index=BoardMapIndex.get(level);
        var query=new BoardMapNetwork.Query(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),-1,null);
        for(var type:new BoardFacility[]{BoardFacility.STATION,BoardFacility.WORKSHOP,BoardFacility.LIGHTHOUSE}){
            test.setBlock(pos,air);
            test.setBlock(pos.below(),ProjectDepot.BLOCK.get());
            test.setBlock(pos,ProjectBoards.BLOCK.get());
            var board=(BoardEntity)level.getBlockEntity(test.absolutePos(pos));
            board.place(mayor);
            test.assertTrue(board.publish(mayor,BoardScope.CITY,"Public works","",0),"publish civic facility");
            test.assertTrue(!board.chooseFacility(visitor,type.name(),1) && !board.chooseFacility(mayor,"UNKNOWN",1)
                    && !board.chooseFacility(mayor,type.name(),0),"authority, invalid choice and stale revision");
            test.assertTrue(board.chooseFacility(mayor,type.name(),1) && board.orders.startStage("Build",""),"select development");
            mayor.getInventory().setItem(0,new ItemStack(type.material));
            var request=new BoardTrade.Request(0,0,BoardTrade.Action.SUPPLY,null,type.amount+1,0,0,BuiltInRegistries.ITEM.getKey(type.material));
            var mixed=new BoardTrade.Request(0,0,BoardTrade.Action.MIXED,null,type.amount,1,-1,BuiltInRegistries.ITEM.getKey(type.material));
            test.assertTrue(board.orders.display().getInt("Unrequested")==type.amount && !board.orders.apply(mixed,board,mayor)
                    && board.orders.reserved()==0 && board.orders.display().getList("Orders",10).isEmpty(),"no ticker means no split or reserve");
            test.assertTrue(board.orders.apply(request,board,mayor),"order commissioning material");
            var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                    board.getBlockPos().below(),net.minecraft.core.Direction.EAST);
            input.insertItem(0,new ItemStack(type.material,type.amount-1),false);
            test.assertTrue(!board.complete(mayor,board.revision),"unfinished work blocked");
            test.assertTrue(board.orders.finishStage() && !board.complete(mayor,board.revision)
                    && board.orders.supplied()==type.amount-1,"shortage preserves stock");
            board.orders.startStage("Install","");
            test.assertTrue(board.orders.apply(request,board,mayor),"second stage");
            input.insertItem(0,new ItemStack(type.material,2),false);
            test.assertTrue(board.orders.finishStage() && !board.complete(mayor,board.revision)
                    && board.orders.supplied()==type.amount+1,"extra stock is never consumed");
            mayor.getInventory().clearContent();
            var legacyData=board.orders.save();
            legacyData.remove("Received");
            var migrated=new BoardOrders();migrated.load(legacyData);
            test.assertTrue(migrated.supplied()==type.amount+1,"legacy receipts migrated once");
            for(var raw:board.orders.save().getList("Orders",10)){
                var row=(net.minecraft.nbt.CompoundTag)raw;
                test.assertTrue(action(board,mayor,BoardTrade.Action.TAKE,row.getUUID("Id"),row.getInt("Stock"),0),"withdraw materials");
            }
            var restoredOrders=new BoardOrders();restoredOrders.load(board.orders.save());
            test.assertTrue(restoredOrders.readyToComplete() && restoredOrders.supplied()==type.amount+1,"withdrawals persist across reload");
            var stale=board.saveWithoutMetadata(registry);
            test.assertTrue(!board.complete(visitor,board.revision) && !board.complete(mayor,board.revision-1)
                    && board.complete(mayor,board.revision) && !board.complete(mayor,board.revision),"commission once");
            test.assertTrue(!board.orders.hasAssets() && board.orders.commissioned && !board.chooseFacility(mayor,"NONE",board.revision),"stock recovered, choice locked");
            var copy=new BoardEntity(board.getBlockPos(),board.getBlockState());
            copy.setLevel(level);copy.loadWithComponents(stale,registry);copy.onLoad();
            test.assertTrue(copy.completed && copy.orders.commissioned && !copy.orders.hasAssets(),"stale block cannot restore material");
            var pin=index.page(query).rows().stream().filter(p->p.pos().equals(board.getBlockPos())).findFirst().orElseThrow();
            test.assertTrue(pin.completed() && pin.facility()==type,"facility visible in atlas");
            test.assertTrue(visitor.getActiveEffects().isEmpty(),"no effect on completion");
        }
        visitor.setPos(original);
        test.setBlock(pos.below(),air);
    }

    private static void checkLegacy(GameTestHelper test,BoardEntity board,ServerPlayer mayor,ServerPlayer author,OwnerRef treasury){
        var level=test.getLevel();
        var old=board.saveWithoutMetadata(level.registryAccess());
        old.remove("BoardAccount");old.remove("LedgerLinked");old.remove("Completed");
        old.putUUID("Owner",author.getUUID());
        var purse=new net.minecraft.nbt.CompoundTag();
        purse.putLong("Balance",9);old.put("Trade",purse);
        var migrated=new BoardEntity(board.getBlockPos(),board.getBlockState());
        migrated.setLevel(level);
        migrated.loadWithComponents(old,level.registryAccess());
        migrated.onLoad();
        var economy=EconomyManager.get(level.getServer().overworld());
        var accounts=economy.accounts();
        long wallet=accounts.balance(OwnerRef.player(author.getUUID())),city=accounts.balance(treasury);
        test.assertTrue(migrated.orders.legacy() && !action(migrated,mayor,BoardTrade.Action.FUND,null,0,1),"legacy deposit isolated");
        test.assertTrue(action(migrated,mayor,BoardTrade.Action.REFUND,null,0,4) && migrated.orders.legacy(),"partial migration");
        test.assertTrue(action(migrated,author,BoardTrade.Action.REFUND,null,0,5) && !migrated.orders.legacy(),"old owner can finish refund");
        test.assertTrue(accounts.balance(OwnerRef.player(author.getUUID()))==wallet+9 && accounts.balance(treasury)==city,"refund never changes recipient");
        var stale=new BoardEntity(board.getBlockPos(),board.getBlockState());
        stale.setLevel(level);stale.loadWithComponents(old,level.registryAccess());stale.onLoad();
        test.assertTrue(!action(stale,author,BoardTrade.Action.REFUND,null,0,9),"stale world cache cannot refund twice");
        test.assertTrue(economy.projects().boards().removeEmpty(migrated),"clean migrated account");
    }

    private static boolean job(BoardEntity board,ServerPlayer actor,BoardTrade.Action action,UUID id,long wage,String note){
        return board.orders.apply(new BoardTrade.Request(0,0,action,id,0,wage,-1,null,note),board,actor);
    }

    private static void checkContracts(GameTestHelper test,BoardEntity board,ServerPlayer manager,ServerPlayer worker,long wage){
        var economy=EconomyManager.get(test.getLevel().getServer().overworld());
        long before=economy.accounts().balance(OwnerRef.player(worker.getUUID()));
        test.assertTrue(!job(board,worker,BoardTrade.Action.POST,null,wage,"Pier"),"guest cannot spend funds");
        test.assertTrue(job(board,manager,BoardTrade.Action.POST,null,wage,"Pier"),"post work");
        test.assertTrue(!job(board,manager,BoardTrade.Action.POST,null,wage,"Extra"),"no double reservation");
        var id=board.orders.save().getList("Jobs",10).getCompound(0).getUUID("Id");
        test.assertTrue(board.orders.openings()==1 && !board.orders.finishStage(),"open job blocks end of stage");
        test.assertTrue(!action(board,manager,BoardTrade.Action.CLAIM,id,0,0),"manager cannot self-assign");
        test.assertTrue(action(board,worker,BoardTrade.Action.CLAIM,id,0,0) && !board.members.containsKey(worker.getUUID()),"claim independent of membership");
        test.assertTrue(action(board,worker,BoardTrade.Action.RELEASE,id,0,0),"worker may release");
        var ledger=economy.projects().boards();
        var open=new BoardExchange.Query(UUID.randomUUID(),1,0,5,null,null);
        var claim=new BoardExchange.Query(UUID.randomUUID(),1,0,5,board.accountId,id);
        var mine=new BoardExchange.Query(UUID.randomUUID(),2,0,5,null,null);
        var offer=ledger.exchange(worker,open).getList("Rows",10).getCompound(0);
        test.assertTrue(offer.getLong("Price")==wage && !offer.contains("Worker") && !offer.contains("Note"),"public contract");
        test.assertTrue("own".equals(ledger.exchange(manager,claim).getString("Result")),"no remote self assignment");
        var competitor=FakePlayerFactory.get(test.getLevel(),new GameProfile(UUID.randomUUID(),"OtherWorker"));
        test.assertTrue("taken".equals(ledger.exchange(worker,claim).getString("Result"))
                && "stale".equals(ledger.exchange(competitor,claim).getString("Result"))
                && "stale".equals(ledger.exchange(worker,claim).getString("Result")),"claim once via trade");
        test.assertTrue(ledger.exchange(worker,open).getInt("Total")==0 && ledger.exchange(manager,mine).getInt("Total")==0
                && ledger.exchange(worker,mine).getInt("Total")==1,"worker-only assignment");
        test.assertTrue(!action(board,manager,BoardTrade.Action.PAY,id,0,0),"review required");
        test.assertTrue(action(board,worker,BoardTrade.Action.SUBMIT,id,0,0),"request review");
        test.assertTrue(!action(board,worker,BoardTrade.Action.PAY,id,0,0) && !job(board,manager,BoardTrade.Action.CANCEL,id,0,"cancel"),"review protected");
        test.assertTrue(!action(board,manager,BoardTrade.Action.RETURN,id,0,0) && job(board,manager,BoardTrade.Action.RETURN,id,0,"Fix roof"),"reason required");
        test.assertTrue(action(board,worker,BoardTrade.Action.SUBMIT,id,0,0),"submit again");
        var recovered=new BoardLedger();
        recovered.load(economy.projects().boards().save());
        var copy=new BoardEntity(board.getBlockPos(),board.getBlockState());
        copy.setLevel(test.getLevel());
        var nbt=board.saveWithoutMetadata(test.getLevel().registryAccess());
        nbt.remove("Trade");
        copy.loadWithComponents(nbt,test.getLevel().registryAccess());
        test.assertTrue(recovered.attach(copy,false) && copy.orders.save().equals(board.orders.save()),"ledger restores stale chunk cache");
        test.assertTrue(action(board,manager,BoardTrade.Action.PAY,id,0,0) && !action(board,manager,BoardTrade.Action.PAY,id,0,0),"pay exactly once");
        test.assertTrue(economy.accounts().balance(OwnerRef.player(worker.getUUID()))==before+wage && board.orders.save().getLong("Wages")==wage,"salary credited");
        test.assertTrue(job(board,manager,BoardTrade.Action.POST,null,1,"Extra"),"post another job");
        var extra=board.orders.save().getList("Jobs",10).getCompound(1).getUUID("Id");
        test.assertTrue(action(board,manager,BoardTrade.Action.CANCEL,extra,0,0) && board.orders.reserved()==0,"cancel releases reserve");
    }
}
