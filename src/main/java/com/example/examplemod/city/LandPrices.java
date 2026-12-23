package com.example.examplemod.city;

import java.util.ArrayList;
import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class LandPrices {
    public static final List<Integer> DEFAULT = List.of(0,100,250,500,750,1000,1500,2000,2500,3000);
    public static final ModConfigSpec SPEC;
    private static final List<ModConfigSpec.IntValue> VALUES = new ArrayList<>();
    private static List<Integer> active = DEFAULT;
    static {
        var builder = new ModConfigSpec.Builder();
        for (int i=0; i<DEFAULT.size(); i++) {
            int first=i*10+1, last=first+9;
            VALUES.add(builder.comment("Price per plot numbered "+first+" through "+last+". Zero means free.")
                .defineInRange("plots_"+first+"_to_"+last, DEFAULT.get(i).intValue(), 0, Integer.MAX_VALUE));
        }
        SPEC=builder.build();
    }
    private LandPrices() {}
    public static void loadForServer() { active=VALUES.stream().map(ModConfigSpec.IntValue::get).toList(); }
    public static List<Integer> active() { return active; }

    public record Band(int quantity,int unitPrice) {
        public long subtotal() {return (long)quantity*unitPrice;}
    }
    public static List<Band> breakdown(List<Integer> prices,int owned,int quantity) {
        if(prices.size()!=10 || owned<0 || quantity<0 || quantity>100 || owned>100-quantity)
            throw new IllegalArgumentException("Invalid plot range");
        var result=new ArrayList<Band>();
        for(int next=owned;next<owned+quantity;) {
            int count=Math.min(10-next%10,owned+quantity-next);
            result.add(new Band(count,prices.get(next/10)));
            next+=count;
        }
        return List.copyOf(result);
    }
    public static long total(List<Band> bands) {return bands.stream().mapToLong(Band::subtotal).sum();}

    public static List<Band> cityQuote(List<Integer> prices, int owned, java.util.Collection<CityPlot> plots,
                                       java.util.Set<Long> freePlots) {
        int free = 0;
        for (var plot : plots) if (freePlots.contains(plot.packedXZ())) free++;
        // Price neutral plots first so selection order cannot change the total.
        var paid = breakdown(prices, owned, plots.size() - free);
        if (free == 0) return paid;
        var result = new ArrayList<>(paid);
        result.add(new Band(free, 0));
        return List.copyOf(result);
    }
}
