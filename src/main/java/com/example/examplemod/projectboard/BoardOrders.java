package com.example.examplemod.projectboard;

import java.util.LinkedHashMap;
import java.util.UUID;
import com.example.examplemod.cargo.center.OwnerRef;
import com.example.examplemod.economy.EconomyManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.network.chat.Component;

/** Reserve the full outstanding cost of each new order and contract. */
public final class BoardOrders {
    static final int MAX_ORDERS=32;
    private static final class Order {
        final UUID id;
        final Item item;
        final int quantity;
        final long price;
        int delivered, stock, automated;
        boolean closed, guaranteed, intake;
        int stage;
        Order(UUID id, Item item, int quantity, long price) {
            this.id=id;this.item=item;this.quantity=quantity;this.price=price;
        }
    }
    private final LinkedHashMap<UUID,Order> orders=new LinkedHashMap<>();
    private long balance, materials, wages;
    private boolean legacy;
    BoardFacility facility=BoardFacility.NONE;
    boolean commissioned;
    int milestones;
    final LinkedHashMap<UUID,Integer> credits=new LinkedHashMap<>();
    private final BoardContracts jobs=new BoardContracts();

    long balance(){return balance;}
    boolean legacy(){return legacy;}
    int openings(){return jobs.openings();}
    private long commitment(Order o){
        return o.closed || !o.guaranteed?0:Math.multiplyExact(o.quantity-o.delivered,o.price);
    }
    long reserved(){
        long amount=jobs.reserved();
        for(var order:orders.values())amount=Math.addExact(amount,commitment(order));
        return amount;
    }
    long free(){return balance-reserved();}
    private long payable(Order o){return legacy?0:o.guaranteed?commitment(o):free();}

    private CompoundTag stage=new CompoundTag();
    private ListTag history=new ListTag();

    boolean hasStage(){return !stage.isEmpty();}
    String stageName(){return stage.getString("Name");}
    int finishedCount(){return history.size();}
    boolean startStage(String name,String details){
        if(hasStage() || name.isBlank() || commissioned || built())return false;
        stage.putString("Name",name.strip());
        stage.putString("Details",details.strip());
        stage.putString("Start",java.time.LocalDate.now().toString());
        return true;
    }
    boolean finishStage(){
        if(!hasStage() || jobs.reserved()!=0 || built())return false;
        if(facility.large()){
            if(supplied()<goal().amount())return false;
            stage.putInt("Milestone",++milestones);
        }
        stage.putString("End",java.time.LocalDate.now().toString());
        history.add(stage);
        stage=new CompoundTag();
        for(var order:orders.values()) order.closed=true;
        orders.values().removeIf(order->order.stock==0);
        return true;
    }

    boolean hasAssets(){return balance>0 || orders.values().stream().anyMatch(o->o.stock>0);}

    boolean built(){return facility.large() && milestones==facility.count();}
    private int unrequested(){
        if(facility==BoardFacility.NONE || built() || !hasStage())return 0;
        var goal=goal();
        long missing=goal.amount()-supplied();
        for(var order:orders.values()){
            if(!order.closed && order.item==goal.item())missing-=order.quantity-order.delivered;
        }
        return (int)Math.max(0,missing);
    }
    int progress(){
        if(!facility.large())return 0;
        if(built())return 100;
        int cost=facility.step(milestones).amount();
        return (int)((100L*milestones+Math.min(99,100L*supplied()/cost))/facility.count());
    }
    // Construction progress survives withdrawal, hopper extraction and pruning of spent orders.
    private final java.util.Map<Item,Long> received=new LinkedHashMap<>();
    private BoardFacility.Step goal(){
        return facility.large()?facility.step(milestones):new BoardFacility.Step(facility.material,facility.amount);
    }
    private void recordReceipt(Item item,long count){
        if(count<=0)return;
        for(var type:BoardFacility.values()){
            if(type==BoardFacility.NONE)continue;
            for(int i=0;i<Math.max(1,type.count());i++){
                if(item==(type.large()?type.step(i).item():type.material)){
                    received.merge(item,count,Math::addExact);
                    return;
                }
            }
        }
    }
    long supplied(){
        if(facility==BoardFacility.NONE || built())return 0;
        return commissioned?facility.amount:received.getOrDefault(goal().item(),0L);
    }

    boolean readyToComplete(){
        if(hasStage() || history.isEmpty() || hasAssets() || commissioned)return false;
        return facility.large()?built():supplied()>=facility.amount;
    }

