package com.example.examplemod.alliance;

import com.example.examplemod.social.ChatReactions;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

/** Additive storage: no migration of CityManager, economy or Alpha city data. */
public final class AllianceSavedData extends SavedData {
    private static final String NAME = "ccec_alliances";
    public final AllianceBook book;
    private final boolean available;

    public AllianceSavedData() { this(true); }
    private AllianceSavedData(boolean available) {
        this.available=available;
        book=new AllianceBook(available);
    }

    private static AllianceSavedData quarantine(RuntimeException failure) {
        com.mojang.logging.LogUtils.getLogger().error("Cannot load ccec_alliances. State actions are disabled and original data retained.",failure);
        return new AllianceSavedData(false);
    }

    /** Existing HUD and chat consumers see an empty, immutable view when recovery is required. */
    public static AllianceSavedData get(MinecraftServer server) {
        try {
            return fromStorage(server.overworld().getDataStorage(),
                    () -> server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(NAME+".dat"));
        } catch (RuntimeException failure) {
            return quarantine(failure);
        }
    }

    /** Permission and deletion checks must distinguish a new world from an unreadable registry. */
    public static AllianceSavedData tryGet(MinecraftServer server) {
        var data=get(server);
        return data.available ? data : null;
    }

    static AllianceSavedData fromStorage(DimensionDataStorage storage, Supplier<Path> file) {
        return storage.computeIfAbsent(new Factory<>(() -> {
            // DimensionDataStorage also invokes the supplier when the outer compressed file fails to open.
            Path path=file.get();
            if (Files.notExists(path,LinkOption.NOFOLLOW_LINKS)) return new AllianceSavedData();
            return quarantine(new IllegalStateException("Existing state data could not be read: "+path));
        }, (root,lookup) -> {
            try { return load(root,lookup); }
            catch (RuntimeException failure) { return quarantine(failure); }
        },null),NAME);
    }

    @Override public void setDirty(boolean dirty) {
        if (available) super.setDirty(dirty);
    }

    public static AllianceSavedData load(CompoundTag root,HolderLookup.Provider lookup){
        int version=root.getInt("Version");
        if(!root.contains("Version",Tag.TAG_INT) || version<1 || version>2)
            throw new IllegalStateException("Unsupported CCEC alliance storage version");
        if (!(root.get("Alliances") instanceof ListTag entries)
                || !entries.isEmpty() && entries.getElementType()!=Tag.TAG_COMPOUND)
            throw new IllegalStateException("Missing or unreadable list of states");
        var data=new AllianceSavedData();var seen=new HashSet<UUID>();
        for(Tag raw:root.getList("Alliances",10)){
            var t=(CompoundTag)raw;if(!t.hasUUID("Id")||!AllianceBook.validText(t.getString("Name"),48,false)||!AllianceBook.validText(t.getString("Description"),180,true))throw new IllegalStateException("Invalid saved alliance");
            var a=new AllianceBook.Alliance(t.getUUID("Id"),t.getString("Name"),t.getString("Description"),t.getInt("Color")&0xFFFFFF,Math.floorMod(t.getInt("Emblem"),3));a.revision=Math.max(1,t.getLong("Revision"));
            for(Tag item:t.getList("Cities",10)){var c=(CompoundTag)item;if(!c.hasUUID("Id")||!seen.add(c.getUUID("Id")))throw new IllegalStateException("Duplicate alliance city");UUID id=c.getUUID("Id");a.cities.add(id);if(c.hasUUID("Representative"))a.representatives.put(id,c.getUUID("Representative"));}
            if(a.cities.isEmpty()||a.cities.size()>AllianceBook.MAX_CITIES)throw new IllegalStateException("Invalid alliance size");
            if (version>=2 && t.getBoolean("Founded")) readState(a,t);
            else if (t.contains("Capital") || t.contains("Charter") || t.contains("Trusts"))
                throw new IllegalStateException("State with missing founding status");
            for(Tag item:t.getList("Invites",10)){var i=(CompoundTag)item;if(i.hasUUID("City"))a.invitations.put(i.getUUID("City"),i.getLong("Expires"));}
            for(Tag item:t.getList("Proposals",10)) readMotion(a,(CompoundTag)item,version);
            var history=t.getList("CouncilHistory",Tag.TAG_COMPOUND);
            if (history.size()>CouncilMinutes.LIMIT) throw new IllegalStateException("Council history too large");
            for (var entry : history) a.history.addLast(CouncilMinutes.load((CompoundTag)entry));
            for(Tag item:t.getList("Chat",10)){var m=(CompoundTag)item;if(!AllianceBook.validText(m.getString("Text"),256,false))throw new IllegalStateException("Invalid saved alliance message");a.chat.add(new AllianceBook.Message(m.getUUID("Id"),m.getUUID("Author"),m.getUUID("City"),m.getString("Name"),m.getString("Text"),m.getLong("Time"),ChatReactions.load(m,id -> true)));}
            if(a.invitations.size()>32||a.proposals.size()>16||a.chat.size()>200||data.book.alliances.putIfAbsent(a.id,a)!=null)throw new IllegalStateException("Invalid alliance storage limits");
        }
        if(data.book.alliances.size()>256)throw new IllegalStateException("Too many alliances");
        // Validate both ends only after all states have been loaded. Missing states cannot confer access.
        for (var a : data.book.all()) {
            a.trusts.removeIf(id -> data.book.get(id)==null || !data.book.get(id).founded || a.id.equals(id));
            a.access.values().forEach(grants -> grants.retainAll(a.trusts));
            a.access.values().removeIf(Set::isEmpty);
        }
        for(Tag raw:root.getList("Requests",10)){var t=(CompoundTag)raw;if(t.hasUUID("Id"))data.book.requests.add(t.getUUID("Id"));}
        while(data.book.requests.size()>4096)data.book.requests.remove(data.book.requests.iterator().next());return data;
    }
    @Override public CompoundTag save(CompoundTag root,HolderLookup.Provider lookup){
        if (!available) throw new IllegalStateException("Cannot overwrite quarantined state data");
        root.putInt("Version",2);var list=new ListTag();for(var a:book.all()){
            var t=new CompoundTag();t.putUUID("Id",a.id);t.putString("Name",a.name);t.putString("Description",a.description);t.putInt("Color",a.color);t.putInt("Emblem",a.emblem);t.putLong("Revision",a.revision);
            var cities=new ListTag();for(UUID id:a.cities){var c=new CompoundTag();c.putUUID("Id",id);if(a.representatives.containsKey(id))c.putUUID("Representative",a.representatives.get(id));cities.add(c);}t.put("Cities",cities);
            var invites=new ListTag();a.invitations.forEach((id,expires)->{var i=new CompoundTag();i.putUUID("City",id);i.putLong("Expires",expires);invites.add(i);});t.put("Invites",invites);
            if (a.founded) writeState(a,t);
            var proposals=new ListTag();
            for(var p:a.proposals.values()) proposals.add(writeMotion(p));
            t.put("Proposals",proposals);
            var history=new ListTag();
            for (var minutes : a.history) history.add(minutes.save());
            t.put("CouncilHistory",history);
            var chat=new ListTag();for(var m:a.chat){var v=new CompoundTag();v.putUUID("Id",m.id());v.putUUID("Author",m.author());v.putUUID("City",m.city());v.putString("Name",m.name());v.putString("Text",m.text());v.putLong("Time",m.time());m.reactions().save(v);chat.add(v);}t.put("Chat",chat);list.add(t);
        }root.put("Alliances",list);var requests=new ListTag();for(UUID id:book.requests){var t=new CompoundTag();t.putUUID("Id",id);requests.add(t);}root.put("Requests",requests);return root;
    }

