package com.example.examplemod.cargo.center;
import net.minecraft.nbt.*;

/** Functional form schema. Static labels are translated on the client. */
public final class CenterForms {
    private CenterForms() {}
    static ListTag forms(String section,CompoundTag selected){var list=new ListTag();
        if(selected!=null&&selected.getString("Kind").equals("shipment")){if(selected.getBoolean("CanCancel"))add(list,"SHIPMENT_CANCEL",true);return list;}
        if(section.equals("trains"))add(list,"TRAIN_REGISTER",false,"Train@NativeTrains","Owner@Owners","Access=PRIVATE|PUBLIC|RESTRICTED");
        if(section.equals("points"))add(list,"POINT_CREATE",false,"Name","Owner@Owners","Access=PRIVATE|PUBLIC|RESTRICTED");
        boolean fromTerminal = section.equals("points") && selected != null && selected.getBoolean("Manage")
                && ("LOCAL_READY".equals(selected.getString("Status")) || "CONFIGURED".equals(selected.getString("Status")));
        if (section.equals("warehouses") || fromTerminal) {
            add(list, "WAREHOUSE_REGISTER", fromTerminal, "Name", "Point@ManagedPoints", "Owner@Owners");
            if (fromTerminal) list.getCompound(list.size()-1).getList("Fields",10).getCompound(2)
                    .putString("Default", selected.getString("OwnerValue"));
        }
        if(section.equals("map"))add(list,"ROUTE_PREVIEW",false,"SourcePoint@Points","DestinationPoint@Points","Preference=CHEAPEST|NO_TOLLS");
        if(selected!=null&&selected.getString("Kind").equals("offer"))add(list,"BUY",true,"Quantity#1","Destination@Warehouses","Owner@Payers");
        if(selected!=null&&selected.getString("Kind").equals("warehouse"))add(list,"SEND",true,"Stock@Stock","Quantity#1","Destination@Warehouses","Owner@Payers");
        if(selected==null||!selected.getBoolean("Manage")||selected.getString("Kind").equals("line"))return list;
        String kind=selected.getString("Kind");if(!kind.equals("line")&&!kind.equals("offer"))add(list,"RENAME",true,"Name");
        if (kind.equals("offer")) add(list, "ACCESS", true, "Access=PRIVATE|PUBLIC|RESTRICTED");
        else add(list, "ACCESS", true, "Owner@Owners", "Access=PRIVATE|PUBLIC|RESTRICTED");
        add(list,"ACL_ADD",true,"Subject@Subjects");add(list,"ACL_REMOVE",true,"Subject@Allowed");
        if(kind.equals("point")){add(list,"POINT_BIND",true);add(list,"POINT_UNBIND",true,"Router@BoundRouters");add(list,"POINT_STATION",true);add(list,"STATION_REMOVE",true,"Station@BoundStations");add(list,"POINT_POSTBOX",true);}
        if(kind.equals("warehouse")){add(list,"WAREHOUSE_RECEIVER",true);
            if(selected.getBoolean("PickupOpen"))add(list,"PICKUP_CLOSE",true);
            else if(selected.getBoolean("PickupReady"))add(list,"PICKUP_OPEN",true);
            if(selected.contains("Receiver")&&!selected.getString("Receiver").equals("NOT_CONFIGURED"))add(list,"WAREHOUSE_RECEIVER_REMOVE",true);add(list,"PUBLISH",true,"Stock@Stock","Quantity#1","Price#1","Access=PUBLIC|PRIVATE|RESTRICTED");}
        if(kind.equals("offer"))add(list,"OFFER_CLOSE",true);else add(list,"REMOVE",true);return list;
    }
    static void add(ListTag list,String action,boolean selected,String... fields){var t=new CompoundTag();t.putString("Action",action);t.putBoolean("Selected",selected);var f=new ListTag();for(String field:fields){var v=new CompoundTag();String[] p=field.split("[@=#]",2);v.putString("Key",p[0]);v.putString("Kind",field.contains("@")?"choice":field.contains("=")?"enum":field.contains("#")?"number":"text");if(p.length==2)v.putString("Source",p[1]);f.add(v);}t.put("Fields",f);list.add(t);}
}
