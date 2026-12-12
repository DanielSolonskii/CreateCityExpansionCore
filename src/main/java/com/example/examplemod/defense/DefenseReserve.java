package com.example.examplemod.defense;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

/** Persisted with the city. Active time is a wall-clock deadline, suspended time a duration. */
public final class DefenseReserve {
    public static final long HOUR = 3_600_000L;
    static final long CAP = 96 * HOUR;
    BlockPos anchor;
    Direction facing = Direction.NORTH;
    int tier;
    boolean paused;
    private long time;

    public long remaining(long now) {
        return Math.clamp(running() ? time - now : time, 0, CAP);
    }
    boolean running() { return tier > 0 && !paused; }
    void configure(int nextTier, boolean nextPaused, long now) {
        long left = remaining(now);
        tier = nextTier;
        paused = nextPaused;
        time = running() ? now + left : left;
    }
    public void restrictTier(int unlocked) {
        if (tier > unlocked) configure(unlocked,paused,System.currentTimeMillis());
    }
    int load(int count, boolean simulate, long now) {
        if (tier == 0) return 0;
        long left = remaining(now);
        int accepted = Math.min(count, (int)((CAP-left)/HOUR));
        if (!simulate && accepted > 0) time = (running()?now:0) + left + accepted*HOUR;
        return accepted;
    }
    public CompoundTag save() {
        var tag = new CompoundTag();
        if(anchor!=null)tag.putLong("Anchor",anchor.asLong());
        tag.putString("Facing",facing.getName());
        tag.putInt("Tier",tier); tag.putLong("Time",time); tag.putBoolean("Paused",paused);
        return tag;
    }
    public void read(CompoundTag tag) {
        anchor=tag.contains("Anchor")?BlockPos.of(tag.getLong("Anchor")):null;
        var dir=Direction.byName(tag.getString("Facing"));
        facing=dir!=null && dir.getAxis().isHorizontal()?dir:Direction.NORTH;
        tier=anchor==null?0:Math.clamp(tag.getInt("Tier"),0,4);
        time=tag.getLong("Time"); paused=tag.getBoolean("Paused");
    }
}
