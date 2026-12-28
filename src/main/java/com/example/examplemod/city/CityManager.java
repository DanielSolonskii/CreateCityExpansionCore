package com.example.examplemod.city;

import com.example.examplemod.estate.EstateManager;
import com.example.examplemod.territory.TerritoryContext;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class CityManager extends SavedData {

    private static final String DATA_NAME =
            "createcityexpansioncore_cities";

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Города, получившие участки при этой загрузке.
     *
     * <p>Нужно только для одного информационного сообщения в лог:
     * операция одноразовая и самодостаточная, но по логу видно, что мир
     * уже обновлён. Поле хранится в экземпляре, а не статически, потому
     * что миграция — свойство одной загрузки, а не процесса: несколько
     * загрузок в одном JVM не должны смешивать свои отчёты.
     */
    private final List<UUID> migratedCities = new ArrayList<>();

    /** Города, мигрированные с квадратной территории на участки при этой загрузке. */
    public List<UUID> migratedCities() {
        return List.copyOf(this.migratedCities);
    }

    private final Map<UUID, City> cities = new HashMap<>() {
        @Override public City put(UUID id,City city) {
            city.operatorMembers(()->operatorMembers(city));
            // Loading replaces the registry after the city roster has been read.
            city.onMemberRemoved(player -> {
                estates().clearMemberAccess(id, player);
                var book=contractBook();
                if (book!=null) book.memberLeft(id,player);
            });
            city.onAuthorityChanged(() -> estates().refreshGovernment(id));
            return super.put(id,city);
        }
    };
    private UUID operatorCityId;
    private java.util.function.Supplier<Map<UUID,String>> operatorRoster = Map::of;

    void operatorRoster(java.util.function.Supplier<Map<UUID,String>> roster) { operatorRoster=roster; }
    private UUID resolveOperatorCity() {
        if(operatorCityId==null) {
            var matches=cities.values().stream().filter(c->c.getName().equalsIgnoreCase("Моржеград")).toList();
            if(matches.size()==1){operatorCityId=matches.getFirst().getId();setDirty();}
        }
        return operatorCityId;
    }
    private Map<UUID,String> operatorMembers(City city) {
        return city.getId().equals(resolveOperatorCity())?operatorRoster.get():Map.of();
    }
    public UUID getOperatorCityId() { return resolveOperatorCity(); }
    public List<City> getMemberCities(UUID player) {
        return cities.values().stream().filter(c->c.hasMember(player))
                .sorted(java.util.Comparator.comparing(City::getName).thenComparing(City::getId)).toList();
    }

    private final Map<UUID, Set<UUID>> territoryAccess = new HashMap<>();
    private final Map<UUID, Set<UUID>> trustedCities = new HashMap<>();

    /**
     * Точечные разрешения на взаимодействие (ПКМ) с конкретными блоками
     * в порядке город → измерение и позиция блока.
     *
     * <p>Выдаются пультом управления доступом любым участником города.
     * Работают через {@link #allowsInteraction} — тот же вызов, на который
     * смотрит {@code CityProtectionManager.canInteract} перед общими
     * правами. Разрешение не заменяет право строительства: ломать
     * и ставить блоки по-прежнему может только тот, кто может в городе.
     */
    private record GrantKey(ResourceLocation dimension, BlockPos pos) {}
    private final Map<UUID, Map<GrantKey, InteractionGrant>> interactionGrants = new HashMap<>();

    /**
     * Гранты пульта по блокам физической конструкции: город ->
     * токен терминала регистрации -> дельта блока относительно
     * терминала -> тип блока, на котором грант выдан. Ключ —
     * токен, а не координаты мира: он переживает полёт и пересборку,
     * а дельты привязаны к компоновке конструкции.
     */
    private final Map<UUID, Map<UUID, Map<BlockPos, ResourceLocation>>> transportGrants = new HashMap<>();

    /**
     * Spatial lookup for the block protection path: {@code dimension + plotX + plotZ → cityId}.
     *
     * <p><b>Derived, never persisted.</b> The canonical truth is {@link City#getClaimedPlots()};
     * this map is rebuilt from it on load and updated on every claim, so a save file can never
     * disagree with itself. Without it, {@code getCityAt} would have to walk every plot of every
     * city on every block break and every block place — the protection events fire on ordinary
     * mining, not on city administration.
     */
    private final Map<CityPlot, UUID> claimOwners = new HashMap<>();
    // A shared pylon cell cannot be allocated again while another pylon remains there.
    private final Set<CityPlot> overlappingPylons = new HashSet<>();
    private final Map<UUID, CityRelocation.Plan> pendingMoves = new HashMap<>();
    private final StateLand stateLand = new StateLand(this);
    private EstateManager estates = EstateManager.restore(this, null);

    public StateLand stateLand() { return stateLand; }
    public boolean warBoundariesFixed(City city) { return stateLand.wars().fixed(city); }
    public boolean occupiedAfterWar(CityPlot plot) { return stateLand.wars().occupied(plot); }
    public EstateManager estates() { return estates; }

    /** Protection follows the parent city, without adding an estate to its buildable core or price bands. */
    public TerritoryContext territoryAt(CityPlot plot) {
        if (plot == null || !plot.isValid()) return TerritoryContext.QUARANTINED;
        City core = getClaimOwner(plot);
        if (core != null) return new TerritoryContext(core, null, false);
        var estate = estates.at(plot);
        if (estate == null) return estates.isQuarantined(plot)
                ? TerritoryContext.QUARANTINED : TerritoryContext.WILDERNESS;
        City owner = cities.get(estate.cityId());
        return owner == null ? TerritoryContext.QUARANTINED : new TerritoryContext(owner, estate, false);
    }

    public TerritoryContext territoryAt(ResourceLocation dimension, BlockPos pos) {
        return dimension == null || pos == null ? TerritoryContext.QUARANTINED : territoryAt(CityPlot.at(dimension, pos));
    }

    /** For owner lookup only. To decide whether land is public, use territoryAt().isWilderness(). */
    public City getProtectionCityAt(CityPlot plot) {
        return territoryAt(plot).city();
    }

    public City getProtectionCityAt(ResourceLocation dimension, BlockPos pos) {
        return territoryAt(dimension, pos).city();
    }

    private java.util.function.Predicate<UUID> activeBuildProjects = id -> false;
    private com.example.examplemod.alliance.AllianceBook politics;
    private boolean politicsUnavailable;
    private java.util.function.Supplier<com.example.examplemod.diplomacy.TreatyBook> contracts;

    public void attachTreaties(java.util.function.Supplier<com.example.examplemod.diplomacy.TreatyBook> contracts) {
        this.contracts = contracts;
    }

    private com.example.examplemod.diplomacy.TreatyBook contractBook() {
        if (contracts==null) return null;
        try {
            return contracts.get();
        } catch (IllegalStateException unavailable) {
            // A quarantined economy cannot grant rights or authorize destruction of contracted assets.
            return null;
        }
    }

    public boolean hasTreaty(UUID city) {
        var book=contractBook();
        return contracts!=null && (book==null || book.bound(city));
    }

    public boolean estateUnderTreaty(UUID estate) {
        var book=contractBook();
        return contracts!=null && (book==null || book.reserved(estate));
    }

    public boolean hasEstatePermit(com.example.examplemod.estate.Estate estate, UUID actor) {
        var book=contractBook();
        return book!=null && book.permits(this,estate,actor,System.currentTimeMillis());
    }

    void attachPolitics(com.example.examplemod.alliance.AllianceBook book) {
        politics = book;
        politicsUnavailable = book == null;
        stateLand.bind(book);
    }

    public boolean politicsUnavailable() { return politicsUnavailable; }

    public boolean hasPoliticalMembership(UUID city) {
        return politics != null && politics.city(city) != null;
    }

    /** A council can withdraw trust, but cannot open a member's plots on the mayor's behalf. */
    public boolean grantsStateAccess(UUID ownerId, UUID guestId) {
        if (politics == null || ownerId == null || guestId == null || ownerId.equals(guestId)
                || !cities.containsKey(ownerId) || !cities.containsKey(guestId)) return false;
        var owner = politics.city(ownerId);
        if (owner == null || !owner.founded) return false;
        var grants = owner.access.get(ownerId);
        if (grants == null || grants.isEmpty()) return false;
        var guest = politics.city(guestId);
        return guest != null && guest != owner && guest.founded && owner.trusts.contains(guest.id)
                && grants.contains(guest.id);
    }

    public CityManager() {
    }

    // =========================================================
    // LOAD
    // =========================================================

    public static CityManager load(
            CompoundTag tag,
            HolderLookup.Provider registries
    ) {

        CityManager manager =
                new CityManager();
        manager.operatorCityId=tag.hasUUID("OperatorCity")?tag.getUUID("OperatorCity"):null;

        ListTag cityList =
                tag.getList(
                        "Cities",
                        Tag.TAG_COMPOUND
                );

        for (Tag cityTagRaw : cityList) {

            CompoundTag cityTag =
                    (CompoundTag) cityTagRaw;

            UUID id =
                    cityTag.getUUID("Id");

            String name =
                    cityTag.getString("Name");

            UUID owner =
                    cityTag.getUUID("Owner");

            BlockPos pylonPos =
                    NbtUtils.readBlockPos(
                            cityTag,
                            "PylonPos"
                    ).orElse(BlockPos.ZERO);

            int level =
                    cityTag.getInt("Level");

            City city =
                    new City(
                            id,
                            name,
                            owner,
                            pylonPos,
                            level,
                            java.util.List.of(),
                            true,
                            java.util.List.of(),
                            null,
                            java.util.Map.of(),
                            cityTag.contains("PylonDimension", Tag.TAG_STRING)
                                    ? java.util.Objects.requireNonNullElse(
                                    ResourceLocation.tryParse(cityTag.getString("PylonDimension")),
                                    net.minecraft.world.level.Level.OVERWORLD.location())
                                    : net.minecraft.world.level.Level.OVERWORLD.location()
                    );

            city.setPylonActive(
                    !cityTag.contains("PylonActive") || cityTag.getBoolean("PylonActive")
            );
            city.defense().read(cityTag.getCompound("DefenseBattery"));
            city.restoreTradeReputation(cityTag.getInt("TradeReputation"));
            CompoundTag blueprintTiers = cityTag.getCompound("BlueprintTiers");
            for (Structure structure : Structure.values()) {
                if ((structure != Structure.MINE || cityTag.getBoolean("ResearchBlueprints")) && blueprintTiers.contains(structure.key(), Tag.TAG_INT)) {
                    city.setBlueprintTierLimit(structure, blueprintTiers.getInt(structure.key()));
                }
            }

            // =================================================
            // ЦВЕТ ГОРОДА
            // =================================================

            /*
             * Старые города цвета не имели. restoreColor подставляет
             * детерминированный цвет из UUID, поэтому он не меняется
             * от запуска к запуску, и город после первого сохранения
             * уже лежит в новом формате.
             */
            city.restoreColor(cityTag.contains("Color", Tag.TAG_INT)
                    ? cityTag.getInt("Color")
                    : CityColors.defaultColor(id));
            city.restoreIdentity(cityTag.getString("Description"), cityTag.getString("Emblem"), cityTag.getLong("IdentityRevision"));

            // =================================================
            // УЧАСТКИ ТЕРРИТОРИИ 50×50 (+ МИГРАЦИЯ)
            // =================================================

            /*
             * Отсутствие самой секции Claims — признак города,
             * сохранённого до появления участков. Такие города
             * получают набор участков, покрывающий их прежний
             * квадрат вокруг пилона; старые данные не удаляются,
             * город просто переписывается в новом формате при
             * следующем сохранении.
             */
            if (cityTag.contains("Claims", Tag.TAG_LIST)) {
                city.replaceClaims(readPlots(cityTag.getList("Claims", Tag.TAG_COMPOUND)));
            } else {
                city.replaceClaims(CityClaims.legacyTerritory(
                        city.getPylonDimension(),
                        city.getPylonPos(),
                        city.getLegacyTerritorySize()
                ));
                manager.migratedCities.add(id);
            }

            // =================================================
            // MEMBERS
            // =================================================

            ListTag members =
                    cityTag.getList(
                            "Members",
                            Tag.TAG_COMPOUND
                    );

            for (Tag memberRaw : members) {

                CompoundTag memberTag =
                        (CompoundTag) memberRaw;

                UUID playerId =
                        memberTag.getUUID("Player");

                int roleId =
                        memberTag.getInt("Role");

                CityMember.Role[] roles =
                        CityMember.Role.values();

                if (
                        roleId < 0
                                || roleId >= CityMember.Role.OPERATOR_MANAGER.ordinal()
                ) {
                    roleId =
                            CityMember.Role.RESIDENT.ordinal();
                }

                CityMember.Role role =
                        roles[roleId];

                /*
                 * Владелец всегда OWNER.
                 *
                 * Никто другой не может загрузиться
                 * как OWNER из сохранения.
                 */

                if (
                        playerId.equals(owner)
                ) {

                    role =
                            CityMember.Role.OWNER;

                } else if (
                        role == CityMember.Role.OWNER
                ) {

                    role =
                            CityMember.Role.RESIDENT;
                }

                city.addMember(
                        playerId,
                        role
                );
            }

            // =================================================
            // INVITES
            // =================================================

            ListTag invites =
                    cityTag.getList(
                            "Invites",
                            Tag.TAG_COMPOUND
                    );

            for (Tag inviteRaw : invites) {

                CompoundTag inviteTag =
                        (CompoundTag) inviteRaw;

                UUID playerId =
                        inviteTag.getUUID("Player");

                city.addInvite(
                        playerId,
                        inviteTag.hasUUID("Inviter") ? inviteTag.getUUID("Inviter") : null
                );
                if(inviteTag.hasUUID("Token")&&city.getInvite(playerId)!=null)city.getInvite(playerId).restoreToken(inviteTag.getUUID("Token"));
                else manager.setDirty();
            }

            ListTag projects = cityTag.getList("Projects", Tag.TAG_COMPOUND);
            for (Tag projectRaw : projects) {
                CompoundTag projectTag = (CompoundTag) projectRaw;
                try {
                    ResourceLocation dimensionId = ResourceLocation.tryParse(
                            projectTag.getString("Dimension")
                    );
                    ResourceLocation depositId = ResourceLocation.tryParse(
                            projectTag.getString("Deposit")
                    );
                    ResourceLocation resourceId = ResourceLocation.tryParse(
                            projectTag.getString("Resource")
                    );
                    int typeId = projectTag.getInt("Type");
                    if (dimensionId == null || depositId == null || resourceId == null
                            || typeId < 0 || typeId >= CityProjectType.values().length) {
                        continue;
                    }
                    city.addProject(new CityProject(
                            projectTag.getUUID("ProjectId"),
                            id,
                            CityProjectType.values()[typeId],
                            dimensionId,
                            NbtUtils.readBlockPos(projectTag, "ControllerPos")
                                    .orElse(BlockPos.ZERO),
                            projectTag.getUUID("Creator"),
                            depositId,
                            resourceId,
                            projectTag.getDouble("Richness")
                    ));
                } catch (RuntimeException ignored) {
                    // Preserve the city even if one project entry is damaged.
                }
            }

            manager.cities.put(
                    id,
                    city
            );
            if (!city.isPylonActive() && cityTag.contains("PylonMove", Tag.TAG_COMPOUND)) {
                var plan = CityRelocation.Plan.decode(cityTag.getCompound("PylonMove"));
                if (plan != null) manager.pendingMoves.put(id, plan);
                else LOGGER.warn("Discarded invalid pylon ticket for city {}. Original claims retained", id);
            }
        }

        for (Tag raw : tag.getList("Relations", Tag.TAG_COMPOUND)) {
            CompoundTag relation = (CompoundTag) raw;
            if (!relation.hasUUID("From") || !relation.hasUUID("To")) continue;
            UUID from = relation.getUUID("From");
            UUID to = relation.getUUID("To");
            if (!from.equals(to) && manager.cities.containsKey(from) && manager.cities.containsKey(to)) {
                manager.trustedCities.computeIfAbsent(from, ignored -> new HashSet<>()).add(to);
            }
        }

        for (Tag raw : tag.getList("TerritoryAccess", Tag.TAG_COMPOUND)) {
            CompoundTag grant = (CompoundTag) raw;
            if (!grant.hasUUID("From") || !grant.hasUUID("To")) continue;
            UUID from=grant.getUUID("From"), to=grant.getUUID("To");
            if (!from.equals(to) && manager.cities.containsKey(from) && manager.cities.containsKey(to))
                manager.territoryAccess.computeIfAbsent(from, ignored -> new HashSet<>()).add(to);
        }

        /*
         * Точечные разрешения на взаимодействие. Устаревшие записи
         * (город удалён, блок не парсится) пропускаются: одна
         * повреждённая запись не задерживает загрузку мира, а при
         * первой проверке защите всё равно нужен живой блок сверху.
         */
        for (Tag raw : tag.getList("InteractionGrants", Tag.TAG_COMPOUND)) {
            CompoundTag grant = (CompoundTag) raw;
            if (!grant.hasUUID("City")) continue;
            ResourceLocation dimension = ResourceLocation.tryParse(grant.getString("Dimension"));
            ResourceLocation blockId = ResourceLocation.tryParse(grant.getString("Block"));
            if (dimension == null || blockId == null) continue;
            BlockPos pos = new BlockPos(
                    grant.getInt("X"),
                    grant.getInt("Y"),
                    grant.getInt("Z")
            );
            manager.interactionGrants
                    .computeIfAbsent(grant.getUUID("City"), ignored -> new java.util.HashMap<>())
                    .put(new GrantKey(dimension, pos), new InteractionGrant(dimension, pos, blockId));
        }
        /* Города, которых уже нет, грантов не держат. */
        manager.interactionGrants.keySet().retainAll(manager.cities.keySet());

        /*
         * Транспортные гранты: дельты блоков относительно терминала
         * регистрации. Устаревшие записи (город удалён) пропускаются;
         * протухание по типу блока снимается первой проверкой защиты.
         */
        for (Tag raw : tag.getList("TransportGrants", Tag.TAG_COMPOUND)) {
            CompoundTag grant = (CompoundTag) raw;
            if (!grant.hasUUID("City") || !grant.hasUUID("Token")) continue;
            ResourceLocation blockId = ResourceLocation.tryParse(grant.getString("Block"));
            if (blockId == null) continue;
            BlockPos delta = new BlockPos(
                    grant.getInt("X"),
                    grant.getInt("Y"),
                    grant.getInt("Z")
            );
            manager.transportGrants
                    .computeIfAbsent(grant.getUUID("City"), ignored -> new java.util.HashMap<>())
                    .computeIfAbsent(grant.getUUID("Token"), ignored -> new java.util.HashMap<>())
                    .put(delta, blockId);
        }
        manager.transportGrants.keySet().retainAll(manager.cities.keySet());
        /*
         * Индекс владения участками строится один раз после того, как
         * все города прочитаны и мигрированы: до этого момента
         * пересечения участков ещё не разрешены, и строить индекс
         * по ходу чтения означало бы перетирать записи.
         */
        manager.rebuildClaimIndex();
        if (tag.contains(EstateManager.KEY)) {
            manager.estates = EstateManager.restore(manager, tag.get(EstateManager.KEY));
        }
        manager.stateLand.restore(tag.get(StateLand.KEY));

        if (!manager.migratedCities.isEmpty()) {
            LOGGER.info(
                    "Migrated {} city/cities from the legacy square territory to 50x50 plot claims: {}",
                    manager.migratedCities.size(),
                    manager.cities.values().stream()
                            .filter(city -> manager.migratedCities.contains(city.getId()))
                            .map(City::getName)
                            .toList()
            );
        }

        return manager;
    }

    /**
     * Читает список участков города из NBT.
     *
     * <p>Измерение берётся у города, а не из записи: запись хранит
     * только координаты сетки. Так в одном файле не может оказаться
     * город, «захвативший» участок чужого измерения, и одна повреждённая
     * запись не ломает загрузку — она просто пропускается.
     */
    private static Set<CityPlot> readPlots(ListTag claims) {
        Set<CityPlot> plots = new LinkedHashSet<>();
        for (Tag raw : claims) {
            if (!(raw instanceof CompoundTag claimTag)) {
                continue;
            }
            ResourceLocation dimension =
                    ResourceLocation.tryParse(claimTag.getString("Dimension"));
            if (dimension == null) {
                continue;
            }
            plots.add(new CityPlot(
                    dimension,
                    claimTag.getInt("PlotX"),
                    claimTag.getInt("PlotZ")
            ));
        }
        return plots;
    }

    /**
     * Пересобирает индекс {@code участок → город} из канонических данных.
     *
     * <p>Вызывается после загрузки. Каноническим остаётся набор участков
     * внутри города: индекс — производная величина, и в NBT он не
     * пишется, поэтому рассинхронизация «индекс vs город» невозможна
     * по построению.
     *
     * <p>Сначала резервируем участки пилонов. При прочих равных явно
     * сохранённые участки имеют приоритет над миграцией старого квадрата,
     * затем сравниваем UUID, независимо от порядка записей и обхода HashMap.
     */
    private void rebuildClaimIndex() {
        claimOwners.clear();
        overlappingPylons.clear();
        Set<UUID> migrated = Set.copyOf(migratedCities);
        List<City> ordered = cities.values().stream()
                .sorted(java.util.Comparator.comparing((City c) -> migrated.contains(c.getId()))
                        .thenComparing(City::getId))
                .toList();

        // Если два пилона оказались в одной клетке, не отбираем её у
        // единственного записанного владельца при следующей загрузке.
        for (City city : ordered) {
            CityPlot pylon = city.getPylonPlot();
            if (!pylon.isValid()) {
                LOGGER.error("City {} has invalid pylon plot {}", city.getId(), pylon);
                continue;
            }
            UUID previous = claimOwners.putIfAbsent(pylon, city.getId());
            if (previous != null && city.hasClaim(pylon) && !cities.get(previous).hasClaim(pylon)) {
                claimOwners.put(pylon, city.getId());
            }
        }

        for (City city : ordered) {
            CityPlot pylon = city.getPylonPlot();
            UUID owner = claimOwners.get(pylon);
            if (owner != null && !owner.equals(city.getId())) {
                overlappingPylons.add(pylon);
                LOGGER.error("Conflicting pylons at {}: owner {}, city {} needs manual review",
                        pylon, owner, city.getId());
            } else if (city.addClaim(pylon)) {
                setDirty();
                LOGGER.warn("Restored missing pylon plot {} for city {}", pylon, city.getId());
            }

            boolean lostClaim = false;
            for (CityPlot plot : city.getClaimedPlots()) {
                UUID previous = claimOwners.putIfAbsent(plot, city.getId());
                if (previous != null && !previous.equals(city.getId())) {
                    city.removeClaim(plot);
                    lostClaim = true;
                    setDirty();
                    LOGGER.warn("City {} lost overlapping plot {} to city {}", city.getId(), plot, previous);
                }
            }
            if (lostClaim && city.hasClaim(pylon) && !CityClaims.isConnected(pylon, city.getClaimedPlots())) {
                LOGGER.warn("City {} retained detached plots after overlap recovery; review its boundary",
                        city.getId());
            }
        }
    }

    // =========================================================
    // SAVE
    // =========================================================

    @Override
    public CompoundTag save(
            CompoundTag tag,
            HolderLookup.Provider registries
    ) {
        resolveOperatorCity();
        if(operatorCityId!=null)tag.putUUID("OperatorCity",operatorCityId);
        else tag.remove("OperatorCity");

        ListTag cityList =
                new ListTag();

        for (City city : cities.values()) {

            CompoundTag cityTag =
                    new CompoundTag();

            // -------------------------------------------------
            // CITY BASIC DATA
            // -------------------------------------------------

            cityTag.putUUID(
                    "Id",
                    city.getId()
            );

            cityTag.putString(
                    "Name",
                    city.getName()
            );

            cityTag.putUUID(
                    "Owner",
                    city.getOwner()
            );

            cityTag.put(
                    "PylonPos",
                    NbtUtils.writeBlockPos(
                            city.getPylonPos()
                    )
            );

            cityTag.putInt(
                    "Level",
                    city.getLevel()
            );
            cityTag.putString("PylonDimension", city.getPylonDimension().toString());

            cityTag.putBoolean("PylonActive", city.isPylonActive());
            var move = pendingMoves.get(city.getId());
            if (!city.isPylonActive() && move != null) cityTag.put("PylonMove", move.encode());
            cityTag.put("DefenseBattery", city.defense().save());
            cityTag.putInt("TradeReputation", city.getTradeReputation());
            CompoundTag blueprintTiers = new CompoundTag();
            for (Structure structure : Structure.values()) {
                int unlocked = city.getUnlockedBlueprintTier(structure);
                if (unlocked != City.defaultBlueprintTier(structure)) {
                    blueprintTiers.putInt(structure.key(), unlocked);
                }
            }
            cityTag.put("BlueprintTiers", blueprintTiers);
            cityTag.putBoolean("ResearchBlueprints",true);

            /*
             * Цвет города. 24 бита без альфы — ровно столько, сколько
             * нужно карте; альфа задаётся при отрисовке и от города
             * не зависит.
             */
            cityTag.putInt("Color", city.getColorRgb());
            cityTag.putString("Description", city.getIdentity().description());
            cityTag.putString("Emblem", city.getIdentity().pixels());
            cityTag.putLong("IdentityRevision", city.getIdentityRevision());

            /*
             * Участки территории. Наличие этой секции — признак города
             * нового формата: при загрузке её отсутствие запускает
             * миграцию со старого квадрата.
             */
            ListTag claims = new ListTag();
            for (CityPlot plot : city.getClaimedPlots()) {
                CompoundTag claimTag = new CompoundTag();
                claimTag.putString("Dimension", plot.dimension().toString());
                claimTag.putInt("PlotX", plot.plotX());
                claimTag.putInt("PlotZ", plot.plotZ());
                claims.add(claimTag);
            }
            cityTag.put("Claims", claims);

            ListTag projects = new ListTag();
            for (CityProject project : city.getProjects()) {
                CompoundTag projectTag = new CompoundTag();
                projectTag.putUUID("ProjectId", project.projectId());
                projectTag.putInt("Type", project.projectType().ordinal());
                projectTag.putString("Dimension", project.dimensionId().toString());
                projectTag.put("ControllerPos", NbtUtils.writeBlockPos(project.controllerPos()));
                projectTag.putUUID("Creator", project.creatorId());
                projectTag.putString("Deposit", project.depositId().toString());
                projectTag.putString("Resource", project.resourceId().toString());
                projectTag.putDouble("Richness", project.richness());
                projects.add(projectTag);
            }
            cityTag.put("Projects", projects);

            // -------------------------------------------------
            // MEMBERS
            // -------------------------------------------------

            ListTag members =
                    new ListTag();

            for (
                    CityMember member
                    : city.getPrimaryMembers()
            ) {

                CompoundTag memberTag =
                        new CompoundTag();

                memberTag.putUUID(
                        "Player",
                        member.getPlayerId()
                );

                memberTag.putInt(
                        "Role",
                        member.getRole().ordinal()
                );

                members.add(
                        memberTag
                );
            }

            cityTag.put(
                    "Members",
                    members
            );

            // -------------------------------------------------
            // INVITES
            // -------------------------------------------------

            ListTag invites =
                    new ListTag();

            for (
                    CityInvite invite
                    : city.getInvites()
            ) {

                CompoundTag inviteTag =
                        new CompoundTag();

                inviteTag.putUUID("Player", invite.getPlayerId()); if(invite.getInvokerId()!=null)inviteTag.putUUID("Inviter", invite.getInvokerId());
                inviteTag.putUUID("Token",invite.token());

                invites.add(
                        inviteTag
                );
            }

            cityTag.put(
                    "Invites",
                    invites
            );

            cityList.add(
                    cityTag
            );
        }

        tag.put(
                "Cities",
                cityList
        );

        ListTag relations = new ListTag();
        trustedCities.forEach((from, targets) -> targets.forEach(to -> {
            if (!from.equals(to) && cities.containsKey(from) && cities.containsKey(to)) {
                CompoundTag relation = new CompoundTag();
                relation.putUUID("From", from);
                relation.putUUID("To", to);
                relations.add(relation);
            }
        }));
        tag.put("Relations", relations);
        ListTag access = new ListTag();
        territoryAccess.forEach((from,targets)->targets.forEach(to->{
            if (!from.equals(to) && cities.containsKey(from) && cities.containsKey(to)) {
                CompoundTag grant=new CompoundTag();grant.putUUID("From",from);grant.putUUID("To",to);access.add(grant);
            }
        }));
        tag.put("TerritoryAccess",access);

        /*
         * Точечные разрешения на взаимодействие: пульт доступа открывает
         * конкретный блок для ПКМ каждому. Пишутся только для живых
         * городов — удалённый город не оставляет грантов в сохранении.
         */
        ListTag interactionTag = new ListTag();
        interactionGrants.forEach((cityId, grants) -> {
            if (!cities.containsKey(cityId)) return;
            grants.values().forEach(grant -> {
                BlockPos pos = grant.pos();
                CompoundTag grantTag = new CompoundTag();
                grantTag.putUUID("City", cityId);
                grantTag.putString("Dimension", grant.dimension().toString());
                grantTag.putInt("X", pos.getX());
                grantTag.putInt("Y", pos.getY());
                grantTag.putInt("Z", pos.getZ());
                grantTag.putString("Block", grant.blockId().toString());
                interactionTag.add(grantTag);
            });
        });
        tag.put("InteractionGrants", interactionTag);

        /*
         * Транспортные гранты: пульт открывает отдельные блоки физической
         * конструкции по дельтам относительно терминала регистрации.
         * Хранятся в SavedData, а не в NBT терминала: данные не должны
         * синхронизироваться клиенту вместе с contraption'ом и должны
         * переживать удаление города единым механизмом dropCity.
         */
        ListTag transportTag = new ListTag();
        transportGrants.forEach((cityId, tokens) -> {
            if (!cities.containsKey(cityId)) return;
            tokens.forEach((token, deltas) -> deltas.forEach((delta, blockId) -> {
                CompoundTag grantTag = new CompoundTag();
                grantTag.putUUID("City", cityId);
                grantTag.putUUID("Token", token);
                grantTag.putInt("X", delta.getX());
                grantTag.putInt("Y", delta.getY());
                grantTag.putInt("Z", delta.getZ());
                grantTag.putString("Block", blockId.toString());
                transportTag.add(grantTag);
            }));
        });
        tag.put("TransportGrants", transportTag);
        estates.saveInto(tag);
        stateLand.saveInto(tag);

        return tag;
    }

    // =========================================================
    // GET MANAGER
    // =========================================================

    private static final SavedData.Factory<CityManager> CITY_STORAGE =
            new SavedData.Factory<>(CityManager::new, CityManager::load, null);

    /** Spatial queries never need to refresh the operator roster or look up a city by name. */
    public static TerritoryContext landAt(ServerLevel level, BlockPos pos) {
        var overworld = level.getServer().overworld();
        if (overworld == null) return TerritoryContext.QUARANTINED;
        CityManager manager=overworld.getDataStorage().computeIfAbsent(CITY_STORAGE, DATA_NAME);
        var dimension=level.dimension().location();
        return manager.territoryAt(dimension,pos);
    }

    public static CityManager get(ServerLevel level) {
        CityManager manager = level.getDataStorage().computeIfAbsent(CITY_STORAGE, DATA_NAME);
        if (manager.politics == null && !manager.politicsUnavailable) {
            var data = com.example.examplemod.alliance.AllianceSavedData.tryGet(level.getServer());
            manager.attachPolitics(data == null ? null : data.book);
        }
        if (manager.contracts==null) manager.attachTreaties(() -> com.example.examplemod.economy.EconomyManager.get(level).treaties());
        manager.activeBuildProjects = id -> com.example.examplemod.economy.EconomyManager.get(level).projects().hasActive(id);
        manager.operatorRoster=()->OperatorCityRoster.current(level.getServer());
        manager.resolveOperatorCity();
        return manager;
    }

    // =========================================================
    // CREATE CITY
    // =========================================================

    /**
     * Основывает город. Только когда участок пилона свободен.
     *
     * @return null, если участок под новым пилоном уже принадлежит другому городу
     */
    public City createCity(
            String name,
            UUID owner,
            BlockPos pylonPos
    ) {

        return createCity(name, owner, net.minecraft.world.level.Level.OVERWORLD.location(), pylonPos);
    }

    /**
     * Основывает город на участке пилона.
     *
     * <p>Город сразу получает один участок 50×50 вокруг пилона, и
     * участок под пилона должен быть свободен: нельзя основать
     * столицу на чужой земле. Старая модель квадратов разрешала
     * перекрытие, но с участками перекрытие означало бы, что один
     * блок принадлежит двум городам, а защита зависела бы от
     * порядка обхода — поэтому здесь явный отказ.
     *
     * @return новый город либо {@code null}, если участок занят
     */
    public City createCity(
            String name,
            UUID owner,
            ResourceLocation pylonDimension,
            BlockPos pylonPos
    ) {

        if (name == null || name.isBlank() || owner == null || pylonPos == null
                || pylonDimension == null) {
            return null;
        }

        CityPlot pylonPlot = CityClaims.pylonPlot(pylonDimension, pylonPos);
        if (!isPlotFree(pylonPlot)) {
            return null;
        }

        UUID id =
                UUID.randomUUID();

        City city =
                new City(id, name, owner, pylonPos, 1, java.util.List.of(), true,
                        java.util.List.of(), null, java.util.Map.of(), pylonDimension);

        cities.put(
                id,
                city
        );
        claimOwners.put(pylonPlot, id);

        setDirty();
        com.example.examplemod.auth.ServerTelemetryBridge.emit("CITY_CREATED", owner, id, "");

        return city;
    }

    // =========================================================
    // GET CITY
    // =========================================================

    public City getCity(
            UUID id
    ) {

        return cities.get(id);
    }

    public List<City> getCities() {
        return List.copyOf(cities.values());
    }

    public int cityCount() { return cities.size(); }
    public int claimedPlotCount() { return claimOwners.size(); }

    /** A rotating, read-only sample so one capture cannot flood the delivery queue. */
    public List<City> telemetryCities(int offset) {
        if (cities.isEmpty()) return List.of();
        return cities.values().stream().skip(Math.floorMod(offset, cities.size())).limit(64).toList();
    }

    public boolean trusts(UUID fromCityId, UUID toCityId) {
        return fromCityId != null && toCityId != null && !fromCityId.equals(toCityId)
                && trustedCities.getOrDefault(fromCityId, Set.of()).contains(toCityId);
    }

    public boolean partners(UUID firstCityId, UUID secondCityId) {
        return trusts(firstCityId, secondCityId) && trusts(secondCityId, firstCityId);
    }

    public Set<UUID> trustedCities(UUID cityId) {
        return Set.copyOf(trustedCities.getOrDefault(cityId, Set.of()));
    }

    public boolean setTrusted(UUID fromCityId, UUID toCityId, boolean trusted) {
        if (fromCityId == null || toCityId == null || fromCityId.equals(toCityId)
                || !cities.containsKey(fromCityId) || !cities.containsKey(toCityId)) return false;
        Set<UUID> targets = trustedCities.computeIfAbsent(fromCityId, ignored -> new HashSet<>());
        boolean changed = trusted ? targets.add(toCityId) : targets.remove(toCityId);
        if (targets.isEmpty()) trustedCities.remove(fromCityId);
        if (changed) {
            setDirty();
            var book=contractBook();
            if (book!=null) book.recordRelation(cities.get(fromCityId),cities.get(toCityId),true,trusted);
        }
        return changed;
    }

    public boolean grantsTerritoryAccess(UUID ownerCity, UUID guestCity) {
        return ownerCity!=null && guestCity!=null && cities.containsKey(ownerCity) && cities.containsKey(guestCity)
                && territoryAccess.getOrDefault(ownerCity,Set.of()).contains(guestCity);
    }
    /** Actor is checked here as well as by the network handler. No implicit friendship grants. */
    public boolean setTerritoryAccess(UUID ownerCity, UUID guestCity, UUID actor, boolean allowed) {
        City owner=cities.get(ownerCity);
        if(owner==null || actor==null || !owner.isAdmin(actor) || guestCity==null || ownerCity.equals(guestCity) || !cities.containsKey(guestCity))return false;
        Set<UUID> guests=territoryAccess.computeIfAbsent(ownerCity,ignored->new HashSet<>());
        boolean changed=allowed?guests.add(guestCity):guests.remove(guestCity);
        if(guests.isEmpty())territoryAccess.remove(ownerCity);
        if(changed) {
            setDirty();
            var book=contractBook();
            if (book!=null) book.recordRelation(owner,cities.get(guestCity),false,allowed);
        }
        return changed;
    }
    public boolean allowsTerritoryAction(City owner, UUID actor, boolean modify) {
        if(owner==null || cities.get(owner.getId())!=owner || actor==null)return false;
        if(owner.hasMember(actor))return modify?owner.canBuild(actor):true;
        City guest=getMemberCity(actor);
        return guest != null && (grantsTerritoryAccess(owner.getId(), guest.getId())
                || grantsStateAccess(owner.getId(), guest.getId()));
    }

    // =========================================================
    // ТОЧЕЧНЫЕ РАЗРЕШЕНИЯ НА ВЗАИМОДЕЙСТВИЕ (ПУЛЬТ ДОСТУПА)
    // =========================================================

    /**
     * Выдаёт разрешение взаимодействия с блоком Города в указанном измерении.
     *
     * <p>Новая выдача заменяет старое разрешение той же позиции: пульту
     * не нужно сначала снимать блок с охраны, чтобы переопределить его.
     * Выдающим может быть любой участник города — проверку членства
     * выполняет вызывающий (обработчик предмета), как это делает и
     * {@link CityTerritoryHandlers} со своими территориальными пакетами.
     */
    public void addInteractionGrant(City city, ResourceLocation dimension, BlockPos pos, ResourceLocation blockId) {
        if (city == null || dimension == null || pos == null || blockId == null) return;
        City stored = cities.get(city.getId());
        if (stored != city) return;
        BlockPos fixed = pos.immutable();
        interactionGrants.computeIfAbsent(city.getId(), ignored -> new java.util.HashMap<>())
                .put(new GrantKey(dimension, fixed), new InteractionGrant(dimension, fixed, blockId));
        setDirty();
    }

    /** Immutable snapshot for the access remote's read-only client preview. */
    public java.util.List<InteractionGrant> interactionGrants(City city) {
        if (city == null || cities.get(city.getId()) != city) return java.util.List.of();
        return java.util.List.copyOf(interactionGrants.getOrDefault(city.getId(), java.util.Map.of()).values());
    }

    /** Текущее разрешение блока или {@code null} — блок охраняется общими правилами. */
    public InteractionGrant interactionGrant(City city, BlockPos pos) {
        return city == null ? null : interactionGrant(city, city.getPylonDimension(), pos);
    }

    public InteractionGrant interactionGrant(City city, ResourceLocation dimension, BlockPos pos) {
        if (city == null || dimension == null || pos == null || cities.get(city.getId()) != city) return null;
        var grants = interactionGrants.get(city.getId());
        return grants == null ? null : grants.get(new GrantKey(dimension, pos));
    }

    /** Снимает разрешение. {@code true} — блок действительно был открытым. */
    public boolean removeInteractionGrant(City city, BlockPos pos) {
        return city != null && removeInteractionGrant(city, city.getPylonDimension(), pos);
    }

    public boolean removeInteractionGrant(City city, ResourceLocation dimension, BlockPos pos) {
        if (city == null || dimension == null || pos == null || cities.get(city.getId()) != city) return false;
        var grants = interactionGrants.get(city.getId());
        if (grants == null) return false;
        boolean removed = grants.remove(new GrantKey(dimension, pos)) != null;
        if (grants.isEmpty()) interactionGrants.remove(city.getId());
        if (removed) setDirty();
        return removed;
    }

    /** Constant-time gate for the committed world-change hook; never scans cities or blocks. */
    public boolean hasBlockAccessGrants() {
        return !interactionGrants.isEmpty() || !transportGrants.isEmpty();
    }

    public boolean hasTransportAccessGrants() {
        return !transportGrants.isEmpty();
    }

    /** A committed type transition revokes the old position, including chest -> air -> chest. */
    public void onBlockChanged(ResourceLocation dimension, BlockPos pos,
                               ResourceLocation previousBlock, ResourceLocation nextBlock) {
        if (dimension == null || pos == null || previousBlock == null || nextBlock == null
                || previousBlock.equals(nextBlock) || interactionGrants.isEmpty()) return;
        // Inspect saved grant maps only, not cities' plots or blocks. A grant can outlive
        // a territory move, so the current claim owner alone is not sufficient here.
        boolean removed = false;
        var key = new GrantKey(dimension, pos);
        var iterator = interactionGrants.entrySet().iterator();
        while (iterator.hasNext()) {
            var grants = iterator.next().getValue();
            if (grants.remove(key) != null) removed = true;
            if (grants.isEmpty()) iterator.remove();
        }
        if (removed) setDirty();
    }

    /** Same lifecycle for a real sublevel block; assembly relocation does not call this hook. */
    public void onTransportBlockChanged(City city, UUID token, BlockPos delta,
                                        ResourceLocation previousBlock, ResourceLocation nextBlock) {
        if (previousBlock == null || nextBlock == null || previousBlock.equals(nextBlock)) return;
        purgeTransportAccess(city, token, delta);
    }

    /**
     * Единый проверяемый предикат защиты: стоит ли блок «под открытым пультом».
     *
     * <p>Стёршийся грант блок помечен другим блоком сверху, а не записью в
     * гранте — так разрешение не может пережить замену блока: первая же
     * проверка после замены снимает устаревшую запись.
     */
    public boolean allowsInteraction(City city, ResourceLocation dimension, BlockPos pos, ResourceLocation blockId) {
        if (city == null || dimension == null || pos == null || blockId == null) return false;
        InteractionGrant grant = interactionGrant(city, dimension, pos);
        if (grant == null) return false;
        if (!grant.blockId().equals(blockId)) {
            removeInteractionGrant(city, dimension, pos);
            return false;
        }
        return true;
    }

    /**
     * Переключает точечное разрешение взаимодействия с блоком
     * физической конструкции (пульт-тумблер).
     *
     * <p>Гранты адресуются по дельте блока относительно терминала
     * регистрации: летящая конструкция меняет мировые координаты,
     * а относительные у неё постоянны. Выдающим может быть любой
     * участник города — проверку членства выполняет вызывающий
     * (обработчик предмета), как и для статических грантов.
     *
     * @return {@code true} — грант выдан, {@code false} — снят.
     */
    public java.util.Map<BlockPos, ResourceLocation> transportAccessSnapshot(City city, UUID token) {
        if (city == null || token == null || cities.get(city.getId()) != city) return java.util.Map.of();
        return java.util.Map.copyOf(transportGrants.getOrDefault(city.getId(), java.util.Map.of())
                .getOrDefault(token, java.util.Map.of()));
    }

    public boolean toggleTransportAccess(City city, UUID token, BlockPos delta, ResourceLocation blockId) {
        if (city == null || token == null || delta == null || blockId == null) return false;
        if (cities.get(city.getId()) != city) return false;
        Map<UUID, Map<BlockPos, ResourceLocation>> byToken =
                transportGrants.computeIfAbsent(city.getId(), ignored -> new java.util.HashMap<>());
        Map<BlockPos, ResourceLocation> grants =
                byToken.computeIfAbsent(token, ignored -> new java.util.HashMap<>());
        boolean removed = grants.remove(delta) != null;
        if (removed) {
            setDirty();
            if (grants.isEmpty()) byToken.remove(token);
            if (byToken.isEmpty()) transportGrants.remove(city.getId());
            return false;
        }
        grants.put(delta, blockId);
        setDirty();
        return true;
    }

    /**
     * Единый проверяемый предикат защиты: открыт ли конкретный блок
     * конструкции с указанным терминалом.
     *
     * <p>Стёршийся грант (блок на дельте заменён) снимается первой же
     * проверкой — по стату {@link #allowsInteraction}: разрешение не
     * может пережить замену блока.
     */
    public boolean allowsTransportAccess(City city, UUID token, BlockPos delta, ResourceLocation blockId) {
        if (city == null || token == null || delta == null || blockId == null) return false;
        Map<BlockPos, ResourceLocation> grants = transportGrants
                .getOrDefault(city.getId(), java.util.Map.of())
                .getOrDefault(token, java.util.Map.of());
        ResourceLocation granted = grants.get(delta);
        if (granted == null) return false;
        if (!granted.equals(blockId)) {
            purgeTransportAccess(city, token, delta);
            return false;
        }
        return true;
    }

    private void purgeTransportAccess(City city, UUID token, BlockPos delta) {
        if (city == null || token == null || delta == null) return;
        if (cities.get(city.getId()) != city) return;
        Map<UUID, Map<BlockPos, ResourceLocation>> byToken = transportGrants.get(city.getId());
        if (byToken == null) return;
        Map<BlockPos, ResourceLocation> grants = byToken.get(token);
        if (grants == null) return;
        if (grants.remove(delta) != null) {
            setDirty();
            if (grants.isEmpty()) byToken.remove(token);
            if (byToken.isEmpty()) transportGrants.remove(city.getId());
        }
    }

    private void removeRelations(UUID cityId) {
        territoryAccess.remove(cityId);
        territoryAccess.values().forEach(targets->targets.remove(cityId));
        territoryAccess.entrySet().removeIf(entry->entry.getValue().isEmpty());
        trustedCities.remove(cityId);
        trustedCities.values().forEach(targets -> targets.remove(cityId));
        trustedCities.entrySet().removeIf(entry -> entry.getValue().isEmpty());
    }

    /** Unlocks the requested tier and all prerequisites. */
    public boolean unlockBlueprintTier(UUID cityId, Structure structure, Tier tier) {
        return updateBlueprintTier(cityId, structure, tier, true);
    }

    /** Locks the requested tier and every higher tier. */
    public boolean lockBlueprintTier(UUID cityId, Structure structure, Tier tier) {
        return updateBlueprintTier(cityId, structure, tier, false);
    }

    private boolean updateBlueprintTier(UUID cityId, Structure structure, Tier tier, boolean unlock) {
        City city = cities.get(cityId);
        if (city == null || tier.level() > structure.maxTier().level()) {
            return false;
        }
        int current = city.getUnlockedBlueprintTier(structure);
        int limit = unlock ? Math.max(current, tier.level()) : Math.min(current, tier.level() - 1);
        if (!city.setBlueprintTierLimit(structure, limit)) {
            return false;
        }
        setDirty();
        return true;
    }

    public City getCityByName(String name) {
        if (name == null) {
            return null;
        }
        for (City city : cities.values()) {
            if (city.getName().equalsIgnoreCase(name.trim())) {
                return city;
            }
        }
        return null;
    }

    public CityProject getProject(UUID projectId) {
        for (City city : cities.values()) {
            CityProject project = city.getProject(projectId);
            if (project != null) {
                return project;
            }
        }
        return null;
    }

    public boolean addProject(City city, CityProject project) {
        if (city == null || project == null || cities.get(city.getId()) != city) {
            return false;
        }
        boolean added = city.addProject(project);
        if (added) com.example.examplemod.auth.ServerTelemetryBridge.emit("PROJECT_ADDED", project.creatorId(), project.projectId(), project.projectType().name());
        if (added) {
            setDirty();
        }
        return added;
    }

    public CityProject removeProject(City city, UUID projectId) {
        if (city == null || cities.get(city.getId()) != city) {
            return null;
        }
        CityProject removed = city.removeProject(projectId);
        if (removed != null) {
            setDirty();
        }
        return removed;
    }

    public boolean relocateProject(
            CityProject project,
            ResourceLocation dimensionId,
            BlockPos controllerPos
    ) {
        City city = project == null ? null : cities.get(project.cityId());
        if (city == null || city.getProject(project.projectId()) != project) {
            return false;
        }
        CityProject replacement = new CityProject(
                project.projectId(), project.cityId(), project.projectType(), dimensionId,
                controllerPos, project.creatorId(), project.depositId(),
                project.resourceId(), project.richness()
        );
        if (!city.replaceProject(replacement)) {
            return false;
        }
        setDirty();
        return true;
    }

    public void markPylonRelocating(City city) {
        if (city != null && city.isPylonActive()) {
            city.setPylonActive(false);
            setDirty();
        }
    }

    public void markPylonActive(City city) {
        if (city != null && !city.isPylonActive()) {
            city.setPylonActive(true);
            pendingMoves.remove(city.getId());
            setDirty();
        }
    }

    /** A full move is separate from changing the pylon position within an existing city. */
    String checkRelocation(City city, UUID actor, CityPlot target, java.util.function.Predicate<CityPlot> allowed) {
        if (city == null || cities.get(city.getId()) != city || !city.getOwner().equals(actor)) {
            return "Перенос доступен только владельцу города.";
        }
        if (warBoundariesFixed(city) || city.getClaimedPlots().stream().anyMatch(this::occupiedAfterWar))
            return "Перенос города недоступен во время войны или оккупации.";
        CityPlot origin = city.getPylonPlot();
        if (target == null || !target.isValid() || !origin.dimension().equals(target.dimension())) {
            return "Выберите участок в том же измерении.";
        }
        if (!estates.available()) return "Администратору нужно проверить сохранение владений.";
        if (activeBuildProjects.test(city.getId())) return "Сначала завершите активные проекты строительства.";
        if (city.getProjects().stream().anyMatch(p -> city.hasClaim(CityPlot.at(p.dimensionId(), p.controllerPos())))) {
            return "Сначала отвяжите шахты на прежней территории.";
        }
        Set<CityPlot> plots = city.getClaimedPlots();
        if (!CityClaims.isConnected(origin, plots) || plots.stream().anyMatch(p -> getClaimOwner(p) != city)
                || cities.values().stream().anyMatch(c -> c != city && plots.contains(c.getPylonPlot()))) {
            return "Проверьте связность и границы текущего города.";
        }
        int dx = target.plotX() - origin.plotX();
        int dz = target.plotZ() - origin.plotZ();
        for (CityPlot plot : plots) {
            CityPlot moved = plot.offset(dx, dz);
            if (!moved.isValid() || !allowed.test(moved)) return "Часть территории выходит за границу доступной земли.";
            if (city.hasClaim(moved)) return "Выберите место без пересечения с прежней территорией.";
            if (!isPlotFree(moved)) return "Участок у X " + moved.centerX() + ", Z " + moved.centerZ() + " занят.";
        }
        return "";
    }

    /** Called immediately after physically collecting the pylon. Ownership stays at the old location. */
    void beginRelocation(City city, CityRelocation.Plan plan) {
        markPylonRelocating(city);
        pendingMoves.put(city.getId(), plan);
        setDirty();
    }

    /** Run before item consumption, and again at the actual block placement commit. */
    String placeRelocation(City city, UUID actor, UUID token, ResourceLocation dimension, BlockPos pos,
                           java.util.function.Predicate<CityPlot> allowed, boolean commit) {
        if (city == null || cities.get(city.getId()) != city || !city.getOwner().equals(actor)) {
            return "Только владелец города может установить пилон.";
        }
        var plan = pendingMoves.get(city.getId());
        if (city.isPylonActive() || plan == null || !plan.token().equals(token)) {
            return "Перенос уже завершён или отменён.";
        }
        CityPlot destination = CityPlot.at(dimension, pos);
        if (getClaimOwner(destination) == city) {
            // Even a changed shape, occupied destination or new project must not prevent cancellation.
            if (commit && !rebindPylon(city, dimension, pos)) return "Не удалось восстановить пилон.";
            return "";
        }
        if (!plan.target().equals(destination)) {
            return "Установите пилон на выбранном участке " + CityRelocation.area(plan.target())
                    + " или верните его на прежнюю территорию.";
        }
        if (!plan.matches(city)) return "Город изменился. Верните пилон на прежнюю территорию.";
        String rejection = checkRelocation(city, actor, destination, allowed);
        if (!commit || !rejection.isEmpty()) return rejection;
        CityPlot origin = city.getPylonPlot();
        if (!rebaseClaims(city, dimension, pos, destination.plotX() - origin.plotX(),
                destination.plotZ() - origin.plotZ())) return "Не удалось перенести город.";
        pendingMoves.remove(city.getId());
        return "";
    }

    /**
     * Перепривязывает City Pylon после его переноса.
     *
     * <p><b>Территория при переносе не пересоздаётся.</b> Участки
     * принадлежат городу, а не пилону, поэтому перенос пилона внутри
     * своей территории ничего в ней не меняет. Перенос за пределы
     * своей территории отклоняется: иначе пилон оказался бы вне
     * защищённой земли, а правило смежности перестало бы работать —
     * не от чего было бы расширяться.
     *
     * <p>Перенос в другое измерение переносит форму территории
     * целиком: участки сдвигаются на разницу участков пилона,
     * поэтому новый пилон снова внутри своей земли, а размер и форма
     * территории сохраняются. Ни один участок не исчезает и не
     * создаётся заново.
     *
     * @return true, если перенос выполнен
     */
    public boolean rebindPylon(City city, ResourceLocation dimension, BlockPos pos) {
        if (city == null || dimension == null || pos == null
                || cities.get(city.getId()) != city || city.isPylonActive()) {
            return false;
        }

        CityPlot previousPylonPlot = city.getPylonPlot();
        CityPlot targetPylonPlot = CityClaims.pylonPlot(dimension, pos);

        if (dimension.equals(previousPylonPlot.dimension())) {
            if (!city.ownsBlock(dimension, pos.getX(), pos.getZ())) {
                return false;
            }
            city.rebindPylon(dimension, pos);
            pendingMoves.remove(city.getId());
        } else {
            if (pendingMoves.containsKey(city.getId())) return false;
            /*
             * Смена измерения идёт через rebaseClaims: он перепривязывает
             * пилон первым, потому что участки нового измерения должны
             * совпасть с измерением города, и только потом сдвигает их.
             * При отказе всё возвращается назад целиком.
             */
            if (!rebaseClaims(city, dimension, pos,
                    targetPylonPlot.plotX() - previousPylonPlot.plotX(),
                    targetPylonPlot.plotZ() - previousPylonPlot.plotZ())) {
                return false;
            }
            return true;
        }

        /*
         * Участок пилона обязан принадлежать городу. При переносе в
         * пределах измерения он принадлежал уже; строка остаётся как
         * страховка от будущих путей переноса.
         */
        CityPlot newPylonPlot = city.getPylonPlot();
        if (!city.hasClaim(newPylonPlot)) {
            claimOwners.remove(previousPylonPlot);
            if (city.addClaim(newPylonPlot)) {
                claimOwners.put(newPylonPlot, city.getId());
            }
        }
        setDirty();
        return true;
    }

    /**
     * Переносит территорию города целиком на свободную землю.
     *
     * <p>Участки сдвигаются на разницу участков пилона, поэтому новый
     * пилон снова внутри своей земли, а размер и форма территории
     * сохраняются: ни один участок не исчезает и не создаётся заново.
     *
     * <p>Перенос отменяется целиком, если хотя бы один целевой участок
     * уже занят: частично применённый сдвиг оставил бы индекс и данные
     * города в разных состояниях и отнял бы у города часть земли.
     *
     * @return true, если перенос выполнен
     */
    private boolean rebaseClaims(City city, ResourceLocation dimension, BlockPos pos,
                                 int deltaX, int deltaZ) {
        if (!city.hasClaim(city.getPylonPlot()) || activeBuildProjects.test(city.getId())
                || warBoundariesFixed(city) || city.getClaimedPlots().stream().anyMatch(this::occupiedAfterWar)) return false;
        ResourceLocation previousDimension = city.getPylonDimension();
        BlockPos previousPos = city.getPylonPos();
        List<CityPlot> previousPlots = new ArrayList<>(city.getClaimedPlots());

        List<CityPlot> rebased = new ArrayList<>(previousPlots.size());
        for (CityPlot plot : previousPlots) {
            CityPlot moved = new CityPlot(dimension, plot.plotX() + deltaX, plot.plotZ() + deltaZ);
            if (!moved.isValid()) {
                LOGGER.warn(
                        "Rebase of city {} would leave the world bounds; relocation refused",
                        city.getName());
                return false;
            }
            if (!isPlotFree(moved)) return false;
            rebased.add(moved);
        }

        for (CityPlot plot : previousPlots) {
            claimOwners.remove(plot, city.getId());
        }
        city.rebindPylon(dimension, pos);
        city.replaceClaimsRaw(rebased);

        for (CityPlot plot : city.getClaimedPlots()) {
            UUID previous = claimOwners.putIfAbsent(plot, city.getId());
            if (previous != null && !previous.equals(city.getId())) {
                for (CityPlot moved : city.getClaimedPlots()) {
                    claimOwners.remove(moved, city.getId());
                }
                city.rebindPylon(previousDimension, previousPos);
                city.replaceClaimsRaw(previousPlots);
                for (CityPlot restored : previousPlots) {
                    claimOwners.putIfAbsent(restored, city.getId());
                }
                LOGGER.warn(
                        "Rebase of city {} was rolled back: target plots in {} belong to another city",
                        city.getName(), dimension
                );
                return false;
            }
        }
        // Only the old core moved. Estates and token-relative vehicle access stay in place.
        clearPlotGrants(city, new HashSet<>(previousPlots));
        setDirty();
        return true;
    }

    /** Called on a committed land change only, never on a quote or a failed payment. */
    public void clearPlotGrants(City city, Set<CityPlot> plots) {
        if (city == null || cities.get(city.getId()) != city) return;
        var grants = interactionGrants.get(city.getId());
        if (grants == null) return;
        if (grants.keySet().removeIf(k -> plots.contains(CityPlot.at(k.dimension(), k.pos())))) setDirty();
        if (grants.isEmpty()) interactionGrants.remove(city.getId());
    }

    public void markChanged() {
        setDirty();
    }

    // =========================================================
    // GET CITY BY PYLON
    // =========================================================

    public City getCityByPylon(
            BlockPos pylonPos
    ) {

        for (
                City city
                : cities.values()
        ) {

            if (
                    city.getPylonPos()
                            .equals(pylonPos)
            ) {

                return city;
            }
        }

        return null;
    }

    public City getCityByPylon(ResourceLocation dimension, BlockPos pylonPos) {
        for (City city : cities.values()) {
            if (city.getPylonDimension().equals(dimension)
                    && city.getPylonPos().equals(pylonPos)) {
                return city;
            }
        }
        return null;
    }
    public City removeCityByOwner(UUID player) {

        City city = getCityByOwner(player);

        if (city == null) {
            return null;
        }

        if (!estates.available() || estates.hasEstates(city.getId()) || activeBuildProjects.test(city.getId())
                || politicsUnavailable || hasPoliticalMembership(city.getId()) || hasTreaty(city.getId())) return null;
        dropCity(city.getId());

        setDirty();

        return city;
    }

    /**
     * Забывает город во всех индексах: города, доверия и владения участками.
     *
     * <p>Единая точка удаления: раньше удаление города забывало про
     * участки, и после удаления они оставались бы занятыми в
     * пространственном индексе, хотя город больше не существует.
     */
    private void dropCity(UUID cityId) {
        cities.remove(cityId);
        pendingMoves.remove(cityId);
        removeRelations(cityId);
        interactionGrants.remove(cityId);
        transportGrants.remove(cityId);
        claimOwners.values().removeIf(cityId::equals);
    }
    // =========================================================
    // GET CITY BY OWNER
    // =========================================================

    public City getCityByOwner(
            UUID player
    ) {

        for (
                City city
                : cities.values()
        ) {

            if (
                    city.getOwner()
                            .equals(player)
            ) {

                return city;
            }
        }

        return null;
    }
    // =========================================================
    // ВЛАДЕНИЕ УЧАСТКАМИ
    // =========================================================

    /**
     * Городской участок в основном контуре, без удалённых владений. Высота не учитывается.
     * Для проверки прав используйте {@link #territoryAt(ResourceLocation, BlockPos)}.
     */
    public City getCityAt(ResourceLocation dimension, BlockPos pos) {
        if (dimension == null || pos == null) {
            return null;
        }
        return getCityAt(dimension, pos.getX(), pos.getZ());
    }

    /** То же, что {@link #getCityAt(ResourceLocation, BlockPos)}, но для сырых координат. */
    public City getCityAt(ResourceLocation dimension, int blockX, int blockZ) {
        if (dimension == null) {
            return null;
        }
        UUID cityId = claimOwners.get(CityPlot.at(dimension, blockX, blockZ));
        return cityId == null ? null : cities.get(cityId);
    }

    /**
     * Город, которому принадлежит участок основного контура. Для проверки доступности
     * земли с учётом владений используйте {@link #isPlotFree(CityPlot)}.
     */
    public City getClaimOwner(CityPlot plot) {
        if (plot == null || !plot.isValid()) {
            return null;
        }
        UUID cityId = claimOwners.get(plot);
        return cityId == null ? null : cities.get(cityId);
    }

    /** Государственные границы участвуют в проверке выделения земли, но не в проверке привата. */
    public boolean isPlotFree(CityPlot plot) {
        return isPublicPlot(plot) && stateLand.freeForSettlement(plot);
    }

    /** Public drawings, including rural roads, survive a change in political borders. */
    public boolean isPublicPlot(CityPlot plot) {
        return plot != null && plot.isValid() && !claimOwners.containsKey(plot)
                && !OutpostUsers.reserved(this, plot)
                && estates.available() && estates.at(plot) == null
                && (!overlappingPylons.contains(plot)
                    || cities.values().stream().noneMatch(city -> plot.equals(city.getPylonPlot())));
    }

    /**
     * Занимает город участок.
     *
     * <p>Единственная точка, где территория города растёт, и
     * единственное место, где проверяются правила. Проверки идут в
     * порядке «дешёвые и важные раньше», а ответом является
     * {@link CityClaimResult}: клиент получает конкретную причину
     * отказа, а не тишину.
     *
     * <p><b>Правила.</b>
     * <ol>
     *   <li>город существует и принадлежит этому хранилищу;</li>
     *   <li>участок в пределах мира;</li>
     *   <li>участок в том же измерении, что и пилон города — город
     *       не может владеть землёй в другом мире;</li>
     *   <li>участок не занят другим городом;</li>
     *   <li>участок ещё не принадлежит этому городу;</li>
     *   <li>участок примыкает стороной хотя бы к одному уже
     *       принадлежащему участку — диагональное касание не считается.</li>
     * </ol>
     *
     * <p>Плата за расширение не взимается; действует лимит участков по уровню города. Правила
     * расширения сосредоточены в одном месте, поэтому добавление цены
     * или лимита позже — это ещё одно условие в этом методе, а не
     * переписывание модели.
     *
     * @param actor игрок, от имени которого выполняется claim; OWNER или ADMIN
     */
    public CityClaimResult releasePlot(City city,UUID actor,CityPlot plot) {
        if (city==null || cities.get(city.getId())!=city || pendingMoves.containsKey(city.getId())) return CityClaimResult.NO_CITY;
        if (!city.isAdmin(actor)) return CityClaimResult.NO_PERMISSION;
        if (!city.hasClaim(plot)) return CityClaimResult.INVALID_PLOT;
        if (warBoundariesFixed(city) || occupiedAfterWar(plot)) return CityClaimResult.NO_PERMISSION;
        if (city.getPylonPlot().equals(plot)) return CityClaimResult.KEEP_PYLON;
        var remaining=new java.util.HashSet<>(city.getClaimedPlots());
        remaining.remove(plot);
        if (!CityClaims.isConnected(city.getPylonPlot(),remaining)) return CityClaimResult.DISCONNECTED;
        city.removeClaim(plot);
        claimOwners.remove(plot,city.getId());
        clearPlotGrants(city, Set.of(plot));
        setDirty();
        com.example.examplemod.auth.ServerTelemetryBridge.emit("CITY_PLOT_RELEASED",actor,city.getId(),plot.plotX()+":"+plot.plotZ());
        return CityClaimResult.RELEASED;
    }

    public CityClaimResult purchasePlots(City city, UUID actor, List<CityPlot> plots, int quotedOwned,
            long quotedPrice, java.util.function.LongPredicate charge) {
        // Other admins can still have an old menu open when the mayor carries the pylon away.
        if (city==null || cities.get(city.getId())!=city || pendingMoves.containsKey(city.getId())) return CityClaimResult.NO_CITY;
        if (!city.isAdmin(actor)) return CityClaimResult.NO_PERMISSION;
        if (warBoundariesFixed(city)) return CityClaimResult.NO_PERMISSION;
        int owned=city.getClaimedPlotCount();
        if (plots.isEmpty() || plots.size()>100) return CityClaimResult.INVALID_PLOT;
        var free = stateLand.freeCityPlots(city);
        var territory=new java.util.HashSet<>(city.getClaimedPlots());
        for (CityPlot plot:plots) {
            if (!plot.isValid() || !plot.dimension().equals(city.getPylonDimension())) return CityClaimResult.INVALID_PLOT;
            if (!territory.add(plot)) return CityClaimResult.ALREADY_OWNED;
            if (!free.contains(plot.packedXZ()) && !isPlotFree(plot)) return CityClaimResult.OWNED_BY_OTHER_CITY;
        }
        if (territory.size()>Math.min(100,city.plotLimit())) return CityClaimResult.LIMIT_REACHED;
        if (!CityClaims.isConnected(city.getPylonPlot(),territory)) return CityClaimResult.NOT_ADJACENT;
        long cost=LandPrices.total(LandPrices.cityQuote(LandPrices.active(),owned,plots,free));
        if (owned!=quotedOwned || cost!=quotedPrice) return CityClaimResult.PRICE_CHANGED;
        if (cost > 0 && !charge.test(cost)) return CityClaimResult.INSUFFICIENT_FUNDS;
        // The entire validated batch runs on the server thread.
        stateLand.transferToCity(plots,free);
        for (CityPlot plot:plots) {
            city.addClaim(plot);
            claimOwners.put(plot,city.getId());
        }
        setDirty();
        for (CityPlot plot:plots) com.example.examplemod.auth.ServerTelemetryBridge.emit(
                "CITY_PLOT_CLAIMED",actor,city.getId(),plot.plotX()+":"+plot.plotZ());
        return CityClaimResult.CLAIMED;
    }

    public CityClaimResult claimPlot(City city, CityPlot plot, UUID actor) {
        if (city == null || cities.get(city.getId()) != city || pendingMoves.containsKey(city.getId())) {
            return CityClaimResult.NO_CITY;
        }
        if (actor == null || !city.isAdmin(actor) || warBoundariesFixed(city)) {
            return CityClaimResult.NO_PERMISSION;
        }
        if (plot == null || !plot.isValid()) {
            return CityClaimResult.INVALID_PLOT;
        }
        if (!city.getPylonDimension().equals(plot.dimension())) {
            return CityClaimResult.DIMENSION_MISMATCH;
        }
        if (city.hasClaim(plot)) {
            return CityClaimResult.ALREADY_OWNED;
        }
        var free = stateLand.freeCityPlots(city);
        if (!free.contains(plot.packedXZ()) && !isPlotFree(plot)) {
            return CityClaimResult.OWNED_BY_OTHER_CITY;
        }
        /*
         * Смежность проверяется последней: это самая дорогая проверка
         * из всех, что могут отказать, и она бессмысленна, если
         * участок уже отвергнут по другой причине.
         */
        if (city.getClaimedPlotCount() >= city.plotLimit()) return CityClaimResult.LIMIT_REACHED;
        if (!CityClaims.touchesOwned(city.getClaimedPlots(), plot)) {
            return CityClaimResult.NOT_ADJACENT;
        }

        if (!city.addClaim(plot)) {
            return CityClaimResult.ALREADY_OWNED;
        }
        stateLand.transferToCity(List.of(plot),free);
        claimOwners.put(plot, city.getId());
        setDirty();
        com.example.examplemod.auth.ServerTelemetryBridge.emit(
                "CITY_PLOT_CLAIMED", actor, city.getId(), plot.plotX() + ":" + plot.plotZ()
        );
        return CityClaimResult.CLAIMED;
    }

    /**
     * Меняет цвет города.
     *
     * <p>Только OWNER/ADMIN и только цвет из палитры: клиент присылает
     * число, и без проверки в сохранение попал бы цвет, который
     * нельзя ни показать в палитре, ни отрисовать на карте.
     */
    public boolean setCityColor(City city, int rgb, UUID actor) {
        if (city == null || cities.get(city.getId()) != city || actor == null) {
            return false;
        }
        if (!city.isAdmin(actor) || !CityColors.isPreset(rgb)) {
            return false;
        }
        if (!city.applyColor(rgb)) {
            return false;
        }
        setDirty();
        com.example.examplemod.auth.ServerTelemetryBridge.emit(
                "CITY_COLOR_CHANGED", actor, city.getId(), String.format("#%06X", rgb)
        );
        return true;
    }

    /** Public identity is editable only by the canonical city's owner/admin. */
    public String updateIdentity(City city, UUID actor, long revision, int colour, String description, String pixels) {
        if (city == null || cities.get(city.getId()) != city || actor == null || !city.isAdmin(actor)) return "forbidden";
        if (revision != city.getIdentityRevision()) return "conflict";
        if (!CityColors.isPreset(colour) || !CityIdentity.valid(description, pixels)) return "invalid";
        city.applyIdentity(new CityIdentity(description, pixels), colour);
        setDirty();
        return "saved";
    }

    /**
     * Город по координате блока без указания измерения.
     *
     * @deprecated измерение обязательно: город в Нижнем мире и город
     * в Верхнем мире с одинаковыми координатами — разные города.
     * Используйте {@link #getCityAt(ResourceLocation, BlockPos)}.
     */
    @Deprecated
    public City getCityAt(BlockPos pos) {

        for (City city : cities.values()) {

            if (city.getPylonDimension().equals(net.minecraft.world.level.Level.OVERWORLD.location())
                    && city.hasClaim(CityPlot.at(city.getPylonDimension(), pos))) {

                return city;
            }
        }

        return null;
    }
    // =========================================================
    // GET CITY BY MEMBER
    //
    // Основной город по обычному, сохраняемому членству.
    // Дополнительная OP-роль не мешает вступлению в обычный город.
    // =========================================================

    public City getCityByMember(
            UUID player
    ) {

        for (
                City city
                : cities.values()
        ) {

            if (
                    city.hasPrimaryMember(player)
            ) {

                return city;
            }
        }

        return null;
    }

    /**
     * City of the player, or {@code null} when they belong to none.
     *
     * <p>Single authorization point for "my city". Requests that are not tied to
     * a pylon cannot ask the server to identify the city: a pylon in the request
     * would be unchecked input, and trusting it would leak another city's data
     * while refusing it would make the request pointless. So the city is
     * resolved from membership alone.
     *
     * <p>{@link #getCityByMember} already matches on membership, so the second
     * check looks redundant. It is kept deliberately: it states the requirement
     * at the point of use, and {@code CityMapReadAccess} is decided from the
     * same two facts, so a later change to how a city is found cannot silently
     * widen access.
     */
    public City getMemberCity(UUID player) {
        City city = getCityByMember(player);
        return city != null && city.hasMember(player) ? city : null;
    }

    // =========================================================
    // HAS CITY
    //
    // Проверяет именно наличие собственного города.
    // =========================================================

    public boolean hasCity(
            UUID player
    ) {

        return getCityByOwner(player) != null;
    }

    // =========================================================
    // CITY COUNT
    // =========================================================

    public int getCityCount() {

        return cities.size();
    }

    // =========================================================
    // GET CITIES WITH INVITE
    // =========================================================

    public List<City> getCitiesWithInvite(
            UUID player
    ) {

        List<City> result =
                new ArrayList<>();

        for (
                City city
                : cities.values()
        ) {

            if (
                    city.hasInvite(player)
            ) {

                result.add(city);
            }
        }

        return result;
    }
    // =========================================================
// REMOVE CITY BY PYLON
// =========================================================

    public City removeCityByPylon(BlockPos pylonPos) {

        City city = getCityByPylon(pylonPos);

        if (city == null) {
            return null;
        }

        if (!estates.available() || estates.hasEstates(city.getId()) || activeBuildProjects.test(city.getId())
                || politicsUnavailable || hasPoliticalMembership(city.getId()) || hasTreaty(city.getId())) return null;
        dropCity(city.getId());

        setDirty();

        return city;
    }

    /**
     * Снимок владения участками для карты: только то, что игрок имеет
     * право видеть, и только в пределах его измерения.
     *
     * <p>Список один раз собирается из канонического хранилища городов
     * и целиком кешируется клиентом — карта не обходит города и не
     * читает сохранение в цикле кадра.
     *
     * @param ownCityId город самого игрока, может быть {@code null}
     */
    public List<CityTerritoryView> territoryViews(
            ResourceLocation dimension,
            BlockPos origin,
            int range,
            UUID ownCityId,
            java.util.function.Predicate<UUID> masterCity
    ) {
        List<CityTerritoryView> views = new ArrayList<>();
        if (dimension == null) {
            return views;
        }
        List<City> candidates=cities.values().stream().filter(java.util.Objects::nonNull)
                .filter(c->dimension.equals(c.getPylonDimension()))
                .sorted(java.util.Comparator.<City>comparingInt(c->c.getId().equals(ownCityId)?0:1)
                        .thenComparingDouble(c->origin==null?0:c.getPylonPos().distSqr(origin)))
                .toList();
        for (City city : candidates) {
            if (city == null || !dimension.equals(city.getPylonDimension())) {
                continue;
            }
            BlockPos pylon = city.getPylonPos();
            // Include visible claimed land even when its pylon is outside the requested region.
            if (!city.getId().equals(ownCityId) && origin != null && Math.max(
                    Math.abs(pylon.getX() - origin.getX()),
                    Math.abs(pylon.getZ() - origin.getZ())
            ) > range && city.getClaimedPlots().stream().noneMatch(p->
                    p.maxX()>=origin.getX()-(long)range&&p.minX()<=origin.getX()+(long)range
                    &&p.maxZ()>=origin.getZ()-(long)range&&p.minZ()<=origin.getZ()+(long)range)) {
                continue;
            }
            views.add(new CityTerritoryView(
                    city.getId(),
                    city.getName(),
                    city.getColorRgb(),
                    pylon.getX(),
                    pylon.getZ(),
                    city.getMemberCount(),
                    city.getId().equals(ownCityId),
                    masterCity != null && masterCity.test(city.getId()),
                    city.getClaimedPlots()
            ));
            if (views.size() >= com.example.examplemod.network.CityMapPeersPayload.MAX_PEERS) {
                break;
            }
        }
        return views;
    }

    /**
     * Видимая с карты территория одного города.
     *
     * <p>Только то, что нужно для рисования: идентичность, цвет,
     * позиция пилона и участки. Ни прав, ни экономики, ни участников
     * чужих городов в снимок не попадает — карта показывает факт
     * существования территории, а не доступ к управлению.
     */
    public record CityTerritoryView(
            UUID cityId,
            String name,
            int colorRgb,
            int pylonX,
            int pylonZ,
            int residents,
            boolean own,
            boolean master,
            Set<CityPlot> plots
    ) {
    }
}
