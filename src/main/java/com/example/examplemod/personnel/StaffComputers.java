package com.example.examplemod.personnel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.*;

final class StaffComputers extends SavedData {
    private static final int RADIUS = 8;
    private record Station(String dimension, BlockPos position) {}
    private final Map<Station, UUID> occupants = new HashMap<>();

    private final Map<Station, UUID> cabinets = new HashMap<>();

    private final Map<UUID, Station> workstations = new HashMap<>();
    private final Map<UUID, String> cabinetJobs = new HashMap<>();

    private final Map<UUID,String> cabinetNames = new HashMap<>();

    static StaffComputers get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new Factory<>(StaffComputers::new, StaffComputers::load, null), "ccec_staff_computers");
    }

    String claim(ServerLevel level, BlockPos origin, String job, UUID npc) {
        var workplace = switch (job) {
            case "Инженер" -> StaffWorkBlocks.TEST_BENCH.get();
            case "Ботаник" -> StaffWorkBlocks.GRAFTING_TABLE.get();
            case "Животновод" -> StaffWorkBlocks.DAIRY_BENCH.get();
            case "Повар" -> StaffWorkBlocks.PRESERVING_KETTLE.get();
            case "Оружейник" -> StaffWorkBlocks.ARMORER_BENCH.get();
            default -> throw new IllegalArgumentException("Unknown specialist: " + job);
        };
        String dimension = level.dimension().location().toString();
        BlockPos nearestWorkplace = null;
        boolean hasComputer = false;
        Station nearest = null, cabinet = null;
        boolean hasCabinet = false;
        double cabinetDistance = Double.POSITIVE_INFINITY;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (var pos : BlockPos.betweenClosed(origin.offset(-RADIUS,-RADIUS,-RADIUS), origin.offset(RADIUS,RADIUS,RADIUS))) {
            double distance = origin.distSqr(pos);
            if (distance > RADIUS * RADIUS || !level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (state.is(workplace) && (nearestWorkplace == null || distance < origin.distSqr(nearestWorkplace)))
                nearestWorkplace = pos.immutable();
            if (state.is(StaffWorkBlocks.CABINET.get())) {
                var lower = SampleCabinet.lower(pos,state);
                if (distance < cabinetDistance && SampleCabinet.complete(level,lower)) {
                    hasCabinet = true;
                    var candidate = new Station(dimension,lower.immutable());
                    if (!cabinets.containsKey(candidate)) {
                        cabinet = candidate;
                        cabinetDistance = distance;
                    }
                }
                continue;
            }
            if (!state.is(StaffWorkBlocks.COMPUTER.get())) continue;
            hasComputer = true;
            if (distance >= nearestDistance) continue;
            var candidate = new Station(dimension, pos.immutable());
            if (!occupants.containsKey(candidate)) {
                nearest = candidate;
                nearestDistance = distance;
            }
        }
        if (nearestWorkplace == null || nearest == null || cabinet == null) {
            var missing = new ArrayList<String>();
            if (nearestWorkplace == null) missing.add(switch (job) {
                case "Инженер" -> "стенд испытания механизмов";
                case "Ботаник" -> "стол прививки и рассады";
                case "Животновод" -> "стол проверки молока";
                case "Повар" -> "заготовочный котёл";
                case "Оружейник" -> "осмотровый верстак";
                default -> throw new IllegalStateException(job);
            });
            if (nearest == null) missing.add(hasComputer ? "свободный компьютер (все заняты)" : "рабочий компьютер");
            if (cabinet == null) missing.add(hasCabinet ? "свободный шкаф для образцов (все заняты)" : "шкаф для образцов");
            return "Для установки в радиусе 8 блоков требуется: " + String.join(" и ", missing);
        }
        cabinets.put(cabinet, npc);
        cabinetJobs.put(npc, job);
        occupants.put(nearest, npc);
        if (workplace instanceof SpecialistStation.Block) {
            workstations.put(npc,new Station(dimension,nearestWorkplace));
            SpecialistStation.refresh(level,nearestWorkplace);
        }
        refreshCabinet(level,cabinet.position());
        StaffComputerBlock.refresh(level, nearest.position(), true);
        setDirty();
        return null;
    }

    UUID computerOwner(ServerLevel level,BlockPos pos){
        return occupants.get(new Station(level.dimension().location().toString(),pos));
    }
    BlockPos cabinetFor(ServerLevel level,UUID owner){
        String dimension=level.dimension().location().toString();
        for(var entry:cabinets.entrySet())if(entry.getValue().equals(owner) && entry.getKey().dimension().equals(dimension))return entry.getKey().position();
        return null;
    }

    UUID cabinetOwner(ServerLevel level, BlockPos base) {
        return cabinets.get(new Station(level.dimension().location().toString(),base));
    }

    String cabinetName(UUID npc) { return cabinetNames.getOrDefault(npc,""); }

    void rename(ServerLevel level, StaffNpc npc, String name) {
        npc.setCustomName(name.isEmpty() ? null : net.minecraft.network.chat.Component.literal(name));
        npc.setCustomNameVisible(!name.isEmpty());
        for (var entry : cabinets.entrySet()) {
            if (!entry.getValue().equals(npc.getUUID())) continue;
            if (name.isEmpty()) cabinetNames.remove(npc.getUUID());
            else cabinetNames.put(npc.getUUID(),name);
            setDirty();
            var station=entry.getKey();
            for (var world : level.getServer().getAllLevels()) {
                if (world.dimension().location().toString().equals(station.dimension()) && world.hasChunkAt(station.position()))
                    refreshCabinet(world,station.position());
            }
            break;
        }
    }

    void refreshCabinet(ServerLevel level, BlockPos base) {
        UUID npc = cabinets.get(new Station(level.dimension().location().toString(),base));
        String job = npc == null ? "" : cabinetJobs.get(npc);
        if (job == null) {
            // Older saves only stored the UUID. The owner can be in a neighbouring unloaded chunk.
            if (!(level.getEntity(npc) instanceof StaffNpc staff)) {
                level.scheduleTick(base,StaffWorkBlocks.CABINET.get(),100);
                return;
            }
            job = staff.settings().getString("profession");
            cabinetJobs.put(npc,job);
            setDirty();
        }
        String name = npc == null ? "" : cabinetName(npc);
        SampleCabinet.display(level,base,name.isEmpty() ? SampleCabinet.Assignment.forJob(job) : SampleCabinet.Assignment.CUSTOM);
        if (level.getBlockEntity(base) instanceof CabinetPlate plate) plate.setLabel(name.isEmpty() && SampleCabinet.Assignment.forJob(job)==SampleCabinet.Assignment.CUSTOM ? job : name);
    }

    boolean working(ServerLevel level,BlockPos pos,SpecialistStation.Block block) {
        Station target=new Station(level.dimension().location().toString(),pos);
        return workstations.entrySet().stream().anyMatch(e -> e.getValue().equals(target)
                && block.matches(cabinetJobs.get(e.getKey())));
    }

    void restoreWorkstation(ServerLevel level,StaffNpc npc) {
        UUID id=npc.getUUID();
        if (workstations.containsKey(id)) return;
        String job=cabinetJobs.get(id);
        if (!SpecialistStation.isSpecialist(job)) return;
        var origin=npc.blockPosition();
        BlockPos nearest=null;
        for(var pos:BlockPos.betweenClosed(origin.offset(-RADIUS,-RADIUS,-RADIUS),origin.offset(RADIUS,RADIUS,RADIUS))){
            double distance=origin.distSqr(pos);
            if(distance>RADIUS*RADIUS || (nearest!=null && distance>=origin.distSqr(nearest)) || !level.hasChunkAt(pos)) continue;
            if(level.getBlockState(pos).getBlock() instanceof SpecialistStation.Block block && block.matches(job)) nearest=pos.immutable();
        }
        if(nearest!=null){
            workstations.put(id,new Station(level.dimension().location().toString(),nearest));
            setDirty();
            SpecialistStation.refresh(level,nearest);
        }
    }

    boolean occupied(ServerLevel level, BlockPos pos) {
        return occupants.containsKey(new Station(level.dimension().location().toString(),pos));
    }

    void release(ServerLevel level, UUID npc) {
        Station work=workstations.remove(npc);
        if(work!=null){
            setDirty();
            for(var world:level.getServer().getAllLevels())
                if(world.dimension().location().toString().equals(work.dimension()) && world.hasChunkAt(work.position()))
                    SpecialistStation.refresh(world,work.position());
        }
        var cabinetIterator = cabinets.entrySet().iterator();
        while (cabinetIterator.hasNext()) {
            var entry = cabinetIterator.next();
            if (!entry.getValue().equals(npc)) continue;
            var station = entry.getKey();
            cabinetIterator.remove();
            cabinetJobs.remove(npc);
            cabinetNames.remove(npc);
            setDirty();
            for (var world : level.getServer().getAllLevels()) {
                if (world.dimension().location().toString().equals(station.dimension()) && world.hasChunkAt(station.position()))
                    refreshCabinet(world,station.position());
            }
            break;
        }
        var iterator = occupants.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!entry.getValue().equals(npc)) continue;
            var station = entry.getKey();
            iterator.remove();
            setDirty();
            for (var world : level.getServer().getAllLevels()) {
                if (world.dimension().location().toString().equals(station.dimension()) && world.hasChunkAt(station.position()))
                    StaffComputerBlock.refresh(world, station.position(), false);
            }
            return;
        }
    }

    static StaffComputers load(CompoundTag data, HolderLookup.Provider registries) {
        var result = new StaffComputers();
        readClaims(data,"stations",result.occupants);
        readClaims(data,"cabinets",result.cabinets);
        for (var tag : data.getList("cabinets",Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) tag;
            if(row.hasUUID("npc") && row.contains("workplace",Tag.TAG_LONG))
                result.workstations.put(row.getUUID("npc"),new Station(row.getString("dimension"),BlockPos.of(row.getLong("workplace"))));
            if (row.hasUUID("npc") && row.contains("name",Tag.TAG_STRING))
                result.cabinetNames.put(row.getUUID("npc"),row.getString("name"));
            if (row.hasUUID("npc") && row.contains("profession",Tag.TAG_STRING))
                result.cabinetJobs.put(row.getUUID("npc"),row.getString("profession"));
        }
        return result;
    }

    private static void readClaims(CompoundTag data,String key,Map<Station,UUID> claims) {
        for (var tag : data.getList(key, Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) tag;
            if (row.hasUUID("npc")) claims.put(new Station(row.getString("dimension"),
                    BlockPos.of(row.getLong("position"))), row.getUUID("npc"));
        }
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider registries) {
        data.put("stations",writeClaims(occupants));
        var rows = writeClaims(cabinets);
        for (var tag : rows) {
            var row = (CompoundTag) tag;
            Station work=workstations.get(row.getUUID("npc"));
            if(work!=null)row.putLong("workplace",work.position().asLong());
            String name = cabinetName(row.getUUID("npc"));
            if (!name.isEmpty()) row.putString("name",name);
            String job = cabinetJobs.get(row.getUUID("npc"));
            if (job != null) row.putString("profession",job);
        }
        data.put("cabinets",rows);
        return data;
    }

    private static ListTag writeClaims(Map<Station,UUID> claims) {
        var list = new ListTag();
        claims.forEach((station, npc) -> {
            var row = new CompoundTag();
            row.putString("dimension", station.dimension());
            row.putLong("position", station.position().asLong());
            row.putUUID("npc", npc);
            list.add(row);
        });
        return list;
    }
}
