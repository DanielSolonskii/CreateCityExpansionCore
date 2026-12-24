package com.example.examplemod.city;

/** Durations use simulation ticks, including on a paused integrated server. */
public final class KnockdownRules {
    private KnockdownRules() {}
    public static final int BLEED = 1200, COOLDOWN = 2400, SHIELD = 60, RANGE = 50;
    public enum Action {
        STOP(0), HELP(0), REVIVE(100), FINISH(40), GIVE_UP(60);
        public final int duration;
        Action(int ticks) { duration = ticks; }
    }

    public static int wounded(int remaining, float damage) {
        return Math.max(0, remaining - Math.round(Math.min(20, Math.max(0, damage)) * 60));
    }

    public static boolean canStart(boolean pvp, boolean bypass, long cooldownLeft) {
        return pvp && !bypass && cooldownLeft <= 0;
    }

    public static boolean valid(Action action, boolean self, boolean ally, double distanceSquared, boolean visible) {
        if (self) return action == Action.GIVE_UP;
        return distanceSquared <= 9 && visible && action == (ally ? Action.REVIVE : Action.FINISH);
    }
}
