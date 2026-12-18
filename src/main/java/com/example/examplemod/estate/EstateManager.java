package com.example.examplemod.estate;

import com.example.examplemod.city.City;
import com.example.examplemod.city.CityClaims;
import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityProjectType;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongPredicate;

/**
 * The city's SavedData commits both registries together. The protection lookup reads byPlot
 * immediately after a purchase or release, with no second persistent permission index.
 */
public final class EstateManager {
    public enum Reservation { OK, UNAVAILABLE, NO_CITY, NO_PERMISSION, DUPLICATE, LIMIT_REACHED, OCCUPIED }

    public static final String KEY = "Estates";
    private static final int VERSION = 1;
    private static final int HISTORY_LIMIT = 20;
    private final CityManager cities;
    private final Map<UUID, Estate> records = new LinkedHashMap<>();
    private final Map<UUID, EstateAccess> permissions = new HashMap<>();
    private final Map<UUID, EstateGovernment> governments = new HashMap<>();
    private final Map<UUID, ArrayDeque<EstateEvent>> events = new HashMap<>();
    private final Map<CityPlot, Estate> byPlot = new HashMap<>();
    private final Map<UUID, Integer> counts = new HashMap<>();
    private final Tag unreadable;
    private final Set<CityPlot> quarantined;

    private EstateManager(CityManager cities, Tag unreadable) {
        this.cities = cities;
        this.unreadable = unreadable;
        this.quarantined = unreadable == null ? Set.of() : readBlockedPlots(unreadable);
    }

    /** Salvage only recognisable coordinates for denial. Never infer an owner from damaged data. */
    private static Set<CityPlot> readBlockedPlots(Tag raw) {
        if (!(raw instanceof CompoundTag root)) return Set.of();
        Set<CityPlot> blocked = new HashSet<>();
        for (Tag entry : root.getList("Entries", Tag.TAG_COMPOUND)) {
            CompoundTag tag = (CompoundTag) entry;
            if (!tag.contains("Dimension", Tag.TAG_STRING)) continue;
            var dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
            if (dimension == null) continue;
            int[] coords = tag.getIntArray("Plots");
            for (int i = 0; i + 1 < coords.length; i += 2) {
                var plot = new CityPlot(dimension, coords[i], coords[i + 1]);
                if (plot.isValid()) blocked.add(plot);
            }
        }
        return blocked;
    }

    public boolean isQuarantined(CityPlot plot) { return quarantined.contains(plot); }

    public boolean available() { return unreadable == null; }
    public Estate byId(UUID id) { return records.get(id); }
    public Estate at(CityPlot plot) { return byPlot.get(plot); }
    public boolean hasEstates(UUID cityId) { return counts.containsKey(cityId); }

    /** Newest first, including across saves and same-millisecond changes. */
    public List<EstateEvent> history(UUID estateId) {
        var recent = events.get(estateId);
        return recent == null ? List.of() : List.copyOf(recent);
    }

    private void recordEvent(UUID estateId, UUID actor, String action, UUID subject, int plots, long cost) {
        recordEvent(estateId, new EstateEvent(System.currentTimeMillis(), actor, action, subject, plots, cost));
    }

    private void recordEvent(UUID estateId, EstateEvent event) {
        var recent = events.computeIfAbsent(estateId, ignored -> new ArrayDeque<>());
        if (recent.size() == HISTORY_LIMIT) recent.removeLast();
        recent.addFirst(event);
    }

    private String nameProblem(UUID cityId, UUID estateId, String name) {
        if (name == null || name.isBlank()) return "Введите название владения.";
        String title = name.strip();
        if (list(cityId).stream().anyMatch(e -> !e.id().equals(estateId) && e.name().equalsIgnoreCase(title)))
            return "В городе уже есть владение с таким названием.";
        return "";
    }

    public String rename(Estate estate, UUID actor, String name) {
        if (estate == null || records.get(estate.id()) != estate) return "Владение изменилось. Обновите данные.";
        City city = cities.getCity(estate.cityId());
        if (city == null || actor == null || !city.isAdmin(actor)
                && !refresh(estate).allows(actor, EstateGovernment.RENAME)) return "Недостаточно прав в городе.";
        String problem = nameProblem(city.getId(), estate.id(), name);
        if (!problem.isEmpty()) return problem;
        if (estate.name().equals(name.strip())) return "";
        Estate renamed;
        try {
            renamed = new Estate(estate.id(), estate.cityId(), name, estate.dimension(), estate.office(),
                    estate.level(), estate.plots());
        } catch (IllegalArgumentException ex) {
            return "Введите название до 48 знаков без кодов форматирования.";
        }
        store(renamed);
        recordEvent(estate.id(), actor, "RENAME", null, 0, 0);
        cities.setDirty();
        return "";
    }

