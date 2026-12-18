package com.example.examplemod.client.logistics;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.List;
import java.util.Set;

/** Navigation never grants a capability. A shortcut only opens a form in the current server reply. */
final class FreightDesk {
    record Task(String key, int section, int glyph, String intent) {
        Task(String key, int section, int glyph) { this(key,section,glyph,""); }
    }
    static final List<Task> TRADE = List.of(
            new Task("shop",6,6), new Task("contracts",13,23), new Task("orders",7,7),
            new Task("sell",5,22,"PUBLISH"), new Task("send",5,25,"SEND"), new Task("stores",5,5));
    static final List<Task> BUILD = List.of(
            new Task("terminal",4,4), new Task("stores",5,5), new Task("counter",5,31,"COUNTER"),
            new Task("fleet",10,2), new Task("roads",11,3), new Task("access",8,8));
    static final List<Task> MANAGE = List.of(
            new Task("companies",9,12), new Task("access",8,8), new Task("debts",12,22),
            new Task("trains",2,2), new Task("offers",6,6,"OFFERS"), new Task("lines",3,3));
    record Grid(int left, int width, int top, int bottom, int columns, int cellHeight, int gap) {
        int step() { return cellHeight+gap; }
        int cellWidth() { return (width+gap)/columns-gap; }
        int height() { return bottom-top; }
        int limit(int count) { return Math.max(0, ((count+columns-1)/columns)*step()-gap-height()); }
        CenterLayout.Rect box(int i,int scroll) {
            return new CenterLayout.Rect(left+i%columns*(cellWidth()+gap), top+i/columns*step()-scroll,cellWidth(),cellHeight);
        }
    }
    static Grid grid(int w,int h,boolean home) {
        int width=Math.min(680,w-24),left=(w-width)/2;
        int columns=home?(width>=504?3:2):(width>=504?2:1);
        int gap=h<300?5:9;
        int top=home?Math.clamp(h/5,42,84)+42:Math.min(96,h/4+14);
        int bottom=h-(home?36:48);
        int rows=6/columns;
        int cell=home?Math.clamp((bottom-top-(rows-1)*gap)/rows,29,91):h<300?48:68;
        int centered=home?Math.max(0,(bottom-top-rows*cell-(rows-1)*gap)/2):0;
        return new Grid(left,width,top+centered,bottom-centered,columns,cell,gap);
    }

    static String next(CompoundTag row, String intent) {
        return switch(row.getString("Kind")) {
            case "point" -> row.getInt("RouterCount")==0 ? "POINT_BIND" :
                    "LOCAL_READY".equals(row.getString("Status")) ? "WAREHOUSE_REGISTER" :
                    row.getInt("StationCount")==0 ? "POINT_STATION" :
                    !row.getString("Status").equals("CONFIGURED") ? "POINT_POSTBOX" : "";
            case "fleet" -> "FLEET_PUBLISH";
            case "trade_contract" -> "CONTRACT_SUPPLY";
            case "warehouse" -> {
                if (intent.equals("COUNTER")) {
                    if (row.getBoolean("PickupOpen")) yield "";
                    yield row.getBoolean("PickupReady") ? "PICKUP_OPEN" : "WAREHOUSE_RECEIVER";
                }
                if (Set.of("PUBLISH","SEND").contains(intent)) yield intent;
                if (row.getBoolean("PickupReady") && !row.getBoolean("PickupOpen")) yield "PICKUP_OPEN";
                yield row.getString("Receiver").equals("NOT_CONFIGURED") ? "WAREHOUSE_RECEIVER" : "PUBLISH";
            }
            case "offer" -> row.getBoolean("Manage") ? "" : "BUY";
            default -> "";
        };
    }

    static CompoundTag form(CompoundTag state, String code) {
        for(Tag raw:state.getList("Forms",10)) {
            var form=(CompoundTag)raw;
            if(code.equals(form.getString("Action"))) return form;
        }
        return null;
    }
    static String caption(CompoundTag row) {
        if ("LOCAL_READY".equals(row.getString("Status"))) return "local";
        if ("point".equals(row.getString("Kind")) && row.getInt("RouterCount") > 0
                && row.getInt("StationCount") == 0 && "SETUP_REQUIRED".equals(row.getString("Status"))
                && row.contains("Automatic") && !"UNKNOWN".equals(row.getString("Automatic"))) return "local";
        if (row.getBoolean("Waiting")) return "ready";
        if (row.getBoolean("Pickup") && row.getBoolean("CounterKnown") && row.getInt("Delivered")>0 &&
                row.getInt("Delivered")==row.getInt("Quantity")) return "collected";
        if (row.getBoolean("PickupOpen")) return "public";
        return "";
    }
    private FreightDesk(){}
}
