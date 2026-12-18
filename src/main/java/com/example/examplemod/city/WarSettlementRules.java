package com.example.examplemod.city;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server rules are snapshotted for each war when both sides agree to fight. */
public final class WarSettlementRules {
    private WarSettlementRules() {}
    static final int MAX_HOURS=168;
    public static final ModConfigSpec SPEC;
    private static final ModConfigSpec.IntValue PERCENT, MIN, MAX, HOURS;
    static {
        var builder=new ModConfigSpec.Builder();
        PERCENT=builder.comment("Доля довоенных государственных земель, в процентах. Округление вниз.")
                .defineInRange("cessionPercent",5,0,100);
        MIN=builder.comment("Минимальная квота при наличии подходящих участков. Последнюю клетку передавать нельзя.")
                .defineInRange("minimumPlots",1,0,WarSettlement.MAX_PLOTS);
        MAX=builder.comment("Максимум участков за одну войну, включая добровольный мир. Ноль отключает передачу.")
                .defineInRange("maximumPlots",5,0,WarSettlement.MAX_PLOTS);
        HOURS=builder.comment("Часы реального времени на выбор участков после победы.")
                .defineInRange("settlementHours",24,1,MAX_HOURS);
        SPEC=builder.build();
    }
    private static int value(ModConfigSpec.IntValue opt) { return SPEC.isLoaded()?opt.get():opt.getDefault(); }
    static int limit(int donor,int recipient) {
        return limit(donor,recipient,value(PERCENT),value(MIN),value(MAX));
    }
    static int limit(int donor,int recipient,int percent,int min,int max) {
        int quota=Math.min(max,Math.max(min,donor*percent/100));
        return Math.max(0,Math.min(quota,Math.min(donor-1,StateLand.LIMIT-recipient)));
    }
    static long window() { return value(HOURS)*3_600_000L; }
}