    /** Reposition the office inside its founding plot. Only the server can supply a verified block. */
    public boolean bindOffice(Estate estate, UUID actor, BlockPos pos) {
        if (estate == null || actor == null || pos == null || records.get(estate.id()) != estate) return false;
        City city = cities.getCity(estate.cityId());
        if (city == null || !city.isAdmin(actor) || !CityPlot.at(estate.dimension(), estate.office())
                .equals(CityPlot.at(estate.dimension(), pos))) return false;
        if (pos.equals(estate.office())) return true;
        store(new Estate(estate.id(), estate.cityId(), estate.name(), estate.dimension(), pos,
                estate.level(), estate.plots()));
        recordEvent(estate.id(), actor, "BIND", null, 0, 0);
        cities.setDirty();
        return true;
    }

    public EstateAccess access(UUID estateId) {
        return permissions.getOrDefault(estateId, EstateAccess.EMPTY);
    }

    /** A read-only effective view, including when a term ends while the office is open. */
    public EstateGovernment government(UUID estateId) {
        var stored = governments.get(estateId);
        if (stored == null) return EstateGovernment.EMPTY;
        UUID governor = stored.governor();
        if (governor == null) return stored;
        var estate = records.get(estateId);
        City city = estate == null ? null : cities.getCity(estate.cityId());
        if (city != null && stored.governs(governor) && city.isOwner(stored.grantor())
                && city.hasPrimaryMember(governor) && !city.isAdmin(governor)) return stored;
        return stored.requests().isEmpty() ? EstateGovernment.EMPTY : EstateGovernment.vacant(stored.requests());
    }

    private void putGovernment(UUID id, EstateGovernment value) {
        if (value.equals(EstateGovernment.EMPTY)) governments.remove(id);
        else governments.put(id, value);
        cities.setDirty();
    }

    /** Only write paths consume expired mandates. Reads never mutate SavedData. */
    private EstateGovernment refresh(Estate estate) {
        UUID id = estate.id();
        var stored = governments.get(id);
        var effective = government(id);
        if (stored != null && effective != stored) {
            putGovernment(id, effective);
            recordEvent(id, stored.grantor(), "EXPIRE", stored.governor(), 0, 0);
        }
        return effective;
    }

    /** Called after a mayoral transfer or promotion so reversing the change cannot revive a mandate. */
    public void refreshGovernment(UUID cityId) {
        if (governments.isEmpty() || !hasEstates(cityId)) return;
        City city = cities.getCity(cityId);
        if (city == null) return;
        for (Estate estate : list(cityId)) {
            var gov = refresh(estate);
            // A city-wide building role supersedes a pending local request. Demotion cannot reopen it.
            if (gov.requests().isEmpty()) continue;
            var next = gov;
            for (var player : gov.requests()) {
                if (city.canBuild(player)) next = next.withRequest(player, false);
            }
            if (next != gov) putGovernment(estate.id(), next);
        }
    }

    private static boolean managesBuilders(City city, UUID actor, EstateAccess access, EstateGovernment gov) {
        return city.isAdmin(actor) || actor.equals(access.steward()) || gov.allows(actor, EstateGovernment.STAFF);
    }

