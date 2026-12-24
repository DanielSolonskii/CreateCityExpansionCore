package com.example.examplemod.city;

import com.example.examplemod.auth.PlayerNames;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Public news in chronological order. Membership columns belong to their local edition. */
public final class CityGazette extends SavedData {
    public enum Kind { FOUNDED, JOINED, ALLIANCE, LEFT, NEWCOMER, FIRST_SERVICE, LEVEL, LEADER, ALLY, CITY_REGISTER, ANNOUNCE, MANIFESTO }
    public record Story(Kind kind, String subject, String place, String detail, long time) {
        public Story(Kind kind, String subject, String place, long time) { this(kind, subject, place, "", time); }
    }
    public record Seal(UUID war, String signer, boolean reparations, boolean forced) {}
    public record Article(long number, Story story, Seal seal) {
        public Article {
            if (number < 0 || (story.kind() == Kind.MANIFESTO) != (seal != null))
                throw new IllegalArgumentException("Invalid article");
        }
    }
    private record Entry(UUID city, UUID actor, Story story, long number, Seal seal) {
        Entry(UUID city, UUID actor, Story story) { this(city, actor, story, 0, null); }
    }
    private static final int ARCHIVE = 1024;
    public static final int EDITION = 24;
    private final List<Entry> entries = new ArrayList<>();
    private long revision;
    private boolean imported;

