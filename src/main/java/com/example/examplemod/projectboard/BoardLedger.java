package com.example.examplemod.projectboard;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Financial state lives in the same SavedData as wallets. The block holds a cache for
 * display and old worlds, never a second spendable copy. No references to loaded chunks.
 */
public final class BoardLedger {
    private record Site(UUID owner, UUID city, BoardScope scope, String dimension, long pos) {
        static Site of(BoardEntity b) {
            return new Site(b.owner,b.cityId,b.scope,b.getLevel().dimension().location().toString(),b.getBlockPos().asLong());
        }
    }
    private record Entry(Site site, BoardOrders orders) {}
    private final Map<UUID,Entry> entries = new LinkedHashMap<>();
    private long issued;

    public long issued(){return issued;}
    void issue(long amount){issued=Math.addExact(issued,amount);}
    public long reserved(BoardScope scope, UUID city) {
        long result=0;
        for(var e:entries.values()){
            if(e.site.scope==scope && java.util.Objects.equals(e.site.city,city) && !e.orders.legacy())
                result=Math.addExact(result,e.orders.balance());
        }
        return result;
    }

    // Read through the same accounts that the board mutates. The map contributes only public site metadata.
    CompoundTag exchange(net.minecraft.server.level.ServerPlayer player,BoardExchange.Query query){
        var result=new CompoundTag();
        var rows=new ListTag();
        result.put("Rows",rows);
        int tab=query.tab(),size=Math.clamp(query.size(),1,8);
        boolean claiming=query.job()!=null;
        if(tab<0 || tab>2 || claiming && tab!=1)return result;
        if(claiming){
            var entry=entries.get(query.site());
            String status=entry==null?"stale":claim(player,query,entry);
            result.putString("Result",status);
            if(status.equals("taken"))tab=2;
        }
        int total=0;
        long offset=(long)Math.max(0,query.page())*size;
        for(var pair:entries.entrySet()){
            var entry=pair.getValue();
            if(!listed(entry))continue;
            var offers=entry.orders.exchangeRows(tab,player.getUUID());
            if(offers.isEmpty())continue;
            var site=entry.site;
            var level=player.getServer().getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,net.minecraft.resources.ResourceLocation.parse(site.dimension)));
            if(level==null)continue;
            var pin=BoardMapIndex.get(level).marketPin(site.pos);
            if(pin==null || pin.completed() || pin.scope()!=site.scope || pin.plan()==null
                    || !pin.plan().project().equals(pair.getKey()))continue;
            for(var raw:offers){
                if(total++<offset || rows.size()>=size)continue;
                var row=(CompoundTag)raw;
                row.putUUID("Site",pair.getKey());
                row.putString("Dimension",site.dimension);
                row.putLong("Pos",site.pos);
                row.putString("City",pin.city());
                row.putString("Project",pin.title());
                row.putString("Stage",entry.orders.stageName());
                if(tab==1){
                    boolean nearby=level==player.serverLevel() && level.hasChunkAt(pin.pos());
                    row.putBoolean("Travel",!nearby);
                    if(nearby && level.getBlockEntity(pin.pos()) instanceof BoardEntity board)
                        row.putBoolean("Managed",board.manages(player));
                }
                rows.add(row);
            }
        }
        result.putInt("Total",total);
        result.putInt("Tab",tab);
        return result;
    }

    private boolean listed(Entry entry){
        return entry.site.scope!=BoardScope.PRIVATE && entry.orders.hasStage()
                && !entry.orders.legacy() && !entry.orders.commissioned;
    }

    private String claim(net.minecraft.server.level.ServerPlayer player,BoardExchange.Query query,Entry entry){
        if(!listed(entry) || player.isSpectator())return "stale";
        var level=player.serverLevel();
        var pos=net.minecraft.core.BlockPos.of(entry.site.pos);
        if(!level.dimension().location().toString().equals(entry.site.dimension) || !level.hasChunkAt(pos))return "travel";
        if(!(level.getBlockEntity(pos) instanceof BoardEntity board) || !board.accountId.equals(query.site())
                || !entry.site.equals(Site.of(board)) || board.orders!=entry.orders)return "stale";
        if(board.manages(player))return "own";
        var request=new BoardTrade.Request(0,board.revision,BoardTrade.Action.CLAIM,query.job(),0,0,-1,null);
        if(!entry.orders.apply(request,board,player))return "stale";
        board.revision++;
        board.setChanged();
        return "taken";
    }

    boolean attach(BoardEntity board, boolean create) {
        var existing=entries.get(board.accountId);
        if(existing!=null){
            if(!existing.site.equals(Site.of(board)))return false;
            board.orders=existing.orders;
            board.linked=true;
        }else if(board.linked){
            // A copied or stale block must not recreate a removed account.
            return false;
        }else if(create){
            entries.put(board.accountId,new Entry(Site.of(board),board.orders));
            board.linked=true;
        }
        return true;
    }

    boolean removeEmpty(BoardEntity board){
        var entry=entries.get(board.accountId);
        return entry!=null && entry.orders==board.orders && !board.orders.hasAssets()
                && entries.remove(board.accountId,entry);
    }

    public CompoundTag save(){
        var root=new CompoundTag();
        root.putInt("Version",1);
        root.putLong("Issued",issued);
        var rows=new ListTag();
        entries.forEach((id,entry)->{
            var site=entry.site;
            var row=new CompoundTag();
            row.putUUID("Id",id);
            row.putUUID("Owner",site.owner);
            if(site.city!=null)row.putUUID("City",site.city);
            row.putString("Scope",site.scope.name());
            row.putString("Dimension",site.dimension);
            row.putLong("Pos",site.pos);
            row.put("Trade",entry.orders.save());
            rows.add(row);
        });
        root.put("Sites",rows);
        return root;
    }

    public void load(CompoundTag root){
        entries.clear();
        issued=0;
        if(root.isEmpty())return;
        if(root.getInt("Version")!=1 || !root.contains("Issued",Tag.TAG_LONG)
                || root.getLong("Issued")<0 || !(root.get("Sites") instanceof ListTag rows))
            throw new IllegalStateException("Invalid construction ledger");
        issued=root.getLong("Issued");
        for(var raw:rows){
            var row=(CompoundTag)raw;
            var site=new Site(row.getUUID("Owner"),row.hasUUID("City")?row.getUUID("City"):null,
                    BoardScope.valueOf(row.getString("Scope")),row.getString("Dimension"),row.getLong("Pos"));
            if((site.scope==BoardScope.CITY)!=(site.city!=null) || site.dimension.isBlank()
                    || !row.contains("Pos",Tag.TAG_LONG) || !row.getCompound("Trade").contains("Balance",Tag.TAG_LONG))
                throw new IllegalStateException("Invalid construction site");
            var orders=new BoardOrders();
            orders.load(row.getCompound("Trade"));
            if(entries.putIfAbsent(row.getUUID("Id"),new Entry(site,orders))!=null)
                throw new IllegalStateException("Duplicate construction account");
        }
    }
}
