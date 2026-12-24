package com.example.examplemod.economy;

import com.example.examplemod.cargo.center.OwnerRef;
import net.minecraft.nbt.*;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import java.nio.file.*;
import java.util.*;

/** Real native storage: preserve supported production ledgers and reject future data without replacement. */
public final class EconomyCompatibilityCheck {
    private static int checks;
    private static void require(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        var config=BankCheck.class.getDeclaredMethod("config");config.setAccessible(true);config.invoke(null);
        net.minecraft.SharedConstants.tryDetectVersion();
        com.example.examplemod.diplomacy.DiplomacyCheck.run();
        UUID buyer=UUID.randomUUID(),seller=UUID.randomUUID(),order=UUID.randomUUID();
        var economy=new EconomyManager();economy.adminSetWallet(buyer,1000);
        economy.cargo().reserve(order,com.example.examplemod.cargo.center.OwnerRef.player(buyer),
                com.example.examplemod.cargo.center.OwnerRef.player(seller),order,null,10,120,List.of());
        var production=economy.save(new CompoundTag(),null);production.putInt("FormatVersion",15);
        production.getCompound("CargoCommerce").putInt("Version",1);
        var opaque=new CompoundTag();opaque.putString("RetiredLedger","retain verbatim");production.put("Commerce",opaque.copy());production.put("FreightLogistics",opaque.copy());
        var dir=Files.createTempDirectory(Path.of("").toAbsolutePath(),"economy-compat-");
        try{
            var file=dir.resolve("createcityexpansioncore_economy.dat");write(file,production);
            var loaded=EconomyManager.fromStorage(new DimensionDataStorage(dir.toFile(),null,null),() -> file);
            require(loaded.wallet(buyer)==880&&loaded.cargo().order(order).orElseThrow().total()==120,"production v15 wallets and real Cargo escrow retained");
            var migrated=loaded.save(new CompoundTag(),null);
            require(migrated.getInt("FormatVersion")==17&&migrated.getCompound("CargoCommerce").getInt("Version")==3,"metadata matches current persisted versions");
            require(migrated.getCompound("Commerce").equals(opaque)&&migrated.getCompound("FreightLogistics").equals(opaque),"retired production tags remain opaque and untouched");
            UUID state = UUID.randomUUID(), first = UUID.randomUUID(), second = UUID.randomUUID(), receipt = UUID.randomUUID();
            var funds = loaded.states();
            require(funds.balance(state) == 0 && loaded.adminSetTreasury(first, 500), "legacy save starts without state funds");
            require(funds.transfer(receipt, state, first, 350, true) && loaded.treasury(first) == 150
                    && funds.balance(state) == 350, "city contribution moves actual CR");
            require(!funds.transfer(receipt, state, first, 1, true)
                    && !funds.transfer(UUID.randomUUID(), state, first, 151, true)
                    && !funds.transfer(UUID.randomUUID(), state, second, 351, false)
                    && !funds.transfer(UUID.randomUUID(), state, second, -1, false), "invalid transfers have no side effects");
            require(funds.transfer(UUID.randomUUID(), state, second, 100, false)
                    && funds.history(state).getFirst().amount() == -100, "state allocation has signed receipt");
            write(file, loaded.save(new CompoundTag(), null));
            var restored = EconomyManager.fromStorage(new DimensionDataStorage(dir.toFile(),null,null), () -> file);
            require(restored.treasury(first)==150 && restored.treasury(second)==100 && restored.states().balance(state)==250
                    && !restored.states().transfer(receipt,state,first,1,true)
                    && restored.states().history(state).size()==2,"both accounts and replay guard survive disk round trip");
            verifyLedgerCopies(file);
            verifyWarDebt(file);
            var previous=production.copy();previous.putInt("FormatVersion",16);previous.getCompound("CargoCommerce").putInt("Version",2);previous.remove("Companies");previous.remove("CompanyAccounts");previous.remove("RoadTolls");previous.remove("MasterCityTrade");write(file,previous);
            var v16=EconomyManager.fromStorage(new DimensionDataStorage(dir.toFile(),null,null),() -> file);require(v16.wallet(buyer)==880&&v16.cargo().order(order).orElseThrow().total()==120&&v16.companies().all().isEmpty(),"previous v16 world keeps wallets, escrow and empty additive books");
            var future=production.copy();future.putInt("FormatVersion",18);future.putString("UnknownMoney","preserve");write(file,future);
            var storage=new DimensionDataStorage(dir.toFile(),null,null);boolean rejected=false;
            try{EconomyManager.fromStorage(storage,() -> file);}catch(IllegalStateException expected){rejected=true;}
            require(rejected,"native storage rejects future financial data outside its catch-and-replace loader");
            var retained=storage.get(new SavedData.Factory<EconomyManager>(EconomyManager::new,(tag,registries)->{throw new AssertionError("must use retained native cache");}),"createcityexpansioncore_economy");
            require(retained!=null&&retained.save(new CompoundTag(),null).equals(future),"cache retains all original future financial NBT");
            var rejectedSnapshot = retained.diskSnapshot(null).get();
            require(rejectedSnapshot.equals(future), "future-format disk snapshot is untouched");
            rejectedSnapshot.getCompound("RoadTolls").remove("Version");
            require(retained.diskSnapshot(null).get().equals(future), "future-format snapshots are independent");
            Files.delete(file);retained.setDirty();storage.save();net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            require(NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap()).getCompound("data").equals(future),"forced native write cannot downgrade rejected data");
            rejected=false;try{EconomyManager.fromStorage(storage,() -> file);}catch(IllegalStateException expected){rejected=true;}
            require(rejected,"cached rejected registry remains inaccessible");
            var metadata=com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(Objects.requireNonNull(EconomyCompatibilityCheck.class.getResourceAsStream("/META-INF/ccec-save-formats.json")),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            var formats=metadata.getAsJsonObject("savedData").getAsJsonObject("createcityexpansioncore_economy");
            var enabled = migrated.copy();
            var cargo = enabled.getCompound("CargoCommerce");
            cargo.putInt("Version",4);
            cargo.put("PartialPayouts",new ListTag());
            write(file,enabled);
            var latest = EconomyManager.fromStorage(new DimensionDataStorage(dir.toFile(),null,null),() -> file);
            require(formats.getAsJsonObject("FormatVersion").get("max").getAsInt()==migrated.getInt("FormatVersion")
                    && formats.getAsJsonObject("CargoCommerce.Version").get("max").getAsInt()==latest.cargo().save().getInt("Version"),
                    "Release compatibility metadata matches the maximum supported ledger version");
            Files.write(file,new byte[]{1,2,3});
            var damaged = new DimensionDataStorage(dir.toFile(),null,null);
            rejected = false;
            try { EconomyManager.fromStorage(damaged,() -> file); } catch (IllegalStateException expected) { rejected=true; }
            damaged.save();
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            require(rejected && Arrays.equals(Files.readAllBytes(file),new byte[]{1,2,3}),"Unreadable file cannot be replaced with an empty ledger");
        }finally{
            net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
            if(!dir.toRealPath().startsWith(Path.of("").toRealPath()))throw new AssertionError("unsafe fixture cleanup");
            try(var paths=Files.walk(dir)){for(var path:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(path);}
        }
        System.out.println("PASS: "+checks+" native Economy compatibility checks");
    }

    private static EconomyManager restart(Path file, EconomyManager economy) throws Exception {
        write(file, economy.save(new CompoundTag(), null));
        return EconomyManager.fromStorage(new DimensionDataStorage(file.getParent().toFile(), null, null), () -> file);
    }

    private static void verifyLedgerCopies(Path file) throws Exception {
        UUID payer = UUID.randomUUID(), trip = UUID.randomUUID();
        var seed = new EconomyManager();
        seed.setMasterCity(UUID.randomUUID());
        require(seed.adminSetWallet(payer, 1_000), "fund active road trip");
        var plan = new CompoundTag();
        plan.putIntArray("Waypoints", new int[]{5, 6, 7});
        seed.roadTolls().reserveTrip(trip, OwnerRef.player(payer), 150, plan);
        var source = seed.save(new CompoundTag(), null);
        var opaque = new CompoundTag();
        opaque.putIntArray("Legacy", new int[]{11, 12});
        source.put("ExtraLedger", opaque);
        source.putByteArray("OpaqueBytes", new byte[]{1, 2, 3});
        var original = source.copy();
        var load = EconomyManager.class.getDeclaredMethod("load", CompoundTag.class, net.minecraft.core.HolderLookup.Provider.class);
        load.setAccessible(true);
        var economy = (EconomyManager) load.invoke(null, source, null);
        require(source.equals(original), "loading does not consume caller-owned NBT");
        var field = EconomyManager.class.getDeclaredField("retainedData");
        field.setAccessible(true);
        require(((CompoundTag)field.get(economy)).getAllKeys().equals(Set.of("ExtraLedger", "OpaqueBytes")),
                "known books and trip geometry are not retained twice");
        opaque.getIntArray("Legacy")[0] = 0;
        source.getByteArray("OpaqueBytes")[1] = 0;
        source.getCompound("RoadTolls").getList("Trips", Tag.TAG_COMPOUND).getCompound(0)
                .getCompound("Plan").getIntArray("Waypoints")[0] = 0;
        var snapshot = economy.diskSnapshot(null);
        var saved = economy.save(new CompoundTag(), null);
        require(saved.equals(original), "active reserves and opaque tags are isolated from the input");
        saved.getCompound("ExtraLedger").getIntArray("Legacy")[0] = 0;
        saved.getByteArray("OpaqueBytes")[0] = 0;
        saved.getCompound("RoadTolls").getList("Trips", Tag.TAG_COMPOUND).getCompound(0).putLong("Remaining", 0);
        require(economy.save(new CompoundTag(), null).equals(original), "returned NBT is independent of later saves");
        economy.roadTolls().phase(trip, "RETURN");
        require(economy.roadTolls().finishTrip(trip) && economy.wallet(payer) == 1_000, "refund trip after snapshot");
        economy.setMasterCity(null);
        var queued = snapshot.get();
        require(queued.equals(original), "queued disk snapshot preserves the pre-refund wallet, active trip and master city");
        queued.getCompound("ExtraLedger").getIntArray("Legacy")[0] = 0;
        var restored = restart(file, economy);
        var current = restored.save(new CompoundTag(), null);
        require(!current.contains("MasterCity") && current.getCompound("ExtraLedger").equals(original.getCompound("ExtraLedger"))
                && current.get("OpaqueBytes").equals(original.get("OpaqueBytes")), "unknown data remains intact after restart and master city removal");
        require(restored.roadTolls().trip(trip).orElseThrow().getBoolean("Closed")
                && restored.roadTolls().finishTrip(trip) && restored.wallet(payer) == 1_000,
                "reloading the closed trip cannot restore stale funds or refund twice");
    }

    private static void verifyWarDebt(Path file) throws Exception {
        var economy = new EconomyManager();
        UUID payer = UUID.randomUUID(), supplier = UUID.randomUUID(), loser = UUID.randomUUID();
        UUID winner = UUID.randomUUID(), third = UUID.randomUUID(), war = UUID.randomUUID(), next = UUID.randomUUID();
        UUID first = new UUID(0, 1), second = new UUID(0, 2);
        var cities = Map.of(first, 2_000L, second, 1_000L);
        var funds = economy.states();
        require(economy.adminSetTreasury(payer, 15_000) && economy.adminSetTreasury(supplier, 4_200)
                && funds.transfer(UUID.randomUUID(), loser, payer, 9_000, true)
                && funds.transfer(UUID.randomUUID(), third, supplier, 4_200, true), "seed state treasuries");
        funds.settleWar(war, loser, winner, 2_000, 10_000, cities);
        require(funds.warProcessed(war) && funds.warDebt(war) == 6_000 && funds.debt(loser) == 6_000
                && funds.balance(loser) == 0 && funds.balance(winner) == 9_000
                && economy.treasury(first) == 0 && economy.treasury(second) == 0
                && funds.hasWarObligations(loser) && funds.hasWarObligations(winner),
                "partial award takes priority, both states retain their obligations");
        economy = restart(file, economy);
        funds = economy.states();
        funds.settleWar(war, loser, winner, 2_000, 10_000, cities);
        require(funds.debt(loser) == 6_000 && funds.balance(winner) == 9_000, "outbox replay cannot duplicate a debt");
        funds.settleWar(next, third, loser, 4_200, 0, Map.of());
        require(funds.balance(third) == 0 && funds.balance(loser) == 0 && funds.balance(winner) == 12_000
                && economy.treasury(first) == 1_200 && economy.treasury(second) == 0 && funds.warDebt(war) == 1_800
                && funds.warDebt(next) == 0 && !funds.hasWarObligations(winner) && funds.hasWarObligations(loser),
                "later victory pays previous award and starts restoring cities in stable order");
        economy = restart(file, economy);
        funds = economy.states();
        require(funds.transfer(UUID.randomUUID(), loser, payer, 2_000, true) && funds.balance(loser) == 200
                && funds.warDebt(war) == 0 && !funds.hasWarObligations(loser) && economy.treasury(payer) == 4_000
                && economy.treasury(first) == 2_000 && economy.treasury(second) == 1_000,
                "contribution repays exact remaining restoration and retains surplus");
        economy = restart(file, economy);
        funds = economy.states();
        funds.settleWar(war, loser, winner, 2_000, 10_000, cities);
        require(funds.warProcessed(war) && funds.warProcessed(next) && funds.balance(loser) == 200
                && funds.balance(winner) == 12_000 && funds.debt(loser) == 0, "paid war receipts survive restart");
        var invalid = UUID.randomUUID();
        boolean rejected = false;
        try { funds.settleWar(invalid, loser, winner, Long.MAX_VALUE, 0, cities); }
        catch (ArithmeticException expected) { rejected = true; }
        require(rejected && !funds.warProcessed(invalid) && funds.balance(loser) == 200 && funds.balance(winner) == 12_000,
                "overflow rejected before posting the first leg");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        funds.settleWar(UUID.randomUUID(), a, b, 1_000_000_000, 0, Map.of());
        funds.settleWar(UUID.randomUUID(), b, c, 1_000_000_000, 0, Map.of());
        funds.settleWar(UUID.randomUUID(), c, a, 1_000_000_000, 0, Map.of());
        require(funds.debt(a) == 1_000_000_000 && funds.transfer(UUID.randomUUID(), a, payer, 1, true)
                && funds.debt(a) == 0 && funds.debt(b) == 0 && funds.debt(c) == 0
                && funds.balance(a) == 1 && funds.balance(b) == 0 && funds.balance(c) == 0
                && economy.treasury(payer) == 3_999, "one CR closes a funded cycle without duplication or recursive payments");
        var corrupt = economy.save(new CompoundTag(), null);
        var log = corrupt.getCompound("StateTreasuries").getList("Wars", Tag.TAG_COMPOUND);
        log.add(log.getCompound(0).copy());
        write(file, corrupt);
        rejected = false;
        try { EconomyManager.fromStorage(new DimensionDataStorage(file.getParent().toFile(), null, null), () -> file); }
        catch (IllegalStateException expected) { rejected = true; }
        require(rejected, "reject duplicate financial receipts instead of clearing a paid war");
    }

    private static void write(Path file,CompoundTag data)throws Exception{var root=new CompoundTag();root.put("data",data.copy());NbtUtils.addCurrentDataVersion(root);NbtIo.writeCompressed(root,file);}
}