    /** Every transition is local to the canonical holding and authorised against current membership. */
    public String govern(Estate estate, UUID actor, UUID target, String action, int powers, int days, long budget) {
        if (estate == null || records.get(estate.id()) != estate) return "Владение изменилось. Обновите данные.";
        City city = cities.getCity(estate.cityId());
        if (city == null || actor == null || !city.hasPrimaryMember(actor)) return "Нужно состоять в этом городе.";
        if (target == null || !city.hasPrimaryMember(target)) return "Игрок не состоит в городе.";
        if (action == null) return "Выберите действие.";
        if (!"APPOINT".equals(action) && (powers != 0 || days != 0 || budget != 0))
            return "Проверьте параметры действия.";
        UUID id = estate.id();
        var gov = refresh(estate);
        var local = access(id);
        EstateGovernment next;
        switch (action) {
            case "APPOINT" -> {
                if (!city.isOwner(actor)) return "Назначить губернатора может только мэр.";
                if (city.isAdmin(target)) return "У этого жителя уже есть права администрации города.";
                if (days != 0 && days != 1 && days != 7 && days != 30) return "Выберите срок назначения.";
                long now = System.currentTimeMillis();
                long expiresAt = days == 0 ? 0 : now + days * 86_400_000L;
                if (!EstateGovernment.validMandate(powers, expiresAt, budget))
                    return "Проверьте полномочия и лимит на расширение.";
                // A new appointment starts a new allowance, even if the same person is appointed again.
                next = new EstateGovernment(target, powers, expiresAt, budget, 0,
                        gov.withRequest(target, false).requests(), actor);
                putGovernment(id, next);
                recordEvent(id, new EstateEvent(now, actor, action, target, 0, budget, powers, expiresAt));
                return "";
            }
            case "UNSEAT" -> {
                if (!city.isOwner(actor)) return "Снять губернатора может только мэр.";
                if (!gov.governs(target)) return "Губернатор уже сменился или срок назначения истёк.";
                next = EstateGovernment.vacant(gov.requests());
            }
            case "REQUEST" -> {
                if (!actor.equals(target)) return "Разрешение можно запросить только для себя.";
                if (local.permits(actor) || city.canBuild(actor) || gov.governs(actor)) return "Вы уже можете строить.";
                if (gov.requests().contains(actor)) return "Запрос уже отправлен.";
                if (gov.requests().size() >= EstateGovernment.MAX_REQUESTS) return "Список заявок заполнен.";
                next = gov.withRequest(actor, true);
            }
            case "CANCEL_REQ" -> {
                if (!actor.equals(target) || !gov.requests().contains(actor)) return "Нет активной заявки.";
                next = gov.withRequest(actor, false);
            }
            case "APPROVE", "DENY" -> {
                if (!managesBuilders(city, actor, local, gov)) return "Нет прав на рассмотрение заявок.";
                if (!gov.requests().contains(target)) return "Эта заявка уже закрыта.";
                next = gov.withRequest(target, false);
                if ("APPROVE".equals(action)) {
                    if (city.canBuild(target) || local.permits(target) || gov.governs(target))
                        return "Житель уже может строить.";
                    var builders = new HashSet<>(local.builders());
                    builders.add(target);
                    replaceAccess(id, new EstateAccess(local.steward(), builders));
                }
            }
            default -> { return "Неизвестное действие с должностью или заявкой."; }
        }
        putGovernment(id, next);
        // A resident repeatedly requesting and cancelling must not evict decisions from the journal.
        if (!"REQUEST".equals(action) && !"CANCEL_REQ".equals(action))
            recordEvent(id, actor, action, target, 0, 0);
        return "";
    }

    /** Steward and local builder permissions remain independent of a time-limited mandate. */
    public String updateAccess(Estate estate, UUID actor, UUID target, String action) {
        if (estate == null || records.get(estate.id()) != estate) return "Владение изменилось. Откройте контору заново.";
        City city = cities.getCity(estate.cityId());
        if (city == null || actor == null || !city.hasPrimaryMember(actor)) return "Нужно состоять в этом городе.";
        if (target == null || !city.hasPrimaryMember(target)) return "Игрок не состоит в городе.";
        var current = access(estate.id());
        boolean admin = city.isAdmin(actor);
        var gov = refresh(estate);
        if (!managesBuilders(city, actor, current, gov)) return "Нужны полномочия на управление строителями.";
        if (action == null) return "Выберите действие.";
        EstateAccess next;
        switch (action) {
            case "STEWARD" -> {
                if (!admin) return "Назначать управляющего может только мэр или администратор.";
                if (city.isAdmin(target)) return "У этого игрока уже есть права администрации города.";
                next = new EstateAccess(target, current.without(target).builders());
            }
            case "DISMISS" -> {
                if (!admin) return "Снимать управляющего может только мэр или администратор.";
                if (!target.equals(current.steward())) return "Управляющий уже сменился.";
                next = current.without(target);
            }
            case "BUILD" -> {
                if (target.equals(current.steward()) || city.canBuild(target) || gov.governs(target))
                    return "Игрок уже может строить.";
                var builders = new HashSet<>(current.builders());
                builders.add(target);
                next = new EstateAccess(current.steward(), builders);
            }
            case "REVOKE" -> {
                if (!current.builders().contains(target)) return "У игрока нет местного разрешения на строительство.";
                next = current.without(target);
            }
            default -> { return "Неизвестное действие с правами владения."; }
        }
        replaceAccess(estate.id(), next);
        if (next.permits(target) && gov.requests().contains(target))
            putGovernment(estate.id(), gov.withRequest(target, false));
        if (!next.equals(current)) recordEvent(estate.id(), actor, action, target, 0, 0);
        return "";
    }

