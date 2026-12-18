package com.example.examplemod.client.logistics;

import com.example.examplemod.auth.PlayerDisplayNames;
import java.util.*;
import java.util.function.Function;
import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;

/** Presentation only: protocol identifiers are never treated as player-facing sentences. */
public final class CenterText {
    private CenterText() {}
    public record Field(String label,String value,int icon) {}
    private static String t(String key,Function<String,String> language){return language.apply("ccec.center."+key);}
    public static String value(String code,Function<String,String> language) {
        if(code.isBlank())return "—";
        for(String prefix:List.of("ccec.center.value.","ccec.center.status.","ccec.center.error.","ccec.rail.error.","ccec.company.error.","ccec.master.error.")) {
            String key=prefix+code;String translated=language.apply(key);
            if(!translated.equals(key))return translated;
        }
        return t("unknown_state",language);
    }
    static String ownerLabel(String handle, String name, Function<String,String> language) {
        if (!handle.startsWith("PLAYER/")) return name;
        UUID id = PlayerDisplayNames.id(handle.substring("PLAYER/".length()));
        return PlayerDisplayNames.placeholder(id, name)
                ? language.apply("gui.createcityexpansioncore.social.unknown_player") : name.strip();
    }
    static String ownerName(CompoundTag row,Function<String,String> language) {
        return ownerLabel(row.getString("OwnerValue"),row.getString("OwnerName"),language);
    }
    public static String name(CompoundTag row,Function<String,String> language) {
        String name=ownerLabel(row.getString("Value"),row.getString("Name"),language);
        String nameKey = row.getString("NameKey");
        if (!nameKey.isBlank()) {
            String translated = language.apply(nameKey);
            if (!translated.equals(nameKey)) name = translated;
        }
        if(row.contains("ItemKey")){String key=row.getString("ItemKey"),translated=language.apply(key);if(!key.equals(translated))name=translated;}
        if(row.contains("ItemCount"))name+=" × "+row.getInt("ItemCount");
        else if(row.contains("Count"))name+=" × "+row.getInt("Count");
        if(row.contains("OwnerKind"))name+=" · "+value(row.getString("OwnerKind"),language);
        return name.isBlank()?t("missing_name",language):name;
    }
    public static String result(String raw, Function<String,String> language) {
        String code = raw.strip();
        if (code.startsWith("denied: ")) code = code.substring(8).strip();
        if (code.equals("ok")) return t("success", language);
        code = switch (code) {
            case "Insufficient CR" -> "funds";
            case "Permission denied", "Warehouse management denied", "Line operator has no terminal access" -> "setup_permission";
            case "Offer changed", "Invalid offer" -> "delivery_offer_changed";
            case "Unknown object", "Unknown shipment", "No value present" -> "selection_unavailable";
            case "Invalid name" -> "invalid_name";
            case "Train unavailable or forbidden" -> "schedule_train_missing";
            case "Stations have no verified railway connection" -> "schedule_disconnected";
            case "Invalid shipment or receiving Packager unavailable" -> "delivery_receiver_unavailable";
            case "active_shipment", "shipment_in_use" -> "active_shipment";
            default -> code;
        };
        int argument = code.indexOf(':');
        if (argument >= 0) code = code.substring(0, argument);
        if (code.matches("[a-z][a-z_]*")) {
            if (code.startsWith("delivery_")) {
                String key = "ccec.center.delivery_error." + code.substring(9);
                String translated = language.apply(key);
                if (!translated.equals(key)) return translated;
            }
            for (String prefix : List.of("ccec.center.error.", "ccec.company.error.", "ccec.master.error.", "ccec.rail.error.", "gui.createcityexpansioncore.logistics.error.")) {
                String key = prefix + code;
                String translated = language.apply(key);
                if (!translated.equals(key)) return translated;
            }
        }
        return t("error.action_unavailable", language);
    }

