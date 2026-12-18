package com.example.examplemod.client.logistics;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.List;
import java.util.Set;

/** Pure UI policy. A lost mutation receipt is never permission to send a second mutation. */
public final class CenterPresentation {
    public static final long RESPONSE_TIMEOUT_MS = 12_000;
    private static final Set<String> PROBLEMS = Set.of("MISSING", "BLOCKED", "UNLOADED", "FAILED",
        "DISABLED", "WAITING_POINT", "WAITING_ROUTE", "WAITING_TRAIN", "DEBT", "ARREARS", "UNCERTAIN", "RECONCILE", "EXPIRED", "UNRESOLVED", "OWNERSHIP_CHANGED", "NOT_READY", "SETUP_REQUIRED", "QUARANTINED");
    private CenterPresentation() {}
    public static boolean problem(String status) { return PROBLEMS.contains(status); }
    public static boolean timedOut(long sent, long now) { return now - sent >= RESPONSE_TIMEOUT_MS; }
    static int parcelUnits(ListTag items) {
        int units = 0;
        for (int i = 0; i < items.size(); i++) {
            var item = items.getCompound(i);
            // ItemStack's codec omits the default count of one.
            if (!item.getString("id").isBlank()) units += item.contains("count", Tag.TAG_ANY_NUMERIC) ? item.getInt("count") : 1;
        }
        return units;
    }

    static CompoundTag defaultDestination(String counter, List<CompoundTag> pickups, List<CompoundTag> warehouses) {
        var available = pickups.stream().filter(row -> !row.getBoolean("Unavailable")).toList();
        if (!counter.isBlank()) {
            // The city published a specific counter. Let the buyer choose if it has since closed.
            return available.stream().filter(row -> counter.equals(row.getString("Value"))).findFirst().orElse(null);
        }
        if (available.size() == 1) return available.getFirst();
        if (available.isEmpty() && warehouses.size() == 1 && !warehouses.getFirst().getBoolean("Unavailable"))
            return warehouses.getFirst();
        return null;
    }

    static void selectStock(CompoundTag choices, CompoundTag selected) {
        var stock = choices.getList("Stock", Tag.TAG_COMPOUND);
        stock.removeIf(raw -> ((CompoundTag) raw).getString("Value").equals(selected.getString("Value")));
        stock.add(0, selected.copy());
        choices.put("Stock", stock);
    }
    public static boolean validNumber(String key, String value) {
        try {
            if (value == null || !value.matches("[0-9]{1,19}")) return false;
            long number = Long.parseLong(value);
            return number >= (Set.of("Tariff","Rate","DispatchFee","Salary","Tax","TaxBps","Budget","Minimum","Target","Maximum","ImportQuota","ExportQuota").contains(key) ? 0 : 1);
        } catch (NumberFormatException ignored) { return false; }
    }
    public static boolean validNumber(net.minecraft.nbt.CompoundTag field,String value){
        if(value==null||!value.matches("[0-9]{1,19}"))return false;
        try{long n=Long.parseLong(value);boolean valid=field.contains("Min")?n>=field.getLong("Min"):field.getString("Source").equals("0")?n>=0:validNumber(field.getString("Key"),value);return valid&&(!field.contains("Max")||n<=field.getLong("Max"));}
        catch(NumberFormatException ignored){return false;}
    }
    public static boolean validPercent(String value){try{percentBasisPoints(value);return true;}catch(IllegalArgumentException|ArithmeticException ignored){return false;}}
    public static long percentBasisPoints(String value){
        if(value==null||!value.matches("[0-9]{1,3}(?:[.,][0-9]{1,2})?"))throw new IllegalArgumentException("percent");
        long basisPoints=new java.math.BigDecimal(value.replace(',','.')).movePointRight(2).longValueExact();
        if(basisPoints<0||basisPoints>10000)throw new IllegalArgumentException("percent");return basisPoints;
    }
    public static int scrollLimit(int content, int viewport) { return Math.max(0, content - Math.max(0, viewport)); }
    public static float ease(long elapsed, long duration) {
        float t = Math.max(0, Math.min(1, elapsed / (float)Math.max(1, duration)));
        return 1 - (1 - t) * (1 - t) * (1 - t);
    }
}