    private void replaceAccess(UUID estateId, EstateAccess next) {
        if (next.equals(access(estateId))) return;
        if (next.equals(EstateAccess.EMPTY)) permissions.remove(estateId);
        else permissions.put(estateId, next);
        cities.setDirty();
    }

    /** A removed member must not recover grants, a mandate or a pending request by rejoining. */
    public void clearMemberAccess(UUID cityId, UUID player) {
        if (player == null || (permissions.isEmpty() && governments.isEmpty()) || !hasEstates(cityId)) return;
        for (Estate estate : list(cityId)) {
            var current = access(estate.id());
            var gov = governments.getOrDefault(estate.id(), EstateGovernment.EMPTY);
            var next = gov.withRequest(player, false);
            if (player.equals(gov.governor()) || player.equals(gov.grantor()))
                next = EstateGovernment.vacant(next.requests());
            if (next != gov) putGovernment(estate.id(), next);
            else if (!current.permits(player)) continue;
            replaceAccess(estate.id(), current.without(player));
            recordEvent(estate.id(), player, "LEAVE", player, 0, 0);
        }
    }

    public List<Estate> list(UUID cityId) {
        return records.values().stream().filter(e -> e.cityId().equals(cityId)).toList();
    }

    public int slots(City city) { return EstateLimits.slots(city.getLevel()); }

    public long price(City city, int quantity) {
        int owned = records.values().stream().filter(e -> e.cityId().equals(city.getId()))
                .mapToInt(e -> e.plots().size()).sum();
        return EstateLimits.cost(owned, quantity);
    }

    /** Only the previously held area and existing city achievements unlock a higher tier. */
    int nextLevel(City city, Estate estate) {
        int level = estate.level();
        int max = EstateLimits.levels(city.getLevel());
        while (level < max && estate.plots().size() >= EstateLimits.plots(level)) {
            if (city.getClaimedPlotCount() < EstateLimits.cityPlots(level)
                    && city.getProjects().stream().filter(p -> p.projectType() == CityProjectType.INDUSTRIAL_MINE)
                    .count() < EstateLimits.projects(level)) break;
            level++;
        }
        return level;
    }

    public int capacity(City city, Estate estate) {
        int size = estate.plots().size();
        if (estate.level() > EstateLimits.levels(city.getLevel())) return size;
        return Math.max(size, EstateLimits.plots(nextLevel(city, estate)));
    }

    public String growthHint(City city, Estate estate) {
        int level = estate.level();
        if (nextLevel(city, estate) > level) return "Следующий уровень откроется при расширении.";
        if (level == 4) return "Достигнут максимальный уровень.";
        if (level >= EstateLimits.levels(city.getLevel())) return "Достигнут предел уровня для города.";
        return "Заполните владение (" + EstateLimits.plots(level) + " уч.). Минимум для города — участков "
                + EstateLimits.cityPlots(level) + " или шахт " + EstateLimits.projects(level) + ".";
    }

