package com.example.examplemod.city;

import net.minecraft.nbt.*;
import java.util.ArrayDeque;

final class ReputationScore {
    static final long DAY=86_400_000L;
    record Schedule(int second,int third,int last,double base,double mid,double high,double peak) {
        Schedule {
            third=Math.max(second,third);
            last=Math.max(third,last);
        }
        double rate(long elapsed) {
            return elapsed>=last*DAY?peak:elapsed>=third*DAY?high:elapsed>=second*DAY?mid:base;
        }
        double earned(long elapsed) {
            double days=Math.max(0,elapsed)/(double)DAY;
            return Math.min(days,second)*base + Math.clamp(days-second,0,third-second)*mid
                    + Math.clamp(days-third,0,last-third)*high + Math.max(0,days-last)*peak;
        }
    }

    enum Axis { PRODUCTION, AGGRESSION, DIPLOMACY }
    private final double[] losses=new double[3];
    long updated, peacefulSince;
    boolean paused;
    final ArrayDeque<String> history=new ArrayDeque<>();

    ReputationScore(long now) { updated=peacefulSince=now; }

    double loss(Axis axis) { return losses[axis.ordinal()]; }
    double debt() { return losses[0]+losses[1]+losses[2]; }
    double total() { return Math.max(0,1000-debt()); }

    void advance(long now,Schedule schedule,double multiplier) {
        if (now<=updated) return;
        if (!paused && debt()>0)
            restore((schedule.earned(now-peacefulSince)-schedule.earned(updated-peacefulSince))*multiplier);
        if (paused) peacefulSince=now;
        updated=now;
    }

    double restore(double amount) {
        double before=debt();
        if (before<=0 || amount<=0) return 0;
        double factor=Math.max(0,1-amount/before);
        for (int i=0;i<losses.length;i++) losses[i]*=factor;
        return before-debt();
    }

    double charge(Axis axis,double amount,boolean aggressive) {
        if (aggressive) peacefulSince=updated;
        double applied=Math.min(1000-loss(axis),amount);
        losses[axis.ordinal()]+=applied;
        return applied;
    }

    void log(String entry) {
        history.addFirst(entry);
        if (history.size()>20) history.removeLast();
    }

    CompoundTag save() {
        var tag=new CompoundTag();
        for (var axis:Axis.values()) tag.putDouble(axis.name(),loss(axis));
        tag.putLong("Updated",updated);
        tag.putLong("Peace",peacefulSince);
        tag.putBoolean("Paused",paused);
        var events=new ListTag();
        history.forEach(line->events.add(StringTag.valueOf(line)));
        tag.put("Events",events);
        return tag;
    }

    static ReputationScore load(CompoundTag tag) {
        var score=new ReputationScore(tag.getLong("Updated"));
        score.peacefulSince=tag.getLong("Peace");
        score.paused=tag.getBoolean("Paused");
        for (var axis:Axis.values()) score.losses[axis.ordinal()]=tag.getDouble(axis.name());
        for (var line:tag.getList("Events",Tag.TAG_STRING)) score.history.addLast(line.getAsString());
        return score;
    }
}
