package com.example.examplemod.city;

import com.example.examplemod.economy.StateTreasuries;
import java.util.*;

/** One calculation for preview, consent and settlement. Amounts are whole server credits. */
record WarCharge(long fine,long damages,Map<UUID,Long> cities,long tariff,long balance) {
    static WarCharge losses(UUID loser,UUID defender,WarFront front,Set<CityPlot> taken,StateTreasuries funds) {
        long damage=0,local=0;
        var rebuild=new TreeMap<UUID,Long>();
        for (var plot:taken) {
            var title=front.title(plot);
            if (!loser.equals(title.state())) continue;
            damage+=2000;
            // The city is already its own reconstruction fund. A self-transfer would be circular.
            if (title.city()!=null && !loser.equals(title.city())) {
                local+=1000;
                rebuild.merge(title.city(),1000L,Long::sum);
            }
        }
        long tariff=10000+damage+local;
        long balance=funds==null?0:funds.balance(loser);
        long due=loser.equals(defender)?Math.min(tariff,funds==null?0:funds.defenceBudget(loser)):tariff;
        if (due==tariff) return new WarCharge(10000,damage,rebuild,tariff,balance);
        // Cumulative rounding preserves the exact cap. City shares are stable across save/load.
        long weight=0,allocated=0;
        for (var entry:rebuild.entrySet()) {
            weight+=entry.getValue();
            long next=due*weight/tariff;
            entry.setValue(next-allocated);
            allocated=next;
        }
        rebuild.values().removeIf(value->value==0);
        long scaledDamage=due*damage/tariff;
        return new WarCharge(due-allocated-scaledDamage,scaledDamage,rebuild,tariff,balance);
    }

    WarView.Quote quote() {
        long total=fine+damages;
        for (long amount:cities.values()) total+=amount;
        return new WarView.Quote(total,balance,Math.max(0,total-balance),tariff);
    }
}