    /**
     * A null charge previews precisely the same rules as confirmation. On confirmation, validate
     * the immutable replacement before invoking the treasury once. No debit for failed validation.
     * A null estateId means founding, and release is limited to one boundary plot without a refund.
     */
    public String transact(City city, UUID actor, UUID estateId, String name, ResourceLocation dimension,
                           BlockPos office, List<CityPlot> additions, boolean release, LongPredicate charge) {
        if (!available()) return "Данные владений недоступны.";
        if (city == null || cities.getCity(city.getId()) != city) return "Город не найден.";
        if (cities.warBoundariesFixed(city)) return "Границы владений закреплены до конца войны.";
        if (actor == null) return "Недостаточно прав в городе.";
        boolean delegated = !city.isAdmin(actor);
        if (estateId!=null && cities.estateUnderTreaty(estateId))
            return "Границы владения закреплены договором. Проверьте раздел /diplomacy.";
        EstateGovernment mandate = delegated ? government(estateId) : EstateGovernment.EMPTY;
        if (delegated && (estateId == null || release || !mandate.allows(actor, EstateGovernment.EXPAND)))
            return "Нет полномочий на расширение этого владения.";
        if (dimension == null || additions == null || additions.isEmpty() || additions.size() > EstateLimits.MAX_PLOTS) {
            return "Проверьте выбранные участки.";
        }
        for (CityPlot plot : additions) {
            if (plot == null || !plot.isValid() || !plot.dimension().equals(dimension)) return "Недопустимый участок.";
        }

        Estate current = byId(estateId);
        if (release && additions.stream().anyMatch(cities::occupiedAfterWar))
            return "Оккупированный участок нельзя снять с карты.";
        if (estateId == null) {
            if (release || office == null || additions.size() != 1
                    || !additions.getFirst().equals(CityPlot.at(dimension, office))) {
                return "Для основания выберите только участок конторы.";
            }
            if (counts.getOrDefault(city.getId(), 0) >= slots(city)) return "Достигнут лимит владений города.";
            String problem = nameProblem(city.getId(), null, name);
            if (!problem.isEmpty()) return problem;
        } else {
            if (current == null || !current.cityId().equals(city.getId())) return "У города нет такого владения.";
            if (!current.dimension().equals(dimension)) return "Владение в другом измерении.";
            office = current.office();
            name = current.name();
        }
        CityPlot anchor = CityPlot.at(dimension, office);
        var area = new HashSet<CityPlot>();
        if (current != null) area.addAll(current.plots());
        int level = current == null ? 1 : current.level();
        if (release) {
            if (!city.isOwner(actor)) return "Освободить землю может только мэр.";
            if (additions.size() != 1) return "Выберите один крайний участок.";
            CityPlot plot = additions.getFirst();
            if (plot.equals(anchor)) return "Нельзя освободить участок конторы.";
            if (!area.remove(plot)) return "Участок не принадлежит владению.";
            if (area.containsAll(plot.neighbours())) return "Выберите участок на границе.";
            if (!CityClaims.isConnected(anchor, area)) return "Владение разделится на части.";
        } else {
            for (CityPlot plot : additions) {
                if (!area.add(plot)) return "Участок уже входит во владение или выбран дважды.";
                if (!cities.isPlotFree(plot)) return "Участок занят городом или владением.";
            }
            if (current != null) {
                if (area.size() > capacity(city, current)) return "Превышен лимит участков. " + growthHint(city, current);
                level = nextLevel(city, current);
            }
            if (!CityClaims.isConnected(anchor, area)) return "Соедините участки с конторой по сторонам.";
        }

        Estate updated;
        try {
            updated = new Estate(current == null ? UUID.randomUUID() : current.id(), city.getId(), name,
                    dimension, office, level, area);
        } catch (IllegalArgumentException ex) {
            return "Введите название до 48 знаков без кодов форматирования.";
        }
        long cost = release ? 0 : price(city, additions.size());
        if (delegated && cost > mandate.remaining()) return "Недостаточно средств в бюджете владения.";
        if (charge == null) return "";
        var after = delegated ? mandate.debit(cost) : null;
        if (!charge.test(cost)) return "Недостаточно средств в казне.";
        if (delegated) putGovernment(estateId, after);
        if (release) byPlot.remove(additions.getFirst());
        store(updated);
        cities.clearPlotGrants(city, Set.copyOf(additions));
        String action = release ? "RELEASE" : current == null ? "FOUND" :
                level > current.level() ? "GROW" : "EXPAND";
        recordEvent(updated.id(), actor, action, null, additions.size(), cost);
        cities.setDirty();
        return "";
    }

    /** Internal reservations for server fixtures. Player actions always use transact. */
    public Reservation reserve(Estate estate, UUID actor) {
        if (!available()) return Reservation.UNAVAILABLE;
        City city = cities.getCity(estate.cityId());
        if (city == null) return Reservation.NO_CITY;
        if (cities.warBoundariesFixed(city)) return Reservation.NO_PERMISSION;
        if (actor == null || !city.isAdmin(actor)) return Reservation.NO_PERMISSION;
        if (records.containsKey(estate.id())) return Reservation.DUPLICATE;
        if (!EstateLimits.permits(city.getLevel(), counts.getOrDefault(city.getId(), 0), estate)) {
            return Reservation.LIMIT_REACHED;
        }
        if (!index(estate)) return Reservation.OCCUPIED;
        cities.clearPlotGrants(city, estate.plots());
        cities.setDirty();
        return Reservation.OK;
    }