    public static CityGazette get(MinecraftServer server) {
        var paper = server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(CityGazette::new, CityGazette::load, null), "ccec_city_gazette");
        if (!paper.imported) paper.importArchive(server);
        return paper;
    }

    public long revision() { return revision; }

    public void newcomer(UUID player, String name, long time) {
        publish(Kind.NEWCOMER, null, player, name, "", time);
    }

    public void publish(Kind kind, UUID city, UUID actor, String subject, String place, long time) {
        publish(kind,city,actor,subject,place,"",time);
    }

    public void publish(Kind kind, UUID city, UUID actor, String subject, String place, String detail, long time) {
        if (kind == Kind.MANIFESTO) throw new IllegalArgumentException("Unsigned manifesto");
        append(city, actor, new Story(kind, bounded(subject), bounded(place), bounded(detail), time), null);
    }

    // Called after the order succeeds. Names, actual objective and mobilisation come from the server snapshot.
    void manifesto(WarView view, UUID actor, String signer, String text) {
        if (!"ok".equals(view.result())) return;
        var battle = view.mine();
        if (battle == null || !battle.a().equals(view.own()) || battle.phase() == WarView.Phase.FINISHED) return;
        if (entries.stream().anyMatch(e -> e.seal != null && e.seal.war.equals(battle.id()))) return;
        var a = view.side(battle.a());
        var b = view.side(battle.b());
        if (a == null || b == null) return;
        append(null, actor, new Story(Kind.MANIFESTO, bounded(a.name()), bounded(b.name()),
                cleanAddress(text), view.updated()), new Seal(battle.id(), bounded(signer), battle.reparations(), battle.phase() != WarView.Phase.OFFER));
    }

    public static final int ADDRESS_LIMIT = 128;
    public static String cleanAddress(String text) {
        var out = new StringBuilder();
        text.codePoints().filter(cp -> cp != 167 && Character.getType(cp) != Character.FORMAT
                && Character.getType(cp) != Character.SURROGATE)
                .map(cp -> Character.isISOControl(cp) || Character.isSpaceChar(cp) ? ' ' : cp)
                .forEach(out::appendCodePoint);
        return bounded(out.toString().strip().replaceAll(" +", " "));
    }

    private void append(UUID city, UUID actor, Story story, Seal seal) {
        entries.add(new Entry(city, actor, story, ++revision, seal));
        if (entries.size() > ARCHIVE) entries.removeFirst();
        setDirty();
    }

    private void importArchive(MinecraftServer server) {
        var cities = CityManager.get(server.overworld());
        var names = new java.util.HashMap<UUID,String>();
        java.util.function.Function<UUID,String> name = id -> names.computeIfAbsent(id,
                key -> com.example.examplemod.auth.PlayerNames.name(server,key));
        importArchive(cities,com.example.examplemod.community.CommunityData.get(server).audit,name);
    }

    void importArchive(CityManager cities, List<CompoundTag> audit, java.util.function.Function<UUID,String> name) {
        if (imported) return;
        var historical = new ArrayList<Entry>();
        for (var row : audit) {
            Kind kind = switch (row.getString("Action")) {
                case "joined" -> Kind.JOINED;
                case "left", "kicked" -> Kind.LEFT;
                case "ownership_transferred" -> Kind.LEADER;
                default -> null;
            };
            if (kind == null || !row.hasUUID("City") || !row.hasUUID("Actor") || row.getLong("Time") <= 0) continue;
            var city = cities.getCity(row.getUUID("City"));
            if (city == null) continue;
            var actor = row.getUUID("Actor");
            var target = row.hasUUID("Target") ? row.getUUID("Target") : actor;
            if (kind == Kind.LEADER && !row.hasUUID("Target")) continue;
            var subject = kind == Kind.LEFT ? target : actor;
            long time = row.getLong("Time");
            if (entries.stream().anyMatch(e -> city.getId().equals(e.city) && e.actor.equals(subject) &&
                    e.story.kind == kind && Math.abs(e.story.time-time) < 5000)) continue;
            historical.add(new Entry(city.getId(),subject,new Story(kind,bounded(name.apply(subject)),bounded(city.getName()),
                    kind == Kind.LEADER ? bounded(name.apply(target)) : "",time)));
        }
        entries.addAll(historical);
        for (var city : cities.getCities()) {
            if (entries.stream().noneMatch(e -> city.getId().equals(e.city))) {
                entries.add(new Entry(city.getId(),city.getOwner(),new Story(Kind.CITY_REGISTER,bounded(city.getName()),
                        bounded(name.apply(city.getOwner())),Integer.toString(city.getLevel()),0)));
            }
        }
        entries.sort(java.util.Comparator.comparingLong(e -> e.story.time));
        if (entries.size() > ARCHIVE) entries.subList(0,entries.size()-ARCHIVE).clear();
        imported = true;
        revision++;
        setDirty();
    }

    private static String bounded(String name) {
        int end = Math.min(128, name.length());
        if (end > 0 && Character.isHighSurrogate(name.charAt(end - 1))) end--;
        return name.substring(0, end);
    }

    public List<Story> edition(UUID city) {
        return edition(city, null);
    }

    List<Story> edition(UUID city, MinecraftServer server) {
        // Legacy pylon readers only know ordinals through ANNOUNCE.
        return entries.reversed().stream().filter(e -> e.seal == null && (isPublic(e) || e.city.equals(city)))
                .limit(EDITION).map(e -> resolve(e, server)).toList();
    }

    List<Article> community(java.util.Set<UUID> memberships, MinecraftServer server) {
        return entries.reversed().stream().filter(e -> isPublic(e) || memberships.contains(e.city))
                .limit(EDITION).map(e -> new Article(e.number, resolve(e, server), e.seal)).toList();
    }

    private static boolean isPublic(Entry e) {
        return e.city == null || e.story.kind == Kind.ALLY || e.story.kind == Kind.FOUNDED || e.story.kind == Kind.ALLIANCE;
    }

    private static Story resolve(Entry e, MinecraftServer server) {
        Story story = e.story;
        return switch (story.kind) {
            case FOUNDED, JOINED, LEFT, NEWCOMER, LEADER -> new Story(story.kind,
                    PlayerNames.historical(server, e.actor, story.subject), story.place,
                    story.kind == Kind.LEADER && !story.detail.isBlank()
                            ? PlayerNames.historical(server, null, story.detail) : story.detail, story.time);
            case CITY_REGISTER -> new Story(story.kind, story.subject,
                    PlayerNames.historical(server, e.actor, story.place), story.detail, story.time);
            default -> story;
        };
    }

    public static CityGazette load(CompoundTag root, HolderLookup.Provider registries) {
        var paper = new CityGazette();
        paper.imported = root.getBoolean("ArchiveImported");
        paper.revision = Math.max(0, root.getLong("IssueNumber"));
        var rows = root.getList("Stories", Tag.TAG_COMPOUND);
        for (int i = Math.max(0, rows.size()-ARCHIVE); i < rows.size(); i++) {
            var t = rows.getCompound(i);
            if (!t.hasUUID("Actor")) continue;
            Kind kind;
            try { kind = Kind.valueOf(t.getString("Kind")); }
            catch (IllegalArgumentException unknown) { continue; }
            if (kind != Kind.NEWCOMER && kind != Kind.FIRST_SERVICE && kind != Kind.MANIFESTO && !t.hasUUID("City")) continue;
            long number = Math.max(0, t.getLong("Number"));
            paper.revision = Math.max(paper.revision, number);
            if (kind == Kind.MANIFESTO && !t.hasUUID("War")) continue;
            Seal seal = kind == Kind.MANIFESTO ? new Seal(t.getUUID("War"), bounded(t.getString("Signer")),
                    t.getBoolean("Cash"), t.getBoolean("Forced")) : null;
            paper.entries.add(new Entry(t.hasUUID("City") ? t.getUUID("City") : null, t.getUUID("Actor"), new Story(kind,
                    bounded(t.getString("Subject")), bounded(t.getString("Place")), bounded(t.getString("Detail")), t.getLong("Time")), number, seal));
        }
        return paper;
    }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        root.putBoolean("ArchiveImported", imported);
        root.putLong("IssueNumber", revision);
        var rows = new ListTag();
        for (var e : entries) {
            var t = new CompoundTag();
            if (e.city != null) t.putUUID("City", e.city);
            t.putUUID("Actor", e.actor);
            t.putString("Kind", e.story.kind.name());
            t.putString("Subject", e.story.subject);
            t.putString("Place", e.story.place);
            t.putString("Detail", e.story.detail);
            t.putLong("Time", e.story.time);
            t.putLong("Number", e.number);
            if (e.seal != null) {
                t.putUUID("War", e.seal.war);
                t.putString("Signer", e.seal.signer);
                t.putBoolean("Cash", e.seal.reparations);
                t.putBoolean("Forced", e.seal.forced);
            }
            rows.add(t);
        }
        root.put("Stories", rows);
        return root;
    }
}
