package com.example.examplemod.client.logistics;

import com.google.gson.*;
import net.minecraft.nbt.CompoundTag;
import java.nio.file.*;
import java.util.*;

/** Scale/accessibility and form validation contracts. Real OpenGL/Create movement is tested separately. */
public final class LogisticsNavigatorCheck {
    private static int assertions;
    private static void require(boolean value,String message){assertions++;if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        var requests = new ArrayList<String>();
        var typing = new SearchTextChange("", requests::add);
        typing.accept("цинк");
        typing.accept("цинк");
        var restored = new SearchTextChange("цинк", requests::add);
        restored.accept("цинк");
        require(requests.equals(List.of("цинк")), "caret restore must not restart search and disable product cards");
        restored.accept("цинковая");
        restored.accept("");
        restored.accept("");
        require(requests.equals(List.of("цинк","цинковая","")), "editing and clearing still refresh the catalog once");
        checkMarketChoices();
        for(int width:new int[]{320,400,580,699,700,960,1280,1600})for(int height:new int[]{180,240,360,720,900}){
            var layout=CargoNavigatorLayout.of(width,height);var boxes=List.of(layout.map(),layout.summary(),layout.back(),layout.worldMap(),layout.order());
            for(var r:boxes){require(r.width()>0&&r.height()>0,"positive native hit target");require(r.x()>=0&&r.y()>=0&&r.right()<=width&&r.bottom()<=height,"all controls and content inside window "+width+"x"+height);}
            for(int i=0;i<boxes.size();i++)for(int j=i+1;j<boxes.size();j++)require(!boxes.get(i).overlaps(boxes.get(j)),"map, quote, and actions never overlap");
            require(layout.order().width()>=60,"order remains reachable at smallest supported scale");
            require(layout.summary().height()-43>=12,"summary text remains readable below route controls");
        }
        var salary=new CompoundTag();salary.putString("Key","Salary");salary.putString("Source","0");
        require(CenterPresentation.validNumber(salary,"0"),"zero salary can be agreed");require(!CenterPresentation.validNumber(salary,"-1"),"negative salary forbidden");
        var gift=new CompoundTag();gift.putString("Key","Price");gift.putString("Source","0");require(CenterPresentation.validNumber(gift,"0"),"private share gift can have zero price");
        var quantity=new CompoundTag();quantity.putString("Key","Quantity");quantity.putString("Source","1");require(!CenterPresentation.validNumber(quantity,"0"),"zero cargo amount forbidden");
        var tax=new CompoundTag();tax.putString("Key","TaxBps");tax.putLong("Min",0);tax.putLong("Max",10000);
        require(CenterPresentation.validNumber(tax,"10000")&&!CenterPresentation.validNumber(tax,"10001"),"tax respects schema bounds");
        require(!CenterPresentation.validNumber(tax,"9223372036854775808"),"overflowing numeric input rejected");
        require(CenterPresentation.percentBasisPoints("12,5")==1250&&CenterPresentation.percentBasisPoints("100")==10000,"human percentages convert exactly");
        require(!CenterPresentation.validPercent("100.01")&&!CenterPresentation.validPercent("0.001")&&!CenterPresentation.validPercent("-1"),"percentage bounds and precision");
        var row=new CompoundTag();var facts=new net.minecraft.nbt.ListTag();var fact=new CompoundTag();fact.putString("LabelKey","ccec.company.balance");fact.putString("Value","125 CR");facts.add(fact);row.put("Facts",facts);
        require(CenterText.fields(row,key->key.equals("ccec.company.balance")?"Company account":key).stream().anyMatch(f->f.label().equals("Company account")&&f.value().equals("125 CR")),"company facts reach ordinary detail pane");
        for(String prefix:List.of("ccec.center.error.","ccec.rail.error.","ccec.company.error.","ccec.master.error."))
            require(CenterText.value("fleet_phase_start_changed",key->key.equals(prefix+"fleet_phase_start_changed")?"Recalculate the trip":key).equals("Recalculate the trip"),"saved warning uses error dictionary "+prefix);
        require(CenterText.value("READY",key->key.equals("ccec.center.status.READY")?"Ready":key.equals("ccec.center.error.READY")?"Error":key).equals("Ready"),"status labels retain priority over error fallback");
        var root=Path.of("").toAbsolutePath();while(root!=null&&!Files.isRegularFile(root.resolve("build.gradle")))root=root.getParent();if(root==null)throw new AssertionError("repo root");
        var errorCodes = new TreeSet<String>();
        var errorPattern = java.util.regex.Pattern.compile(
                "throw new IllegalArgumentException\\(\"((?:company|master|trade|rail|fleet|setup|charter|shipment|schedule|delivery|pickup)_[a-z_]+)");
        try (var sources = Files.walk(root.resolve("src/main/java/com/example/examplemod/cargo"))) {
            for (var source : sources.filter(file -> file.toString().endsWith(".java")).toList()) {
                var matcher = errorPattern.matcher(Files.readString(source));
                while (matcher.find()) errorCodes.add(matcher.group(1));
            }
        }
        for(String locale:List.of("ru_ru","en_us")){
            var language=JsonParser.parseString(Files.readString(root.resolve("src/main/resources/assets/createcityexpansioncore/lang/"+locale+".json"))).getAsJsonObject();
            for(String section:List.of("companies","fleet","roads","debts","trade_contracts","master_city"))for(String prefix:List.of("tab.","nav_hint.","section_hint."))require(language.has("ccec.center."+prefix+section),"new workspace has label/help "+locale+" "+section);
            for(String key:List.of("title","atlas","order","CHEAPEST","NO_TOLLS","FASTEST","goods","carrier","train","cycles","tolls","total","readiness","reserve_hint","road_title","register_road"))require(language.has("ccec.center.navigator."+key),"navigator localization "+locale+" "+key);
            java.util.function.Function<String,String> translate = key -> language.has(key) ? language.get(key).getAsString() : key;
            var fallback = translate.apply("ccec.center.error.action_unavailable");
            require(CenterText.result("denied: java.lang.IllegalStateException: debug-data", translate).equals(fallback),
                    "Unknown internals are never shown in " + locale);
            for (String code : List.of("pickup_closed","pickup_out_of_reach","pickup_inventory_full","pickup_parcel_unavailable",
                    "company_confirmation","fleet_carrier_payment_unavailable","delivery_receiver_unavailable","shipment_recover_full")) {
                var message = CenterText.result("denied: " + code, translate);
                require(!message.equals(fallback) && !message.contains(code), "Dedicated player explanation for " + code + " in " + locale);
            }
            for (String code : errorCodes) {
                var message = CenterText.result("denied: " + code, translate);
                require(!message.equals(fallback) && !message.contains(code), "Player explanation exists for " + code + " in " + locale);
            }
            var auditRow = new CompoundTag();
            var audit = new CompoundTag();
            audit.putString("LabelKey", "ccec.center.master.audit");
            audit.putString("Value", "BIND: 58f16c87-bf82-4c5b-a53b-e5b98d2c61dd");
            var auditDetails = new net.minecraft.nbt.ListTag();
            auditDetails.add(audit);
            auditRow.put("Facts", auditDetails);
            require(CenterText.fields(auditRow, translate).stream().anyMatch(field ->
                    field.value().equals(translate.apply("ccec.center.master.audit.BIND"))),
                    "Audit entry displays what changed without a UUID in " + locale);
            require(CenterText.diagnostic("17", translate).contains("17 CR"), "Balance requirement includes currency in " + locale);
            require(CenterText.reason("NO_VALID_NEXT_POINT", translate)
                    .equals(translate.apply("ccec.center.value.NO_VALID_NEXT_POINT")), "Warehouse history explains missing route in " + locale);
            String warning="fleet_phase_start_changed";
            require(CenterText.value(warning,key->language.has(key)?language.get(key).getAsString():key).equals(language.get("ccec.center.error."+warning).getAsString()),"dispatch warning remains actionable in "+locale);
            require(language.has("block.createcityexpansioncore.customs_buffer"),"customs inventory has visible name");
        }
        System.out.println("PASS: "+assertions+" logistics navigator scale, numeric bounds, facts and localization checks");
    }

