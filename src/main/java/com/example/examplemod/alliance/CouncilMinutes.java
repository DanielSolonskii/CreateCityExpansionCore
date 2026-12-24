package com.example.examplemod.alliance;

import java.util.*;
import net.minecraft.nbt.*;
import com.example.examplemod.alliance.AllianceBook.*;

/** Frozen at the close of voting. A past seat must never resolve to a new member or grant rights. */
record CouncilMinutes(UUID id, Action kind, Outcome outcome, long closed, String text, String stateName,
                      String previousName, String targetName, String sponsor, int color, int emblem,
                      UUID candidate, List<Seat> seats) {
    static final int LIMIT = 32;
    enum Outcome { PASSED, REJECTED, EXPIRED, CANCELLED, WITHDRAWN }
    record Seat(String city, int vote) {}

    static CouncilMinutes capture(AllianceBook book, Alliance state, Proposal p, Map<UUID,CityRef> cities,
                                  Outcome outcome, long time) {
        String target = "";
        if (p.target != null) {
            if (p.kind == Action.TRUST || p.kind == Action.UNTRUST) {
                var other = book.get(p.target);
                target = other == null ? "—" : other.name;
            } else target = cityName(cities,p.target);
        }
        return new CouncilMinutes(p.id,p.kind,outcome,time,p.text,p.stateName,
                p.kind == Action.RENAME ? state.name : "",target,cityName(cities,p.sponsor()),
                p.color,p.emblem,p.kind == Action.ELECT ? p.delegates.get(p.target) : null,rollCall(p,cities));
    }

    static List<Seat> rollCall(Proposal p, Map<UUID,CityRef> cities) {
        var seats = new ArrayList<Seat>();
        for (var city : p.electorate) {
            var vote = p.votes.get(city);
            seats.add(new Seat(cityName(cities,city),vote == null ? 0 : vote ? 1 : -1));
        }
        return List.copyOf(seats);
    }

    private static String cityName(Map<UUID,CityRef> cities, UUID city) {
        var c = city == null ? null : cities.get(city);
        return c != null && AllianceBook.validText(c.name(),128,false) ? c.name() : "—";
    }

    int yes() { return (int)seats.stream().filter(s -> s.vote == 1).count(); }
    int no() { return (int)seats.stream().filter(s -> s.vote == -1).count(); }
    int needed() { return kind == Action.FOUND || kind == Action.DISSOLVE ? seats.size() : seats.size()/2+1; }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("Id",id);
        tag.putString("Kind",kind.name());
        tag.putString("Outcome",outcome.name());
        tag.putLong("Closed",closed);
        tag.putString("Text",text);
        tag.putString("StateName",stateName);
        tag.putString("PreviousName",previousName);
        tag.putString("TargetName",targetName);
        tag.putString("Sponsor",sponsor);
        tag.putInt("Color",color);
        tag.putInt("Emblem",emblem);
        if (candidate != null) tag.putUUID("Candidate",candidate);
        tag.put("Seats",writeSeats(seats));
        return tag;
    }

    static ListTag writeSeats(List<Seat> seats) {
        var list = new ListTag();
        for (var seat : seats) {
            var row = new CompoundTag();
            row.putString("Name",seat.city);
            row.putByte("Vote",(byte)seat.vote);
            list.add(row);
        }
        return list;
    }

    static CouncilMinutes load(CompoundTag tag) {
        var kind = Action.valueOf(tag.getString("Kind"));
        var result = Outcome.valueOf(tag.getString("Outcome"));
        var list = tag.getList("Seats",Tag.TAG_COMPOUND);
        if (!AllianceBook.isMotion(kind) || list.isEmpty() || list.size() > AllianceBook.MAX_CITIES
                || !AllianceBook.validText(tag.getString("Text"),256,true)
                || !AllianceBook.validText(tag.getString("StateName"),48,true)
                || !AllianceBook.validText(tag.getString("PreviousName"),48,true)
                || !AllianceBook.validText(tag.getString("TargetName"),128,true)
                || !AllianceBook.validText(tag.getString("Sponsor"),128,false))
            throw new IllegalStateException("Invalid council minutes");
        var seats = new ArrayList<Seat>();
        for (var raw : list) {
            var row = (CompoundTag)raw;
            int vote = row.getByte("Vote");
            if (Math.abs(vote)>1 || !AllianceBook.validText(row.getString("Name"),128,false))
                throw new IllegalStateException("Invalid council seat");
            seats.add(new Seat(row.getString("Name"),vote));
        }
        var minutes = new CouncilMinutes(tag.getUUID("Id"),kind,result,tag.getLong("Closed"),
                tag.getString("Text"),tag.getString("StateName"),tag.getString("PreviousName"),
                tag.getString("TargetName"),tag.getString("Sponsor"),tag.getInt("Color"),tag.getInt("Emblem"),
                tag.hasUUID("Candidate") ? tag.getUUID("Candidate") : null,List.copyOf(seats));
        if ((result == Outcome.PASSED) != (minutes.yes() >= minutes.needed())
                || (result == Outcome.REJECTED) != (minutes.no() > seats.size()-minutes.needed()))
            throw new IllegalStateException("Inconsistent council result");
        return minutes;
    }
}