    boolean commission(){
        if(!readyToComplete())return false;
        commissioned=facility!=BoardFacility.NONE;
        return true;
    }

    ListTag exchangeRows(int tab,UUID viewer){
        if(tab!=0)return jobs.exchangeRows(tab==2,viewer);
        var rows=new ListTag();
        for(var o:orders.values()){
            if(!o.guaranteed || o.closed || o.price<=0 || o.delivered>=o.quantity)continue;
            var row=new CompoundTag();
            row.putString("Item",BuiltInRegistries.ITEM.getKey(o.item).toString());
            row.putInt("Remaining",o.quantity-o.delivered);
            row.putLong("Price",o.price);
            rows.add(row);
        }
        return rows;
    }

    ListTag publicRequests(){
        var rows=new ListTag();
        for(var order:orders.values()){
            if(order.closed || order.price==0 || order.delivered>=order.quantity)continue;
            var row=new CompoundTag();
            row.putString("Item",BuiltInRegistries.ITEM.getKey(order.item).toString());
            row.putInt("Remaining",order.quantity-order.delivered);
            row.putLong("Price",order.price);
            row.putInt("Payable",(int)Math.min(order.quantity-order.delivered,payable(order)/order.price));
            rows.add(row);
        }
        return rows;
    }
    boolean accepting(){
        return orders.values().stream().anyMatch(o->!o.closed && o.price>0 && o.delivered<o.quantity && o.price<=payable(o));
    }
    CompoundTag save(){
        var data=display();
        var totals=new CompoundTag();
        received.forEach((item,n)->totals.putLong(BuiltInRegistries.ITEM.getKey(item).toString(),n));
        data.put("Received",totals);
        var roles=new CompoundTag();
        credits.forEach((id,flags)->roles.putInt(id.toString(),flags));
        data.put("Credits",roles);
        return data;
    }
    CompoundTag display(){
        var data=new CompoundTag();
        data.putLong("Balance",balance);
        data.putString("Facility",facility.name());
        data.putInt("Milestones",milestones);
        data.putInt("Progress",progress());
        data.putInt("Unrequested",unrequested());
        data.putBoolean("Commissioned",commissioned);
        data.putLong("Supplied",supplied());
        data.putBoolean("ReadyToComplete",readyToComplete());
        data.putInt("BudgetVersion",1);
        data.putBoolean("LegacyRefund",legacy);
        data.putLong("Free",free());
        data.putLong("Reserved",reserved());
        data.putLong("Materials",materials);
        data.putLong("Wages",wages);
        data.putLong("JobReserve",jobs.reserved());
        data.put("Jobs",jobs.save());
        data.put("Stage",stage.copy());
        data.put("History",history.copy());
        var rows=new ListTag();
        for(var order:orders.values()){
            var row=new CompoundTag();
            row.putUUID("Id",order.id);
            row.putBoolean("Guaranteed",order.guaranteed);
            row.putBoolean("Supply",order.price==0);
            row.putBoolean("Intake",order.intake);
            row.putInt("Automated",order.automated);
            row.putLong("PayableCR",payable(order));
            row.putInt("StageIndex",order.stage);
            row.putString("Item",BuiltInRegistries.ITEM.getKey(order.item).toString());
            row.putInt("Quantity",order.quantity);row.putLong("Price",order.price);
            row.putInt("Delivered",order.delivered);row.putInt("Stock",order.stock);
            row.putBoolean("Closed",order.closed);rows.add(row);
        }
        data.put("Orders",rows);
        return data;
    }
    void load(CompoundTag data){
        stage=data.getCompound("Stage").copy();
        history=data.getList("History",Tag.TAG_COMPOUND).copy();
        if(!data.contains("Stage") && !data.getList("Orders",Tag.TAG_COMPOUND).isEmpty()) stage.putBoolean("Legacy",true);
        balance=data.getLong("Balance");
        facility=BoardFacility.read(data.getString("Facility"));
        milestones=data.getInt("Milestones");
        if(milestones<0 || milestones>facility.count() || milestones>history.size())
            throw new IllegalStateException("Invalid construction progress");
        credits.clear();
        var roles=data.getCompound("Credits");
        for(String key:roles.getAllKeys())credits.put(UUID.fromString(key),roles.getInt(key));
        for(var raw:data.getList("Jobs",Tag.TAG_COMPOUND)){
            var job=(CompoundTag)raw;
            if(job.hasUUID("Worker") && "PAID".equals(job.getString("Status")))credit(job.getUUID("Worker"),true);
        }
        commissioned=data.getBoolean("Commissioned");
        if(data.contains("BudgetVersion") && data.getInt("BudgetVersion")!=1)
            throw new IllegalStateException("Unsupported construction budget");
        legacy=balance>0 && (!data.contains("BudgetVersion") || data.getBoolean("LegacyRefund"));
        materials=data.getLong("Materials");
        wages=data.getLong("Wages");
        jobs.load(data.getList("Jobs",Tag.TAG_COMPOUND),history.size(),hasStage());
        orders.clear();
        received.clear();
        var totals=data.getCompound("Received");
        for(String key:totals.getAllKeys())recordReceipt(BuiltInRegistries.ITEM.get(ResourceLocation.parse(key)),totals.getLong(key));
        for(var raw:data.getList("Orders",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            var order=new Order(row.getUUID("Id"),BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.getString("Item"))),row.getInt("Quantity"),row.getLong("Price"));
            order.delivered=row.getInt("Delivered");order.stock=row.getInt("Stock");order.closed=row.getBoolean("Closed");
            if(!data.contains("Received"))recordReceipt(order.item,order.delivered);
            order.stage=row.getInt("StageIndex");
            order.guaranteed=row.getBoolean("Guaranteed");
            order.intake=row.getBoolean("Intake");
            order.automated=row.getInt("Automated");
            if(order.quantity<=0 || order.price<0 || (order.price==0)!=row.getBoolean("Supply")
                    || order.automated<0 || order.automated>order.delivered || order.delivered<0 || order.delivered>order.quantity
                    || order.stock<0 || order.stock>order.delivered || orders.putIfAbsent(order.id,order)!=null)
                throw new IllegalStateException("Invalid construction order");
        }
        if(commissioned && (facility==BoardFacility.NONE || hasStage() || history.isEmpty() || hasAssets() || facility.large() && !built()))
            throw new IllegalStateException("Invalid commissioned project");
        if(balance<0 || materials<0 || wages<0 || reserved()>balance || legacy && reserved()!=0)
            throw new IllegalStateException("Invalid construction budget");
    }
    // Automation has no authenticated supplier. A delivery releases the corresponding
    // reserve without spending the balance or issuing currency.
    private boolean wanted(Order order, ItemStack stack){
        return order.intake && !order.closed && order.stage==history.size() && order.delivered<order.quantity
                && matches(stack,order.item);
    }

    int depositSupply(ItemStack stack,boolean simulate){
        if(stack.isEmpty() || !hasStage() || legacy)return 0;
        int left=stack.getCount();
        for(var order:orders.values()){
            if(!wanted(order,stack))continue;
            int n=Math.min(left,order.quantity-order.delivered);
            if(!simulate){
                order.delivered+=n;
                order.stock+=n;
                order.automated+=n;
                recordReceipt(order.item,n);
            }
            left-=n;
            if(left==0)break;
        }
        return stack.getCount()-left;
    }

    // Validate the entire box, including repeated stacks, before accepting any of it.
    boolean unpack(java.util.List<ItemStack> stacks,boolean simulate){
        if(stacks.size()>9 || !hasStage() || legacy)return false;
        var totals=new LinkedHashMap<Item,Integer>();
        for(var stack:stacks){
            if(stack.isEmpty())continue;
            if(!matches(stack,stack.getItem()) || stack.getCount()>stack.getMaxStackSize())return false;
            totals.merge(stack.getItem(),stack.getCount(),Integer::sum);
        }
        if(totals.isEmpty())return false;
        for(var entry:totals.entrySet()){
            if(depositSupply(new ItemStack(entry.getKey(),entry.getValue()),true)!=entry.getValue())return false;
        }
        if(!simulate)for(var stack:stacks)depositSupply(stack,false);
        return true;
    }

    ItemStack dispense(int slot,int amount,boolean simulate){
        if(slot<0 || slot>=orders.size() || amount<=0 || legacy)return ItemStack.EMPTY;
        for(var order:orders.values()){
            if(slot--!=0)continue;
            if(order.stock==0)return ItemStack.EMPTY;
            var stack=new ItemStack(order.item);
            int n=Math.min(amount,Math.min(order.stock,stack.getMaxStackSize()));
            if(!simulate){
                order.stock-=n;
                if(order.stock==0 && (order.closed || order.delivered==order.quantity))orders.remove(order.id);
            }
            return stack.copyWithCount(n);
        }
        return ItemStack.EMPTY;
    }

    public static boolean matches(ItemStack stack, Item item){
        return stack.is(item) && stack.getComponentsPatch().isEmpty();
    }
    public static int affordable(int requested,int available,int remaining,long balance,long price){
        if(price<=0 || requested<=0)return 0;
        return (int)Math.min(Math.min(requested,available),Math.min(remaining,balance/price));
    }

    boolean apply(BoardTrade.Request request, BoardEntity board, ServerPlayer player){
        if(board.completed || board.draft() || board.ledgerConflict || board.owner==null
                || legacy && request.action()!=BoardTrade.Action.REFUND)return false;
        var economy=EconomyManager.get(player.serverLevel().getServer().overworld());
        var ledger=economy.projects().boards();
        if(!ledger.attach(board,false) || board.orders!=this)return false;
        if(!execute(request,board,player,economy))return false;
        ledger.attach(board,true);
        economy.setDirty();
        return true;
    }
    private boolean transfer(BoardEntity board,ServerPlayer player,EconomyManager economy,long amount,boolean refund){
        var accounts=economy.accounts();
        if(!board.finance(player) || amount<=0 || amount>accounts.maximum()
                || (refund?amount>free():amount>Long.MAX_VALUE-balance))return false;
        if(!legacy && board.scope==BoardScope.SERVER){
            if(!refund && amount>economy.projects().serverAvailable())return false;
        }else{
            var source=legacy || board.scope==BoardScope.PRIVATE?OwnerRef.player(board.owner)
                    :new OwnerRef(OwnerRef.Kind.CITY,board.cityId);
            if(refund){
                if(!accounts.canCredit(source,amount))return false;
                accounts.credit(source,amount);
            }else if(!accounts.debit(source,amount))return false;
        }
        balance+=refund?-amount:amount;
        if(balance==0)legacy=false;
        return true;
    }
    private void credit(UUID recipient,boolean labor){
        int role=labor?com.example.examplemod.profile.PlayerProfile.ProjectEntry.EXECUTOR
                :com.example.examplemod.profile.PlayerProfile.ProjectEntry.SUPPLIER;
        credits.merge(recipient,role,(a,b)->a|b);
    }
    private boolean pay(BoardEntity board,EconomyManager economy,UUID recipient,long amount,boolean labor){
        var accounts=economy.accounts();
        var wallet=OwnerRef.player(recipient);
        if(amount<=0 || amount>accounts.maximum() || amount>balance || amount>Long.MAX_VALUE-(labor?wages:materials)
                || !accounts.canCredit(wallet,amount))return false;
        if(board.scope==BoardScope.SERVER)economy.projects().boards().issue(amount);
        balance-=amount;
        if(labor)wages+=amount;else materials+=amount;
        accounts.credit(wallet,amount);
        credit(recipient,labor);
        return true;
    }
    private void addOrder(Item item,int count,long price){
        if(count==0)return;
        var created=new Order(UUID.randomUUID(),item,count,price);
        created.stage=history.size();
        created.guaranteed=true;
        created.intake=price==0;
        orders.put(created.id,created);
    }

    private boolean splitOrder(BoardEntity board,ServerPlayer player,Item item,int count,long price){
        var depot=ProjectDepot.below(board);
        if(board.scope==BoardScope.PRIVATE || depot==null || orders.size()>MAX_ORDERS-2
                || orders.values().stream().anyMatch(o->o.item==item && !o.closed && o.delivered<o.quantity))return false;
        var level=player.serverLevel();
        com.example.examplemod.cargo.CargoTickerBlockEntity ticker=null;
        for(var dir:net.minecraft.core.Direction.Plane.HORIZONTAL){
            var pos=depot.getBlockPos().relative(dir);
            if(level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof com.example.examplemod.cargo.CargoTickerBlockEntity found){
                if(ticker!=null)return false;
                ticker=found;
            }
        }
        if(ticker==null)return false;
        int minimum=(int)Math.max(0,count-free()/price);
        int dispatched=ticker.requestProjectStock(player,new ItemStack(item),count,minimum,board.deliveryAddress());
        if(dispatched<0)return false;
        addOrder(item,dispatched,0);
        addOrder(item,count-dispatched,price);
        player.displayClientMessage(Component.translatable("board.ccec.split_result",dispatched,count-dispatched,(count-dispatched)*price),true);
        return true;
    }

    private boolean execute(BoardTrade.Request request,BoardEntity board,ServerPlayer player,EconomyManager economy){
        var accounts=economy.accounts();
        boolean owner=board.manages(player);
        boolean builder=owner || board.members.containsKey(player.getUUID());
        int count=request.quantity();
        long sum=request.price();
        var order=orders.get(request.order());
        var inv=player.getInventory();
        switch(request.action()){
            case FUND, REFUND -> {return transfer(board,player,economy,sum,request.action()==BoardTrade.Action.REFUND);}
            case POST, CLAIM, SUBMIT, RETURN, PAY, CANCEL, RELEASE -> {
                return hasStage() && jobs.apply(request,player,owner,history.size(),free(),accounts.maximum(),
                        (worker,wage)->pay(board,economy,worker,wage,true));
            }
            case OUTPUT -> {
                var depot=ProjectDepot.below(board);
                if(!owner || depot==null)return false;
                depot.toggleOutput(board);
                return true;
            }
            case INTAKE -> {
                if(!owner || ProjectDepot.below(board)==null || !hasStage() || order==null || order.closed
                        || order.delivered==order.quantity || order.stage!=history.size())return false;
                order.intake=!order.intake;
                return true;
            }
            case CREATE, SUPPLY, MIXED -> {
                boolean mixed=request.action()==BoardTrade.Action.MIXED;
                boolean supply=request.action()==BoardTrade.Action.SUPPLY;
                if(!owner || !hasStage() || count<1 || orders.size()>=MAX_ORDERS)return false;
                if(supply ? sum!=0 || ProjectDepot.below(board)==null : sum<1 || sum>accounts.maximum())return false;
                if(!mixed && sum>free()/count)return false;
                Item item;
                if(request.slot()==-1){
                    // A plan substitutes for the sample only for its own outstanding requirement.
                    if(count>unrequested())return false;
                    item=goal().item();
                }else{
                    if(request.slot()<0 || request.slot()>=36)return false;
                    var sample=inv.getItem(request.slot());
                    if(sample.isEmpty() || !matches(sample,sample.getItem()))return false;
                    item=sample.getItem();
                }
                if(!BuiltInRegistries.ITEM.getKey(item).equals(request.item()))return false;
                if(mixed)return splitOrder(board,player,item,count,sum);
                addOrder(item,count,sum);
                return true;
            }
            case DELIVER -> {
                if(order==null || order.price==0 || order.closed || owner && board.scope!=BoardScope.PRIVATE)return false;
                int available=0;
                for(var stack:inv.items)if(matches(stack,order.item))available+=stack.getCount();
                int accepted=affordable(count,available,order.quantity-order.delivered,Math.min(payable(order),accounts.maximum()),order.price);
                long payment=accepted*order.price;
                if(!pay(board,economy,player.getUUID(),payment,false))return false;
                int left=accepted;
                for(var stack:inv.items){
                    if(!matches(stack,order.item))continue;
                    int take=Math.min(left,stack.getCount());stack.shrink(take);left-=take;
                    if(left==0)break;
                }
                recordReceipt(order.item,accepted);
                order.delivered+=accepted;order.stock+=accepted;
                inv.setChanged();
                player.displayClientMessage(Component.translatable("board.ccec.paid",accepted,payment),true);
            }
            case TAKE -> {
                if(!builder || order==null || count<1 || order.stock==0)return false;
                int left=Math.min(count,order.stock), initial=left;
                var sample=new ItemStack(order.item);
                // Fill existing stacks first and never discard a remainder in creative mode.
                for(boolean empty:new boolean[]{false,true}){
                    for(int i=0;i<36 && left>0;i++){
                        var stack=inv.getItem(i);
                        if(stack.isEmpty()!=empty || (!empty && !matches(stack,order.item)))continue;
                        int amount=Math.min(left,Math.min(inv.getMaxStackSize(),sample.getMaxStackSize())-stack.getCount());
                        if(amount<=0)continue;
                        if(empty)inv.setItem(i,sample.copyWithCount(amount));else stack.grow(amount);
                        left-=amount;
                    }
                }
                if(left==initial)return false;
                order.stock-=initial-left;inv.setChanged();
            }
            case CLOSE -> {
                if(!owner || order==null || order.closed)return false;
                order.closed=true;
            }
        }
        if(order!=null && order.stock==0 && (order.closed || order.delivered==order.quantity))orders.remove(order.id);
        return true;
    }
}