    private static void writeState(AllianceBook.Alliance a, CompoundTag tag) {
        tag.putBoolean("Founded",true);
        tag.putString("ProjectName",a.projectName.isEmpty()?a.name:a.projectName);
        tag.putUUID("Capital",a.capital);
        tag.putString("Charter",a.charter);
        if (a.leader!=null) {
            tag.putUUID("Leader",a.leader);
            tag.putUUID("LeaderCity",a.leaderCity);
            tag.putLong("TermEnds",a.termEnds);
        }
        var trusts = new ListTag();
        for (var other : a.trusts) {
            var trust = new CompoundTag();
            trust.putUUID("State",other);
            var grants = new ListTag();
            a.access.forEach((city,targets) -> {
                if (targets.contains(other)) grants.add(NbtUtils.createUUID(city));
            });
            trust.put("Access",grants);
            trusts.add(trust);
        }
        tag.put("Trusts",trusts);
    }

    private static void readState(AllianceBook.Alliance a, CompoundTag tag) {
        a.charter=tag.getString("Charter");
        a.projectName=tag.contains("ProjectName")?tag.getString("ProjectName"):a.name;
        if (!AllianceBook.validText(a.projectName,48,false)) throw new IllegalStateException("Invalid state project name");
        if (!tag.hasUUID("Capital") || !a.cities.contains(tag.getUUID("Capital"))
                || !AllianceBook.validText(a.charter,256,false)) throw new IllegalStateException("Invalid state charter or capital");
        a.founded=true;
        a.capital=tag.getUUID("Capital");
        if (tag.hasUUID("Leader") && tag.hasUUID("LeaderCity") && a.cities.contains(tag.getUUID("LeaderCity"))
                && tag.getLong("TermEnds")>0) {
            a.leader=tag.getUUID("Leader");
            a.leaderCity=tag.getUUID("LeaderCity");
            a.termEnds=tag.getLong("TermEnds");
        }
        var trusts=tag.getList("Trusts",Tag.TAG_COMPOUND);
        if (trusts.size()>=AllianceBook.MAX_ALLIANCES) throw new IllegalStateException("Too many state trusts");
        for (var entry : trusts) {
            var trust=(CompoundTag)entry;
            if (!trust.hasUUID("State")) continue;
            UUID other=trust.getUUID("State");
            if (!a.trusts.add(other)) continue;
            var grants=trust.getList("Access",Tag.TAG_INT_ARRAY);
            if (grants.size()>AllianceBook.MAX_CITIES) continue;
            for (var grant : grants) {
                if (((IntArrayTag)grant).size()!=4) continue;
                UUID city=NbtUtils.loadUUID(grant);
                if (a.cities.contains(city)) a.access.computeIfAbsent(city,id->new LinkedHashSet<>()).add(other);
            }
        }
    }

