package com.example.examplemod.projectboard;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.function.BiPredicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;

/** Fixed-price work. Taking a job grants no access to the project warehouse. */
final class BoardContracts {
    private static final int LIMIT=16;
    private enum State { OPEN, WORKING, REVIEW, PAID, CANCELLED }
    private static final class Job {
        final UUID id;
        final String title;
        final long wage;
        final int stage;
        UUID worker;
        String name="", note="";
        State state=State.OPEN;
        Job(UUID id,String title,long wage,int stage){
            this.id=id;this.title=title;this.wage=wage;this.stage=stage;
        }
        boolean active(){return state!=State.PAID && state!=State.CANCELLED;}
    }
    private final LinkedHashMap<UUID,Job> jobs=new LinkedHashMap<>();

    long reserved(){
        long amount=0;
        for(var job:jobs.values())if(job.active())amount=Math.addExact(amount,job.wage);
        return amount;
    }
    int openings(){return (int)jobs.values().stream().filter(j->j.state==State.OPEN).count();}

    boolean apply(BoardTrade.Request request, ServerPlayer player, boolean manager, int stage,
                  long available, long maximum, BiPredicate<UUID,Long> payout){
        var id=player.getUUID();
        var task=jobs.get(request.order());
        var note=request.text().strip();
        if(request.action()==BoardTrade.Action.POST){
            if(!manager || note.isBlank() || note.length()>96 || request.price()<=0
                    || request.price()>Math.min(available,maximum)
                    || jobs.values().stream().filter(Job::active).count()>=LIMIT)return false;
            var job=new Job(UUID.randomUUID(),note,request.price(),stage);
            jobs.put(job.id,job);
            return true;
        }
        if(task==null || !task.active() || task.stage!=stage)return false;
        boolean worker=id.equals(task.worker);
        switch(request.action()){
            case CLAIM -> {
                if(manager || task.state!=State.OPEN)return false;
                task.worker=id;
                task.name=com.example.examplemod.auth.PlayerNames.name(player);
                task.state=State.WORKING;
            }
            case RELEASE -> {
                if(!worker || task.state!=State.WORKING)return false;
                task.worker=null;task.name="";task.note="";task.state=State.OPEN;
            }
            case SUBMIT -> {
                if(!worker || task.state!=State.WORKING)return false;
                task.state=State.REVIEW;
            }
            case RETURN -> {
                if(!manager || worker || task.state!=State.REVIEW || note.isBlank() || note.length()>96)return false;
                task.note=note;task.state=State.WORKING;
            }
            case PAY -> {
                if(!manager || worker || task.state!=State.REVIEW || !payout.test(task.worker,task.wage))return false;
                task.state=State.PAID;task.note="";
            }
            case CANCEL -> {
                if(!manager || task.state==State.REVIEW || (task.worker!=null && note.isBlank()))return false;
                task.note=note;task.state=State.CANCELLED;
            }
            default -> {return false;}
        }
        // Bound both the packet and the server history, never evict a live obligation.
        if(jobs.values().stream().filter(j->!j.active()).count()>LIMIT){
            var oldest=jobs.values().stream().filter(j->!j.active()).findFirst().orElseThrow();
            jobs.remove(oldest.id);
        }
        return true;
    }

    ListTag exchangeRows(boolean mine,UUID viewer){
        var rows=new ListTag();
        for(var job:jobs.values()){
            if(mine ? !job.active() || !viewer.equals(job.worker) : job.state!=State.OPEN)continue;
            var row=new CompoundTag();
            row.putUUID("Id",job.id);
            row.putString("Title",job.title);
            row.putLong("Price",job.wage);
            row.putString("Status",job.state.name());
            rows.add(row);
        }
        return rows;
    }

    ListTag save(){
        var list=new ListTag();
        for(var j:jobs.values()){
            var row=new CompoundTag();
            row.putUUID("Id",j.id);row.putString("Title",j.title);row.putLong("Wage",j.wage);
            row.putInt("Stage",j.stage);row.putString("Status",j.state.name());
            if(j.worker!=null)row.putUUID("Worker",j.worker);
            row.putString("Name",j.name);row.putString("Note",j.note);
            list.add(row);
        }
        return list;
    }
    void load(ListTag list,int stage,boolean running){
        jobs.clear();
        for(var raw:list){
            var row=(CompoundTag)raw;
            var job=new Job(row.getUUID("Id"),row.getString("Title"),row.getLong("Wage"),row.getInt("Stage"));
            job.state=State.valueOf(row.getString("Status"));
            job.worker=row.hasUUID("Worker")?row.getUUID("Worker"):null;
            job.name=row.getString("Name");job.note=row.getString("Note");
            if(job.wage<=0 || job.title.isBlank() || job.title.length()>96 || job.note.length()>96
                    || job.stage<0 || job.stage>stage || job.active() && (!running || job.stage!=stage)
                    || job.state!=State.CANCELLED && (job.state==State.OPEN)!=(job.worker==null)
                    || jobs.putIfAbsent(job.id,job)!=null || jobs.size()>2*LIMIT)
                throw new IllegalStateException("Invalid construction contract");
        }
    }
}