    public static String diagnostic(String raw, Function<String,String> language) {
        if (raw.isBlank()) return "";
        if (raw.matches("[0-9]+")) return String.format(Locale.ROOT, t("check_total_needed", language), raw);
        return result(raw, language);
    }
    public static String reason(String raw,Function<String,String> language) {
        String key=switch(raw) {
            case "Unexpected first parcel observation"->"parcel_origin";
            case "Unexpected parcel contents","Parcel contents changed"->"parcel_contents";
            case "Physical quantity mismatch"->"parcel_quantity";
            case "Receiving warehouse ownership changed","Warehouse ownership changed before packaging","Ownership changed"->"ownership_changed";
            case "Create request interrupted; no automatic retry","Create request interrupted"->"request_interrupted";
            default->null;
        };
        if(key!=null)return t("reason."+key,language);
        String translated=value(raw,language);
        if (translated.equals(t("unknown_state",language))) {
            String explanation = result(raw, language);
            if (!explanation.equals(t("error.action_unavailable", language))) return explanation;
        }
        return translated.equals(t("unknown_state",language))?t("history_unknown",language):translated;
    }
    public static String history(String raw,Function<String,String> language) {
        if(raw.isBlank())return "";
        int space=raw.indexOf(' ');String code=(space<0?raw:raw.substring(0,space)).replace(":","");
        String rest=space<0?"":raw.substring(space+1);
        if(code.equals("BLOCKED")||code.equals("FAILED"))return value(code,language)+(rest.isBlank()?"":" · "+reason(rest,language));
        if(Set.of("REQUESTED","PACKAGED","IN_TRANSIT","TRANSSHIPMENT","WAITING_POINT","WAITING_ROUTE","WAITING_TRAIN","READY","ARRIVED","DELIVERED","COMPLETED","CANCELLED","CANCELLING","RECOVERED","UNLOADED","ORDINARY").contains(code)) {
            if(code.equals("PACKAGED")&&!rest.matches("[0-9]+/[0-9]+"))rest="";
            if (rest.equals("MISSING")) rest = value(rest, language);
            return value(code,language)+(rest.isBlank()?"":" · "+rest);
        }
        return reason(raw,language);
    }
    public static String summary(CompoundTag row,Function<String,String> language) {
        return switch(row.getString("Kind")) {
            case "point"->String.format(Locale.ROOT,t("point_summary",language),row.getInt("RouterCount"),row.getInt("StationCount"));
            case "warehouse"->row.getString("PointName")+" · "+value(row.getString("Receiver"),language);
            case "train"->value(row.getString("ScheduleState"),language)+(row.getString("CurrentStation").isBlank()?"":" · "+row.getString("CurrentStation"));
            case "line"->value(row.getString("Mode"),language)+" · "+row.getLong("Tariff")+" CR";
            case "offer"->String.format(Locale.ROOT, t("market.stock_seller", language), row.getInt("Remaining"), ownerName(row,language));
            case "shipment"->history(row.getString("Detail"),language);
            case "master_policy"->value(row.getString("Direction"),language);
            case "master_settings"->value(row.getString("Status"),language);
            default->row.getString("Detail");
        };
    }
    public static String location(CompoundTag location,Function<String,String> language) {
        if(!location.contains("Pos",4))return "—";
        String dimension=location.getString("Dimension");
        dimension=switch(dimension){case "minecraft:overworld"->t("dimension.overworld",language);case "minecraft:the_nether"->t("dimension.nether",language);case "minecraft:the_end"->t("dimension.end",language);default->t("dimension.other",language);};
        return dimension+" · "+BlockPos.of(location.getLong("Pos")).toShortString();
    }
    public static List<Field> fields(CompoundTag row,Function<String,String> language) {
        var fields=new ArrayList<Field>();
        if(!row.getString("Warning").isBlank())fields.add(new Field(language.apply("ccec.rail.warning"),value(row.getString("Warning"),language),13));
        add(fields,"owner",ownerName(row,language),8,language);if(!row.getString("Dispatch").isBlank())add(fields,"dispatch",value(row.getString("Dispatch"),language),2,language);
        add(fields,"state",value(row.getString("Status"),language),13,language);
        if(row.contains("Access"))add(fields,"field.Access",value(row.getString("Access"),language),8,language);
        if(row.contains("Automatic"))add(fields,"automatic",value(row.getString("Automatic"),language),11,language);
        if(row.contains("RouterCount"))add(fields,"routers_count",Integer.toString(row.getInt("RouterCount")),4,language);
        if(row.contains("StationCount"))add(fields,"stations_count",Integer.toString(row.getInt("StationCount")),3,language);
        if(row.contains("PointName"))add(fields,"field.Point",row.getString("PointName"),4,language);
        if(row.contains("Receiver"))add(fields,"receiver",value(row.getString("Receiver"),language),7,language);
        if(row.contains("ReceiverLocation"))add(fields,"receiver_location",location(row.getCompound("ReceiverLocation"),language),7,language);
        if(row.contains("ScheduleState"))add(fields,"schedule",value(row.getString("ScheduleState"),language),11,language);
        if(row.contains("ScheduleEntries"))add(fields,"schedule_stops",Integer.toString(row.getInt("ScheduleEntries")),3,language);
        if(!row.getString("CurrentStation").isBlank())add(fields,"current_station",row.getString("CurrentStation"),3,language);
        if(row.contains("Mode"))add(fields,"field.Mode",value(row.getString("Mode"),language),3,language);
        if(row.contains("Tariff"))add(fields,"field.Tariff",row.getLong("Tariff")+" CR",6,language);
        if(row.contains("LineTrainCount"))add(fields,"trains_count",Integer.toString(row.getInt("LineTrainCount")),2,language);
        if(row.contains("Price"))add(fields,"field.Price",row.getLong("Price")+" CR",6,language);
        if(row.contains("Remaining"))add(fields,"remaining",Integer.toString(row.getInt("Remaining")),7,language);
        if(row.contains("WarehouseName"))add(fields,"warehouse",row.getString("WarehouseName"),5,language);
        if(row.contains("TermsCode"))add(fields,"field.Terms",t(row.getString("TermsCode"),language),0,language);
        else add(fields,"field.Terms",row.getString("Terms"),0,language);
        if(row.contains("SourceName"))add(fields,"field.SourcePoint",row.getString("SourceName"),4,language);
        if(row.contains("DestinationName"))add(fields,"field.DestinationPoint",row.getString("DestinationName"),4,language);
        if(row.contains("Quantity"))add(fields,"field.Quantity",Integer.toString(row.getInt("Quantity")),7,language);
        if(row.contains("Packaged"))add(fields,"packaged",row.getInt("Packaged")+" / "+row.getInt("Quantity"),7,language);
        if(row.contains("Delivered"))add(fields,"delivered",row.getInt("Delivered")+" / "+row.getInt("Quantity"),5,language);
        if(row.contains("OrderState"))add(fields,"payment_state",value(row.getString("OrderState"),language),6,language);
        if(row.getString("OrderState").equals("CANCELLING"))add(fields,"cancel_reserve",t("cancel_reserve_help",language),13,language);
        if (row.contains("GoodsHeld")) {
            add(fields,"goods_paid",row.getLong("GoodsPaid")+" CR",6,language);
            add(fields,"goods_refunded",row.getLong("GoodsRefund")+" CR",6,language);
            add(fields,"goods_held",row.getLong("GoodsHeld")+" CR",6,language);
        }
        if(row.contains("Recovered"))add(fields,"recovered",row.getInt("Recovered")+" / "+row.getInt("Quantity"),7,language);
        if ("order_review".equals(row.getString("Kind"))) {
            add(fields,"state_reason",t("order_review_help",language),13,language);
            add(fields,"order_reference",row.getUUID("Id").toString(),7,language);
        }
        if(row.contains("TotalCr"))add(fields,"confirm_price",row.getLong("TotalCr")+" CR",6,language);
        if(row.contains("Location"))add(fields,"location",location(row.getCompound("Location"),language),1,language);
        if(row.getString("Kind").equals("shipment")&&!row.getString("Detail").isBlank())add(fields,"state_reason",history(row.getString("Detail"),language),13,language);
        for(Tag raw:row.getList("Details",10)) {
            var part=(CompoundTag)raw;
            if(row.getString("Kind").equals("shipment")){add(fields,"history",history(part.getString("Name"),language),13,language);continue;}
            String label=part.getString("Label"),value=part.getString("Name");
            if (row.getString("Kind").equals("line") && value.equals("MISSING")) value = value(value,language);
            if(part.contains("State"))value+=(value.isBlank()?"":" · ")+value(part.getString("State"),language);
            String detail = part.getString("Detail");
            if (row.getString("Kind").equals("line") && detail.equals("STATION_MISSING")) detail = value(detail,language);
            if(!detail.isBlank())value+=(value.isBlank()?"":"\n")+detail;
            add(fields,label.isBlank()?"details":"detail."+label,value,label.equals("train")?2:label.equals("station")?3:4,language);
        }
        if(row.contains("StockAvailable")&&!row.getBoolean("StockAvailable"))add(fields,"stock",t("stock_unavailable",language),5,language);
        for(Tag raw:row.getList("Stock",10))add(fields,"stock",name((CompoundTag)raw,language),7,language);
        if(row.getBoolean("DetailsTruncated"))add(fields,"details",t("details_truncated",language),13,language);
        for(Tag raw:row.getList("Facts",10)){
            var fact=(CompoundTag)raw;String label=fact.getString("LabelKey");
            String text=fact.getString("ValueKey").isBlank()?fact.getString("Value"):language.apply(fact.getString("ValueKey"));
            if (label.equals("ccec.company.reference") || label.equals("ccec.rail.technical_train")) continue;
            if (label.equals("ccec.center.master.audit")) text = audit(text, language);
            if (label.equals("ccec.center.master.diagnostics") && text.matches("[a-z][a-z_]+")) text = result(text, language);
            if (label.endsWith(".expires")) text = readableDate(text);
            if (!fact.getString("ValueKey").isBlank() && text.equals(fact.getString("ValueKey"))) {
                text = t("unknown_state", language);
            }
            String translatedLabel = label.isBlank() ? t("details", language) : language.apply(label);
            if (translatedLabel.equals(label)) translatedLabel = t("details", language);
            if (!text.isBlank()) fields.add(new Field(translatedLabel,text,Math.clamp(fact.getInt("Icon"),0,13)));
        }
        return List.copyOf(fields);
    }
    private static String audit(String raw, Function<String,String> language) {
        int separator = raw.indexOf(": ");
        String action = separator < 0 ? raw : raw.substring(0, separator);
        String info = separator < 0 ? "" : raw.substring(separator + 2);
        String key = "ccec.center.master.audit." + action;
        String title = language.apply(key);
        if (title.equals(key)) return t("master.audit.unknown", language);
        String detail = switch (action) {
            case "BUDGET" -> info.matches("[0-9]+") ? info + " CR" : "";
            case "POLICY", "CONTRACT" -> info;
            case "IMPORT_ABANDONED" -> info.contains(" / ") ? info.substring(info.indexOf(" / ") + 3) : "";
            case "IMPORT_QUARANTINE" -> info.contains(" / ") ? result(info.substring(info.indexOf(" / ") + 3), language) : "";
            default -> "";
        };
        return detail.isBlank() ? title : title + " · " + detail;
    }

    private static String readableDate(String raw) {
        var format = java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm");
        try {
            return format.format(java.time.LocalDateTime.parse(raw));
        } catch (java.time.format.DateTimeParseException notLocal) {
            try {
                return format.withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.parse(raw));
            } catch (java.time.format.DateTimeParseException invalid) {
                return raw;
            }
        }
    }
    private static void add(List<Field> fields,String label,String value,int icon,Function<String,String> language){if(!value.isBlank())fields.add(new Field(t(label,language),value,icon));}
}