    /** Removing an office block or moving a pylon never calls this explicit owner action. */
    public boolean release(UUID id, UUID actor) {
        Estate estate = records.get(id);
        if (estate == null || cities.estateUnderTreaty(id)) return false;
        City city = cities.getCity(estate.cityId());
        if (city == null || !city.getOwner().equals(actor)) return false;
        if (cities.warBoundariesFixed(city) || estate.plots().stream().anyMatch(cities::occupiedAfterWar)) return false;
        records.remove(id);
        permissions.remove(id);
        governments.remove(id);
        events.remove(id);
        for (CityPlot plot : estate.plots()) byPlot.remove(plot);
        cities.clearPlotGrants(city, estate.plots());
        counts.compute(estate.cityId(), (key, count) -> count == 1 ? null : count - 1);
        cities.setDirty();
        return true;
    }

    private boolean index(Estate estate) {
        for (CityPlot plot : estate.plots()) {
            if (!cities.isPlotFree(plot) || byPlot.containsKey(plot)) return false;
        }
        store(estate);
        return true;
    }

    private void store(Estate estate) {
        if (records.put(estate.id(), estate) == null) counts.merge(estate.cityId(), 1, Integer::sum);
        for (CityPlot plot : estate.plots()) byPlot.put(plot, estate);
    }

    /** Rebuild derived indices only after the canonical city claims have been recovered. */
    public static EstateManager restore(CityManager cities, Tag raw) {
        EstateManager result = new EstateManager(cities, null);
        if (raw == null) return result;
        try {
            if (!(raw instanceof CompoundTag data) || !data.contains("Version", Tag.TAG_INT)
                    || data.getInt("Version") != VERSION || !(data.get("Entries") instanceof ListTag entries)) {
                throw new IllegalArgumentException("Invalid or unsupported estate storage version");
            }
            for (Tag entry : entries) {
                if (!(entry instanceof CompoundTag tag)) throw new IllegalArgumentException("Invalid estate entry");
                Estate estate = Estate.decode(tag);
                var city = cities.getCity(estate.cityId());
                if (city == null || result.records.containsKey(estate.id())
                        || !result.index(estate)) {
                    throw new IllegalArgumentException("Orphan, duplicate or overlapping estate " + estate.id());
                }
                if (tag.contains("LocalAccess", Tag.TAG_COMPOUND)) {
                    var access = EstateAccess.decode(tag.getCompound("LocalAccess"), city);
                    if (!access.equals(EstateAccess.EMPTY)) result.permissions.put(estate.id(), access);
                }
                var journal = tag.getList("History", Tag.TAG_COMPOUND);
                for (int i = 0; i < Math.min(HISTORY_LIMIT, journal.size()); i++) {
                    var event = EstateEvent.decode(journal.getCompound(i));
                    if (event != null) result.events.computeIfAbsent(estate.id(), ignored -> new ArrayDeque<>()).addLast(event);
                }
                if (tag.contains("Government", Tag.TAG_COMPOUND)) {
                    try {
                        var gov = EstateGovernment.decode(tag.getCompound("Government"), city);
                        if (!gov.equals(EstateGovernment.EMPTY)) {
                            result.governments.put(estate.id(), gov);
                            result.refresh(estate);
                        }
                    } catch (IllegalArgumentException ex) {
                        // Corrupt local delegations must not grant authority or disable protection of valid land.
                        LogUtils.getLogger().warn("Discarding invalid government of estate {}", estate.id(), ex);
                    }
                }
            }
            return result;
        } catch (RuntimeException ex) {
            // Never replace an unsupported save with an empty registry or publish a partial index.
            LogUtils.getLogger().error("Estate data preserved verbatim. Land allocation and city deletion disabled", ex);
            return new EstateManager(cities, raw.copy());
        }
    }

    public void saveInto(CompoundTag root) {
        if (!available()) {
            root.put(KEY, unreadable.copy());
        } else if (records.isEmpty()) {
            root.remove(KEY);
        } else {
            CompoundTag data = new CompoundTag();
            data.putInt("Version", VERSION);
            ListTag entries = new ListTag();
            for (Estate estate : records.values()) {
                var entry = estate.encode();
                var local = permissions.get(estate.id());
                if (local != null) entry.put("LocalAccess", local.encode());
                var government = governments.get(estate.id());
                if (government != null) entry.put("Government", government.encode());
                var recent = events.get(estate.id());
                if (recent != null) {
                    var journal = new ListTag();
                    for (var event : recent) journal.add(event.encode());
                    entry.put("History", journal);
                }
                entries.add(entry);
            }
            data.put("Entries", entries);
            root.put(KEY, data);
        }
    }
}
