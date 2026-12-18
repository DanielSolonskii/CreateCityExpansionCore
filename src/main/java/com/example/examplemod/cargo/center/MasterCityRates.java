package com.example.examplemod.cargo.center;

import java.util.ArrayDeque;
import java.util.Deque;
import com.example.examplemod.cargo.center.MasterCityTradeBook.Direction;
import com.example.examplemod.cargo.center.MasterCityTradeBook.Policy;
import com.example.examplemod.cargo.center.MasterCityTradeBook.Sample;

/** Prices are indicative until a new contract or import batch freezes its terms. */
public final class MasterCityRates {
    static final int CAPACITY = 48;
    private static final int STRIDE = 5;

    private MasterCityRates() {}

    static long bidCeiling(Policy policy, long maximum) {
        return ceiling(policy.buyPrice(),policy.sellPrice(),policy.sensitivity(),policy.direction()==Direction.BOTH,maximum);
    }

    private static long ceiling(long buy,long sell,int sensitivity,boolean both,long maximum) {
        long highest = shift(buy,sensitivity,1,maximum);
        if (!both) return highest;
        // Even a sale at the lowest rate followed by a purchase at the highest must lose 1 CR.
        return Math.min(highest, buy + (sell-buy-1)/2);
    }

    public record Range(long minBid,long maxBid,long minAsk,long maxAsk) {}

    /** Indicative limits for the editor. Existing city listings can further limit a new bid. */
    public static Range preview(long buy,long sell,int sensitivity,boolean both,long maximum) {
        if(buy<1||sell<1||buy>maximum||sell>maximum||sensitivity<0||sensitivity>50||both&&buy>=sell)
            throw new IllegalArgumentException("master_policy_invalid");
        long high=ceiling(buy,sell,sensitivity,both,maximum);
        long low=shift(sell,sensitivity,-1,maximum);
        return new Range(shift(buy,sensitivity,-1,maximum),high,both?Math.max(low,high+1):low,shift(sell,sensitivity,1,maximum));
    }

    private static long shift(long base, int sensitivity, double pressure, long maximum) {
        if (sensitivity == 0 || pressure == 0) return base;
        return Math.clamp(Math.round(base * (1.0 + pressure * sensitivity / 100.0)), 1, maximum);
    }

    static Sample quote(Policy policy, long time, int stock, int inbound, int supply,
                        long maximum, long cheapestCityListing) {
        if (stock < 0 || inbound < 0 || supply < 0 || cheapestCityListing < 0)
            throw new IllegalArgumentException("Invalid market observation");
        long balance = (long) policy.target() - stock - inbound;
        // An offer can be withdrawn before pickup. Give it half the weight of an actual dispatch.
        double pressure = (balance - Math.min(supply, policy.target()) * .5) / Math.max(1, policy.target());
        pressure = Math.clamp(pressure, -1.0, 1.0);
        long ceiling = bidCeiling(policy, maximum);
        long bid = Math.min(shift(policy.buyPrice(), policy.sensitivity(), pressure, maximum), ceiling);
        long ask = shift(policy.sellPrice(), policy.sensitivity(), pressure, maximum);
        if (policy.direction() == Direction.BOTH) ask = Math.max(ask, ceiling + 1);
        // Older listings keep their original price. Do not lift the bid above them after a rule edit.
        if (cheapestCityListing > 1 && policy.sensitivity() > 0) bid = Math.min(bid, cheapestCityListing - 1);
        return new Sample(time, stock, inbound, (int) Math.max(0, balance), supply, bid, ask);
    }

    static void append(Deque<Sample> samples, Sample sample) {
        if (!samples.isEmpty() && samples.getLast().time() / 60_000 == sample.time() / 60_000)
            samples.removeLast();
        if (samples.size() == CAPACITY) samples.removeFirst();
        samples.addLast(sample);
    }

    static long[] encode(Deque<Sample> samples) {
        long[] packed = new long[samples.size() * STRIDE];
        int i = 0;
        for (var point : samples) {
            packed[i++] = point.time();
            packed[i++] = ((long) point.stock() << 32) | point.inbound();
            packed[i++] = ((long) point.demand() << 32) | point.supply();
            packed[i++] = point.bid();
            packed[i++] = point.ask();
        }
        return packed;
    }

    static Deque<Sample> decode(long[] packed, long now) {
        if (packed.length % STRIDE != 0 || packed.length > STRIDE * CAPACITY)
            throw new IllegalArgumentException("Invalid market history length");
        Deque<Sample> samples = new ArrayDeque<>();
        for (int i = 0; i < packed.length; i += STRIDE) {
            var sample = new Sample(packed[i], (int) (packed[i+1] >>> 32), (int) packed[i+1],
                    (int) (packed[i+2] >>> 32), (int) packed[i+2], packed[i+3], packed[i+4]);
            if (sample.time() > now || (!samples.isEmpty() && samples.getLast().time() >= sample.time()))
                throw new IllegalArgumentException("Invalid market sample time");
            samples.addLast(sample);
        }
        return samples;
    }
}