    private static void checkMarketChoices() {
        var city = new CompoundTag();
        city.putString("Value", "city");
        city.put("Location", new CompoundTag());
        var shop = city.copy();
        shop.putString("Value", "shop");
        var warehouse = new CompoundTag();
        warehouse.putString("Value", "warehouse");
        var addresses = List.of(shop, city);
        var warehouses = List.of(warehouse);
        require(CenterPresentation.defaultDestination("", addresses, warehouses) == null, "Several counters require a choice");
        require(CenterPresentation.defaultDestination("city", addresses, warehouses) == city, "Honor the advertised city counter");
        city.putBoolean("Unavailable", true);
        require(CenterPresentation.defaultDestination("city", addresses, warehouses) == null, "Closed city counter never redirects to a different counter");
        require(CenterPresentation.defaultDestination("city", List.of(), warehouses) == null, "Missing city counter never redirects to a private warehouse");
        require(CenterPresentation.defaultDestination("", addresses, warehouses) == shop, "The sole open pickup is the default");
        require(CenterPresentation.defaultDestination("", List.of(), warehouses) == warehouse, "Use a sole receiving warehouse when no pickup is open");

        var parcel = new net.minecraft.nbt.ListTag();
        var single = new CompoundTag();
        single.putString("id", "minecraft:iron_ingot");
        parcel.add(single);
        require(CenterPresentation.parcelUnits(parcel) == 1, "The omitted ItemStack count means one");
        var stack = single.copy();
        stack.putInt("count", 64);
        parcel.add(stack);
        require(CenterPresentation.parcelUnits(parcel) == 65, "Parcel totals include full stacks and single items");

        var choices = new CompoundTag();
        var selected = new CompoundTag();
        selected.putString("Value", "previous");
        CenterPresentation.selectStock(choices, selected);
        selected.putString("Value", "found");
        CenterPresentation.selectStock(choices, selected);
        selected.putInt("Count", 17);
        CenterPresentation.selectStock(choices, selected);
        var stock = choices.getList("Stock", 10);
        require(stock.size() == 2 && stock.getCompound(0).getInt("Count") == 17, "Refreshing a stock item does not duplicate it");
        require("previous".equals(stock.getCompound(1).getString("Value")), "A search result does not replace the first stock page");
    }
}
