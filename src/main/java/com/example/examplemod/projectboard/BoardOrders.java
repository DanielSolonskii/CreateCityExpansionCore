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

/** The purse is shared by all requests. Stock stays available after an order closes. */
public final class BoardOrders {
    private static final int MAX_ORDERS=32;
    private static final class Order {
        final UUID id;
        final Item item;
        final int quantity;
        final long price;
        int delivered, stock;
        boolean closed;
        int stage;
        Order(UUID id, Item item, int quantity, long price) {
            this.id=id;this.item=item;this.quantity=quantity;this.price=price;
        }
    }
    private final LinkedHashMap<UUID,Order> orders=new LinkedHashMap<>();
    private long balance;

    private CompoundTag stage=new CompoundTag();
    private ListTag history=new ListTag();

    boolean hasStage(){return !stage.isEmpty();}
    boolean startStage(String name,String details){
        if(hasStage() || name.isBlank())return false;
        stage.putString("Name",name.strip());
        stage.putString("Details",details.strip());
        stage.putString("Start",java.time.LocalDate.now().toString());
        return true;
    }
    boolean finishStage(){
        if(!hasStage())return false;
        stage.putString("End",java.time.LocalDate.now().toString());
        history.add(stage);
        stage=new CompoundTag();
        for(var order:orders.values()) order.closed=true;
        orders.values().removeIf(order->order.stock==0);
        return true;
    }

    boolean hasAssets(){return balance>0 || orders.values().stream().anyMatch(o->o.stock>0);}
    ListTag publicRequests(){
        var rows=new ListTag();
        for(var order:orders.values()){
            if(order.closed || order.delivered>=order.quantity)continue;
            var row=new CompoundTag();
            row.putString("Item",BuiltInRegistries.ITEM.getKey(order.item).toString());
            row.putInt("Remaining",order.quantity-order.delivered);
            row.putLong("Price",order.price);
            row.putInt("Payable",(int)Math.min(order.quantity-order.delivered,balance/order.price));
            rows.add(row);
        }
        return rows;
    }
    boolean accepting(){
        return orders.values().stream().anyMatch(o->!o.closed && o.delivered<o.quantity && o.price<=balance);
    }
    CompoundTag save(){
        var data=new CompoundTag();
        data.putLong("Balance",balance);
        data.put("Stage",stage.copy());
        data.put("History",history.copy());
        var rows=new ListTag();
        for(var order:orders.values()){
            var row=new CompoundTag();
            row.putUUID("Id",order.id);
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
        orders.clear();
        for(var raw:data.getList("Orders",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)raw;
            var order=new Order(row.getUUID("Id"),BuiltInRegistries.ITEM.get(ResourceLocation.parse(row.getString("Item"))),row.getInt("Quantity"),row.getLong("Price"));
            order.delivered=row.getInt("Delivered");order.stock=row.getInt("Stock");order.closed=row.getBoolean("Closed");
            order.stage=row.getInt("StageIndex");
            orders.put(order.id,order);
        }
    }
    public static boolean matches(ItemStack stack, Item item){
        return stack.is(item) && stack.getComponentsPatch().isEmpty();
    }
    public static int affordable(int requested,int available,int remaining,long balance,long price){
        if(price<=0 || requested<=0)return 0;
        return (int)Math.min(Math.min(requested,available),Math.min(remaining,balance/price));
    }

    boolean apply(BoardTrade.Request request, BoardEntity board, ServerPlayer player){
        var accounts=EconomyManager.get(player.serverLevel().getServer().overworld()).accounts();
        var wallet=OwnerRef.player(player.getUUID());
        boolean owner=player.getUUID().equals(board.owner);
        boolean builder=owner || board.members.containsKey(player.getUUID());
        int count=request.quantity();
        long sum=request.price();
        var order=orders.get(request.order());
        var inv=player.getInventory();
        switch(request.action()){
            case FUND -> {
                if(!owner || sum<=0 || sum>accounts.maximum() || sum>Long.MAX_VALUE-balance || !accounts.debit(wallet,sum))return false;
                balance+=sum;accounts.dirty();
            }
            case REFUND -> {
                if(!owner || sum<=0 || sum>balance || sum>accounts.maximum() || !accounts.canCredit(wallet,sum))return false;
                accounts.credit(wallet,sum);balance-=sum;
            }
            case CREATE -> {
                if(!owner || !hasStage() || count<1 || sum<1 || sum>accounts.maximum() || orders.size()>=MAX_ORDERS || request.slot()<0 || request.slot()>=36)return false;
                var sample=inv.getItem(request.slot());
                if(sample.isEmpty() || !matches(sample,sample.getItem()) || !BuiltInRegistries.ITEM.getKey(sample.getItem()).equals(request.item()))return false;
                var created=new Order(UUID.randomUUID(),sample.getItem(),count,sum);
                created.stage=history.size();
                orders.put(created.id,created);
            }
            case DELIVER -> {
                if(order==null || order.closed)return false;
                int available=0;
                for(var stack:inv.items)if(matches(stack,order.item))available+=stack.getCount();
                int accepted=affordable(count,available,order.quantity-order.delivered,Math.min(balance,accounts.maximum()),order.price);
                long payment=accepted*order.price;
                if(accepted==0 || !accounts.canCredit(wallet,payment))return false;
                int left=accepted;
                for(var stack:inv.items){
                    if(!matches(stack,order.item))continue;
                    int take=Math.min(left,stack.getCount());stack.shrink(take);left-=take;
                    if(left==0)break;
                }
                order.delivered+=accepted;order.stock+=accepted;
                balance-=payment;accounts.credit(wallet,payment);inv.setChanged();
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
