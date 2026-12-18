package com.example.examplemod.cargo.center;

import net.minecraft.nbt.CompoundTag;
import java.util.*;

/** Select a page before constructing item tags, date labels, budgets or import details. */
record MasterLedgerPage(int page, int total, List<UUID> ids, UUID selected) {
    private static final int SIZE=32;

    static MasterLedgerPage read(MasterCityTradeBook book, CompoundTag request) {
        String search=request.getString("Search").strip().toLowerCase(Locale.ROOT);
        var ids=new ArrayList<UUID>();
        if ("внешняя торговля моржеграда".contains(search)) ids.add(MasterCityTradeService.stable("settings"));
        var contracts=book.contracts().reversed();
        var imports=book.imports().reversed();
        // Keep unresolved imports and open contracts in view, then show history newest first in each group.
        for(boolean active : List.of(true,false)) {
            for(var batch:imports){
                boolean pending=switch(batch.state()){
                    case INTENT,APPLIED,QUARANTINED -> true;
                    default -> false;
                };
                if(pending!=active)continue;
                if(search.isEmpty()||book.policy(batch.policy()).orElseThrow().name().toLowerCase(Locale.ROOT).contains(search))
                    ids.add(batch.id());
            }
            for(var c:contracts){
                if((c.state()==MasterCityTradeBook.ContractState.OPEN)!=active)continue;
                if(search.isEmpty()||c.name().toLowerCase(Locale.ROOT).contains(search)||
                        book.policy(c.policy()).orElseThrow().item().getString("id").contains(search)) ids.add(c.id());
            }
        }
        int page=Math.clamp(request.getInt("Page"),0,Math.max(0,(ids.size()-1)/SIZE));
        var visible=List.copyOf(ids.subList(page*SIZE,Math.min(ids.size(),page*SIZE+SIZE)));
        UUID selected=request.hasUUID("Selected")?request.getUUID("Selected"):null;
        return new MasterLedgerPage(page,ids.size(),visible,selected!=null&&ids.contains(selected)?selected:null);
    }

    List<UUID> requested(){
        if(selected==null||ids.contains(selected))return ids;
        var both=new ArrayList<>(ids);
        both.add(selected);
        return both;
    }
}