    private static CompoundTag writeMotion(AllianceBook.Proposal p) {
        var tag = new CompoundTag();
        tag.putUUID("Id",p.id);
        tag.putString("Kind",p.kind.name());
        if (p.target!=null) tag.putUUID("Target",p.target);
        tag.putString("Text",p.text);
        if (p.kind==AllianceBook.Action.FOUND) tag.putString("StateName",p.stateName);
        tag.putInt("Color",p.color);
        tag.putInt("Emblem",p.emblem);
        tag.putLong("Expires",p.expires);
        var electorate=new ListTag();
        for (UUID id : p.electorate) {
            var entry=new CompoundTag();
            entry.putUUID("City",id);
            if (p.owners.containsKey(id)) entry.putUUID("Owner",p.owners.get(id));
            if (p.delegates.containsKey(id)) entry.putUUID("Delegate",p.delegates.get(id));
            electorate.add(entry);
        }
        tag.put("Electorate",electorate);
        var votes=new ListTag();
        p.votes.forEach((id,yes) -> {
            var entry=new CompoundTag();
            entry.putUUID("City",id);
            entry.putBoolean("Yes",yes);
            votes.add(entry);
        });
        tag.put("Votes",votes);
        return tag;
    }

    private static void readMotion(AllianceBook.Alliance a, CompoundTag tag, int version) {
        var kind=AllianceBook.Action.valueOf(tag.getString("Kind"));
        boolean legacy = switch (kind) { case INVITE, EXCLUDE, RENAME -> true; default -> false; };
        if (!AllianceBook.isMotion(kind) || (!legacy && version<2)
                || (!a.founded && !AllianceBook.draftMotion(kind)) || (a.founded && kind==AllianceBook.Action.FOUND))
            throw new IllegalStateException("Invalid council proposal");
        UUID target=tag.hasUUID("Target") ? tag.getUUID("Target") : null;
        boolean required=switch(kind) {
            case INVITE,EXCLUDE,FOUND,CAPITAL,ELECT,TRUST,UNTRUST,PAYOUT -> true;
            default -> false;
        };
        if (required && target==null) throw new IllegalStateException("Missing council target");
        var eligible = new LinkedHashSet<>(a.cities);
        if (kind==AllianceBook.Action.EXCLUDE && !a.founded) eligible.remove(target);
        var p=new AllianceBook.Proposal(tag.getUUID("Id"),kind,target,tag.getString("Text"),eligible,
                tag.getLong("Expires"),tag.getInt("Color"),tag.getInt("Emblem"));
        if (kind==AllianceBook.Action.FOUND) {
            p.stateName=tag.contains("StateName")?tag.getString("StateName"):a.name;
            if (!AllianceBook.validText(p.stateName,48,false)) throw new IllegalStateException("Invalid founding name");
        }
        var seen=new HashSet<UUID>();
        for (Tag item : tag.getList("Electorate",Tag.TAG_COMPOUND)) {
            var entry=(CompoundTag)item;
            UUID city=entry.getUUID("City");
            if (!seen.add(city)) throw new IllegalStateException("Duplicate electoral seat");
            if (entry.hasUUID("Owner")) p.owners.put(city,entry.getUUID("Owner"));
            if (entry.hasUUID("Delegate")) p.delegates.put(city,entry.getUUID("Delegate"));
        }
        if (!seen.equals(eligible) || seen.isEmpty() || !AllianceBook.validText(p.text,256,true)
                || !legacy && (!p.owners.keySet().equals(eligible) || !p.mayors() && !p.delegates.keySet().equals(eligible)))
            throw new IllegalStateException("Incomplete council electorate");
        for (Tag item : tag.getList("Votes",Tag.TAG_COMPOUND)) {
            var vote=(CompoundTag)item;
            UUID city=vote.getUUID("City");
            if (!seen.contains(city) || p.votes.put(city,vote.getBoolean("Yes"))!=null)
                throw new IllegalStateException("Invalid council vote");
        }
        if (kind==AllianceBook.Action.RESOLUTION && (p.text.isBlank() || target!=null || !Boolean.TRUE.equals(p.votes.get(p.sponsor()))))
            throw new IllegalStateException("Invalid council resolution");
        if (p.yes()>=p.majority() || p.no()>seen.size()-p.majority() || a.proposals.putIfAbsent(p.id,p)!=null)
            throw new IllegalStateException("Duplicate or closed council proposal");
    }
}
