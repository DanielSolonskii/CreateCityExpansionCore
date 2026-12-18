package com.example.examplemod.cargo.center;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/** Financial and custody regression scenarios; real native packing still requires a game launcher. */
public final class MasterCityTradeCheck {
    private static int checks;
    private static void require(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
    private static void rejects(Runnable action,String message){boolean rejected=false;try{action.run();}catch(IllegalArgumentException expected){rejected=true;}require(rejected,message);}
    private static final MasterCityTradeBook.Accounts ACCOUNTS=new MasterCityTradeBook.Accounts(){public long maximum(){return 1_000_000;}public void dirty(){}};
    private static final class CatalogAccounts implements CargoCommerceBook.Accounts {
        final Map<OwnerRef,Long> balances=new HashMap<>();
        public long balance(OwnerRef owner){return balances.getOrDefault(owner,0L);}
        public boolean debit(OwnerRef owner,long amount){if(amount<0||amount>balance(owner))return false;balances.put(owner,balance(owner)-amount);return true;}
        public boolean canCredit(OwnerRef owner,long amount){return amount>=0&&balance(owner)<=Long.MAX_VALUE-amount;}
        public void credit(OwnerRef owner,long amount){if(!canCredit(owner,amount))throw new ArithmeticException();balances.put(owner,balance(owner)+amount);}
        public long maximum(){return 1_000_000;}public void dirty(){}
    }
    private static CompoundTag item(String id){var tag=new CompoundTag();tag.putString("id",id);return tag;}
    private static MasterCityTradeBook fixture(MasterCityTradeBook.Direction mode){var b=new MasterCityTradeBook(ACCOUNTS);b.time(1_000_000,100);b.bind(new MasterCityTradeBook.Binding(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),new CargoInfrastructure.Location(ResourceLocation.parse("minecraft:overworld"),BlockPos.ZERO),UUID.randomUUID()),null);b.configureBudget(1000,null);b.policy(new MasterCityTradeBook.Policy(UUID.randomUUID(),"Iron",item("minecraft:iron_ingot"),mode,100,200,50,100,5,10,50,false),null);b.enabled(true,null);return b;}
    private static MasterCityTradeBook restore(MasterCityTradeBook book){var restored=new MasterCityTradeBook(ACCOUNTS);restored.load(book.save());return restored;}
    private static void searchableAfterHistory() {
        var accounts = new CatalogAccounts();
        var commerce = new CargoCommerceBook(accounts);
        var master = fixture(MasterCityTradeBook.Direction.EXPORT);
        master.configureBudget(100_000, null);
        UUID policy = master.policies().getFirst().id(), warehouse = UUID.randomUUID();
        var seller = OwnerRef.player(UUID.randomUUID());
        var iron = item("minecraft:iron_ingot");
        for (int i = 0; i < 512; i++) {
            UUID old = UUID.randomUUID();
            commerce.publish(old, seller.id(), seller, warehouse, iron, "Iron", 1, 3);
            commerce.close(old);
            master.createContract(old, policy, 1, "Iron", 2_000_000, null);
            master.closeContract(old, i % 2 == 0, null);
        }
        UUID current = UUID.randomUUID();
        var offer = commerce.publish(current, seller.id(), seller, warehouse, iron, "Iron", 1, 3);
        var contract = master.createContract(current, policy, 1, "Iron", 2_000_000, null);
        require(commerce.mapCandidates(512).equals(List.of(offer)), "closed offers do not consume the atlas scan budget");
        require(master.mapCandidates(512).equals(List.of(contract)), "closed and expired contracts do not consume the atlas scan budget");
        var restored = new CargoCommerceBook(accounts);
        restored.load(commerce.save());
        require(restored.mapCandidates(1).equals(List.of(offer)) && restore(master).mapCandidates(1).equals(List.of(contract)),
                "both live catalogs are rebuilt from saved history on restart");
        var payer = OwnerRef.player(UUID.randomUUID());
        accounts.balances.put(payer, 30L);
        UUID order = UUID.randomUUID();
        restored.reserve(order, payer, seller, order, current, 1, 3, List.of());
        require(restored.mapCandidates(512).isEmpty(), "fully reserved offer leaves the atlas index");
        require(restored.refundUnattempted(order) && restored.mapCandidates(512).equals(List.of(offer)), "refund restores available terms");
        require(restored.close(current) && restored.mapCandidates(512).isEmpty() && restored.reopen(current)
                && restored.mapCandidates(512).equals(List.of(offer)), "recovery republishes the same offer exactly once");
    }

    private static void supplyPicker() {
        var binding = fixture(MasterCityTradeBook.Direction.EXPORT).binding();
        var city = new OwnerRef(OwnerRef.Kind.CITY, binding.city());
        var personal = OwnerRef.player(UUID.randomUUID());
        UUID warehouse = UUID.randomUUID();
        require(!MasterCitySupplyPlan.external(binding, binding.warehouse(), personal),
                "reassigned destination is never a source");
        require(!MasterCitySupplyPlan.external(binding, warehouse, city),
                "another city-owned warehouse cannot sell to the city's own contract");
        require(MasterCitySupplyPlan.external(binding, warehouse, personal),
                "a resident's own warehouse remains an independent seller");
        require(MasterCitySupplyPlan.external(binding, warehouse, new OwnerRef(OwnerRef.Kind.CITY, UUID.randomUUID())),
                "a neighbouring city can supply a contract");
        require(MasterCitySupplyPlan.limit(50, 60, 35, 18, 200, 1) == 7,
                "inbound stock occupies destination space");
        require(MasterCitySupplyPlan.limit(50, 100, 0, 0, 18, 5) == 3,
                "the contract cannot offer more units than its remaining budget covers");
        require(MasterCitySupplyPlan.limit(50, 100, Integer.MAX_VALUE, Integer.MAX_VALUE, 1000, 3) == 0,
                "large stock and inbound cannot overflow into a positive capacity");
        require(MasterCitySupplyPlan.limit(7, 100, 3, 5, 1000, 1) == 7,
                "remaining volume caps the recommended quantity");
        require(MasterCitySupplyPlan.limit(9000, 10000, 3, 5, Long.MAX_VALUE, 1) == 4096,
                "the suggested quantity fits a single request");
        var row = new CompoundTag();
        var choices = new CompoundTag();
        var forms = new net.minecraft.nbt.ListTag();
        var sources = List.of(
                new MasterCitySupplyPlan.Source(UUID.randomUUID(), "B", OwnerRef.Kind.COMPANY, "Company", 32),
                new MasterCitySupplyPlan.Source(UUID.randomUUID(), "A", OwnerRef.Kind.PLAYER, "Private", 3),
                new MasterCitySupplyPlan.Source(warehouse, "C", OwnerRef.Kind.PLAYER, "Private", 8));
        MasterCitySupplyPlan.configure(sources, row, choices, forms);
        var options = choices.getList("Warehouses", 10);
        require(options.size() == 3 && options.getCompound(0).getString("Value").equals(warehouse.toString())
                        && options.getCompound(2).getString("AccountKind").equals("COMPANY"),
                "personal source first even if the company can ship more");
        require(row.getString("Source").equals(warehouse.toString()) && row.getInt("Quantity") == 8,
                "card and form share the source and actual available amount");
        var form = forms.getCompound(0);
        var fields = form.getList("Fields", 10);
        require(forms.size() == 1 && form.getString("Action").equals("CONTRACT_SUPPLY") && form.getBoolean("Selected"),
                "supply requires one selected contract");
        require(fields.size() == 2 && fields.getCompound(0).getString("Default").equals(warehouse.toString())
                        && fields.getCompound(1).getString("Default").equals("8")
                        && fields.getCompound(1).getLong("Max") == 32,
                "one-step form defaults are valid and do not restrict choosing a larger source");
        var blocked = MasterCityTradeService.blockedSupplyQuote("master_stock_limit");
        require(blocked.getBoolean("ExternalPayer") && !blocked.hasUUID("Token"),
                "a blocked calculation cannot charge a player or authorize checkout");
        var checks = blocked.getList("Checks", 10);
        require(checks.size() == 1 && checks.getCompound(0).getString("Code").equals("receiver")
                        && checks.getCompound(0).getString("Detail").equals("master_stock_limit"),
                "destination capacity generates one specific cause, no spurious warnings");
    }

    private static MasterCityTradeBook.Policy variable(UUID id, String item, int sensitivity,
                                                       long bid, long ask, long freight) {
        return new MasterCityTradeBook.Policy(id, "Iron", item(item), MasterCityTradeBook.Direction.BOTH,
                100, 200, 50, 100, bid, ask, freight, false, "City", 60_000, 3_600_000, sensitivity);
    }

    private static void marketRates() {
        var book = fixture(MasterCityTradeBook.Direction.BOTH);
        var original = book.policies().getFirst();
        UUID id = original.id();
        UUID stall = UUID.randomUUID();
        book.storefront(stall, null);
        var fixed = book.measure(original, 0, 0, 0, 0);
        require(fixed.bid() == 5 && fixed.ask() == 10, "legacy constructor keeps fixed rates");
        var old = book.save();
        var oldPolicy = old.getList("Policies", 10).getCompound(0);
        oldPolicy.remove("History");
        oldPolicy.remove("Sensitivity");
        old.remove("Storefront");
        var legacy = new MasterCityTradeBook(ACCOUNTS);
        legacy.load(old);
        require(legacy.policy(id).orElseThrow().sensitivity() == 0 && legacy.history(id).isEmpty()
                && legacy.storefront() == null, "pre-market saves need no migration or invented history");
        rejects(() -> variable(id, "minecraft:iron_ingot", -1, 100, 200, 20), "negative sensitivity rejected");
        rejects(() -> variable(id, "minecraft:iron_ingot", 51, 100, 200, 20), "sensitivity cap enforced");
        var p = variable(id, "minecraft:iron_ingot", 20, 100, 200, 20);
        book.policy(p, null);
        var scarce = book.measure(p, 0, 0, 0, 0);
        require(scarce.bid() == 120 && scarce.ask() == 240 && scarce.demand() == 100, "empty warehouse lifts prices");
        var contract = book.createContract(UUID.randomUUID(), id, 4, "City", 5_000_000, null);
        require(contract.price() == 120 && contract.budget() == 500, "only new orders use new bid and freight");
        var partial = book.measure(p, 10, 20, 80, 0);
        require(partial.bid() == 106 && partial.ask() == 212 && partial.demand() == 70,
                "inbound reduces actual demand, local listings affect price at half weight");
        require(book.history(id).size() == 1, "operator refreshes in the same minute replace the latest point");
        var excess = book.measure(p, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, 0);
        require(excess.bid() == 80 && excess.ask() == 160 && excess.demand() == 0, "excess stock bounded without wrapping");
        var narrow = variable(id, "minecraft:iron_ingot", 50, 100, 101, 0);
        var high = MasterCityRates.quote(narrow, 1, 0, 0, 0, 1000, 0);
        var low = MasterCityRates.quote(narrow, 2, 200, 0, 200, 1000, 0);
        require(high.bid() < low.ask(), "even opposite ends of two price cycles keep a positive spread");
        require(MasterCityRates.quote(p, 1, 0, 0, 0, 1000, 113).bid() == 112,
                "a previously issued cheaper city sale caps new bids");
        var next = variable(id, "minecraft:iron_ingot", 10, 90, 190, 0);
        book.policy(next, null);
        require(book.open(id).orElseThrow().price() == 120 && MasterCityTradeBook.freightLimit(contract) == 20,
                "open contract keeps original bid and freight cap after edits");
        rejects(() -> book.policy(variable(id, "minecraft:coal", 20, 90, 190, 0), null),
                "cannot substitute an item for an existing obligation");
        for (int i = 1; i <= 56; i++) {
            book.time(1_000_000 + i * 60_000L, 100);
            book.measure(next, i, 1, i / 2, 0);
        }
        var restored = restore(book);
        require(restored.history(id).size() == 48 && restored.history(id).getFirst().stock() == 9
                        && restored.history(id).equals(book.history(id)) && restored.storefront().equals(stall),
                "packed history retains exactly the most recent 48 measurements and the physical storefront");
        restored.closeContract(contract.id(), false, null);
        UUID batch = UUID.randomUUID();
        long sampled = restored.market(id).orElseThrow().ask();
        restored.beginImport(batch, id, 3, null);
        restored.measure(next, 199, 0, 0, 0);
        require(restore(restored).importPrice(batch) == sampled, "an import keeps its original ask through restart");
        var legacyIntent = restored.save();
        legacyIntent.getList("Imports", 10).getCompound(0).remove("Ask");
        legacy.load(legacyIntent);
        require(legacy.importPrice(batch) == next.sellPrice(), "old unresolved imports keep their previous fixed price");
        book.storefront(null, null);
        require(restore(book).storefront() == null, "explicitly removing the storefront survives restart");
        book.closeContract(contract.id(), false, null);
        book.storefront(stall, null);
        var initial = book.binding();
        book.bind(new MasterCityTradeBook.Binding(UUID.randomUUID(), initial.point(), initial.warehouse(),
                initial.buffer(), initial.bufferInstance()), null);
        require(book.storefront() == null && book.history(id).isEmpty(), "new city cannot inherit a store or graph");
        rejects(() -> MasterCityRates.decode(new long[241], 10), "corrupt or oversized data rejected");
    }

    private static void marketLoad() {
        var book = fixture(MasterCityTradeBook.Direction.EXPORT);
        var commerce = new CargoCommerceBook(new CatalogAccounts());
        var seller = OwnerRef.player(UUID.randomUUID());
        var store = UUID.randomUUID();
        for (int i = 1; i < 128; i++) {
            book.policy(variable(UUID.randomUUID(), "test:commodity_" + i, 20, 100, 200, 20), null);
        }
        var products = book.policies();
        for (int i = 0; i < 8192; i++) {
            var policy = products.get(i % products.size());
            UUID offer = UUID.randomUUID();
            commerce.publish(offer, seller.id(), seller, store, policy.item(), policy.name(), 10, 5);
            if (i < 4096) commerce.close(offer);
        }
        long start = System.nanoTime();
        var sweep = new MasterCityPriceRound(book, commerce, null);
        require(sweep.todo.size() == 128 && new HashSet<>(sweep.todo).size() == 128,
                "all commodities enter the sweep exactly once");
        int seen = 0;
        for (var p : products) seen += sweep.matches(p).size();
        require(seen == 4096, "closed listings excluded and every live listing assigned exactly once");
        long grouped = System.nanoTime();
        for (int pass = 0; pass < 60; pass++) {
            book.time(book.now() + 60_000, 100);
            for (var product : products) book.measure(product, pass, 3, 10, 0);
        }
        long measured = System.nanoTime();
        var restored = restore(book);
        require(restored.policies().stream().allMatch(p -> restored.history(p.id()).size() == 48),
                "every policy retains a bounded series under full load");
        long finished = System.nanoTime();
        UUID policy = products.getFirst().id();
        var offers = commerce.mapCandidates(6).stream()
                .map(o -> new MasterCityPriceRound.Seller(o, null, o.remaining())).toList();
        var offsets = new HashMap<UUID, Integer>();
        require(MasterCityTradeService.candidates(offers, 5, policy, offsets).equals(offers.subList(0, 2)),
                "at most two routes probed for the first supply window");
        require(MasterCityTradeService.candidates(offers, 5, policy, offsets).equals(offers.subList(2, 4))
                && MasterCityTradeService.candidates(offers, 5, policy, offsets).equals(offers.subList(4, 6))
                && offsets.isEmpty(), "unreachable first listings cannot starve the rest of the market");
        require(MasterCityTradeService.candidates(offers, 4, policy, offsets).isEmpty(),
                "the route probe does not run on overpriced listings");
        System.out.printf(Locale.ROOT, "Market CPU check: group 4096 live of 8192 offers %.2f ms, 7680 samples %.2f ms, save/load %.2f ms%n",
                (grouped-start)/1E6, (measured-grouped)/1E6, (finished-measured)/1E6);
    }

    private static void partialFunding() throws Exception {
        var book = fixture(MasterCityTradeBook.Direction.EXPORT);
        var p = book.policies().getFirst();
        long now = book.now();
        var c = book.createContract(UUID.randomUUID(),p.id(),50,"Partial",now+60_000,null);
        var first = book.beginSupply(UUID.randomUUID(),c.id(),UUID.randomUUID(),10,now);
        try (var funding=book.funding(first.id())) {
            require(book.debit(50) && book.contractAvailable(c)==200, "a partial debit still holds the full preparation cap");
            require(book.debit(50), "first shipment may use the whole transport reserve");
        }
        book.dispatched(first.id());
        var restored=restore(book);
        require(restored.shipmentLimit(c,40,10)==50,"second shipment preserves CR for 30 unclaimed goods");
        var second=restored.beginSupply(UUID.randomUUID(),c.id(),UUID.randomUUID(),10,now);
        try (var funding=restored.funding(second.id())) {
            require(!restored.debit(51) && restored.debit(50),"carrier cannot spend reserved unit prices");
        }
        restored.dispatched(second.id());
        require(restored.contractRemaining(c)==30 && restored.contractAvailable(c)==150, "all advertised units still funded");
        rejects(()->restored.beginSupply(UUID.randomUUID(),c.id(),UUID.randomUUID(),1,c.expires()),
                "expiry instant is exclusive, matching the public quote");
        restored.credit(30);
        restored.resolved(first.id(),10,30,false);
        require(restored.shipmentLimit(c,30,10)==80, "released tolls restore only the unused freight reserve");
        restored.time(c.expires(),book.period());
        rejects(()->restored.beginSupply(UUID.randomUUID(),c.id(),UUID.randomUUID(),1,now),
                "a stale caller timestamp cannot revive a contract");
    }

    private static void importPublication() {
        var book=fixture(MasterCityTradeBook.Direction.IMPORT);
        var policy=book.policies().getFirst();
        var id=UUID.randomUUID();
        var principal=UUID.randomUUID();
        var commerce=new CargoCommerceBook(new CatalogAccounts());
        book.beginImport(id,policy.id(),8,null);
        book.importApplied(id);
        rejects(()->MasterCityTradeService.listImport(book,commerce,id,principal,null,7,k->true),"insufficient stock cannot publish an import");
        rejects(()->MasterCityTradeService.listImport(book,commerce,id,principal,null,8,k->false),"owner assignment failure defers the listing");
        require(commerce.offers().isEmpty() && book.importBatch(id).orElseThrow().state()==MasterCityTradeBook.ImportState.APPLIED,
                "failed owner registration leaves no unbacked listing or phantom confirmation");
        var pending=restore(book);
        MasterCityTradeService.listImport(pending,commerce,id,principal,null,8,k->true);
        var offer=commerce.offers().getFirst();
        require(pending.isImportOffer(offer.id()) && offer.remaining()==8 && offer.unitPrice()==policy.sellPrice()
                && pending.quotaUsed(policy.id())==8 && pending.createdUnits()==8,"retry publishes the original batch at its agreed price exactly once");
        commerce.close(offer.id());
        MasterCityTradeService.listImport(pending,commerce,id,principal,null,8,k->true);
        require(commerce.offers().size()==1 && !commerce.offer(offer.id()).orElseThrow().active(),"repeated confirmation never reopens a retired listing");
    }

    public static void main(String[] args)throws Exception{
        importPublication();
        partialFunding();
        require(MasterCityTradeService.routeFits(10,4,4,14),"a feasible local route can postpone backup imports");
        require(!MasterCityTradeService.routeFits(10,5,4,15),"a route above the freight cap cannot block backup imports");
        require(!MasterCityTradeService.routeFits(10,4,5,13),"a route exceeding remaining CR cannot block backup imports");
        require(!MasterCityTradeService.routeFits(Long.MAX_VALUE,1,1,Long.MAX_VALUE),"comparison does not overflow on malformed costs");
        marketRates();
        marketLoad();
        supplyPicker();
        searchableAfterHistory();
        var b=fixture(MasterCityTradeBook.Direction.EXPORT);var p=b.policies().getFirst();UUID cId=UUID.randomUUID();var c=b.createContract(cId,p.id(),50,"Foreign demand",2_000_000,null);
        require(p.demand(100,0,0)==0,"retained export goods cover city target and cannot trigger endless repeat procurement");require(p.demand(80,20,0)==0,"confirmed inbound goods cover the same shortage once");require(p.demand(10,20,90)==10,"new demand is capped by the remaining daily item quota");require(p.demand(Integer.MAX_VALUE,4096,0)==0,"large native stock cannot wrap signed arithmetic into an artificial shortage");
        require(b.allocated()==300&&b.balance()==300&&b.remainingBudget()==700,"contract reserves full goods and freight from bounded daily grant");
        require(b.createContract(cId,p.id(),50,"Foreign demand",2_000_000,null).equals(c)&&b.allocated()==300,"contract UUID replay cannot issue another grant");
        rejects(()->b.createContract(cId,p.id(),51,"Foreign demand",2_000_000,null),"same contract UUID cannot change quantity");
        require(!b.debit(1)&&b.balance()==300,"restricted account cannot be spent outside authorized supply");
        UUID supplyId=UUID.randomUUID(),offer=UUID.randomUUID();b.beginSupply(supplyId,cId,offer,20,1_000_000);
        require(b.contractRemaining(c)==30&&b.inbound(p.id())==20,"one supply reserves quantity against competing suppliers");
        rejects(()->b.beginSupply(supplyId,cId,UUID.randomUUID(),20,1_000_000),"supply UUID cannot substitute offer");
        try(var funding=b.funding(supplyId)){require(!b.debit(151),"supplier cannot exceed contracted goods/freight ceiling");require(b.debit(100)&&b.debit(20),"Cargo and separate road escrow share one bounded funding ceiling");require(!b.debit(31),"cumulative funding cannot exceed the supply ceiling");}
        require(!b.debit(1),"funding authority closes after synchronous Cargo call");b.dispatched(supplyId);
        b.credit(40);b.resolved(supplyId,10,40,true);
        require(b.balance()==220&&b.paid()==80&&b.receivedUnits()==10,"partial cancellation pays only proven delivery and refunds original escrow");
        require(b.contractRemaining(c)==40&&b.inbound(p.id())==0,"recovered units restore contract capacity without recounting delivered items");
        require(b.allocated()==300&&b.remainingBudget()==700,"refund never resets daily issuance allocation");
        b.resolved(supplyId,10,40,true);require(b.paid()==80&&b.receivedUnits()==10,"delivery receipt replay never pays or counts twice");
        var r=restore(b);r.resolved(supplyId,10,40,true);require(r.paid()==80&&r.balance()==220,"financial receipt survives restart in same save as budget");
        r.closeContract(cId,true,null);require(r.balance()==0&&r.contract(cId).orElseThrow().state()==MasterCityTradeBook.ContractState.EXPIRED,"expiration sinks unspent restricted grant, preserving completed payments");
        r.time(900_000,99);require(r.period()==100&&r.allocated()==300&&r.now()==1_000_000,"clock rollback cannot replenish daily allowance or rewind deadlines");
        r.time(3_000_000,101);require(r.period()==101&&r.allocated()==0&&r.balance()==0,"new real day grants an allowance, not cash or queued missed payouts");
        r.time(900_000_000,110);require(r.balance()==0&&r.remainingBudget()==1000,"server downtime does not accumulate missed daily grants");
        UUID next=UUID.randomUUID();r.createContract(next,p.id(),50,"Next demand",900_100_000,null);require(r.balance()==300,"new contract obtains one current-day bounded grant");
        rejects(()->r.policy(new MasterCityTradeBook.Policy(UUID.randomUUID(),"Duplicate",p.item(),p.direction(),1,10,1,1,1,2,0,false),null),"duplicate item policies cannot bypass item quotas or buy one deficit twice");
        rejects(()->new MasterCityTradeBook.Policy(UUID.randomUUID(),"Loop",p.item(),MasterCityTradeBook.Direction.BOTH,10,20,1,10,10,10,0,false),"crossed import/export prices are rejected");
        var active=fixture(MasterCityTradeBook.Direction.EXPORT);var ap=active.policies().getFirst();var ac=active.createContract(UUID.randomUUID(),ap.id(),10,"Old obligation",5_000_000,null);active.time(3_000_000,101);require(active.balance()==100&&active.contractAvailable(ac)==100&&active.allocated()==0,"period rollover preserves previously reserved obligations independently");
        rejects(()->active.bind(active.binding(),null),"changing physical binding cannot orphan active contracts");
        var imports=fixture(MasterCityTradeBook.Direction.IMPORT);var ip=imports.policies().getFirst();UUID batch=UUID.randomUUID();imports.beginImport(batch,ip.id(),10,null);require(imports.quotaUsed(ip.id())==10&&imports.createdUnits()==0,"durable intent consumes quota without claiming physical creation");
        var interrupted=restore(imports);require(interrupted.importBatch(batch).orElseThrow().state()==MasterCityTradeBook.ImportState.INTENT,"ledger-first crash restores unresolved intent");
        rejects(()->interrupted.beginImport(UUID.randomUUID(),ip.id(),10,null),"an unresolved intent cannot be automatically regenerated");
        rejects(()->interrupted.beginImport(batch,ip.id(),11,null),"import UUID cannot change quantity after restart");
        var custody=new MasterCityImportReceipts();require(custody.begin(batch,ip.item(),10)&&custody.locked(),"physical creation immediately locks every exposed handler side");
        require(!custody.begin(batch,ip.item(),10),"same physical receipt is a no-insertion replay");
        var chunkFirst=new MasterCityImportReceipts();chunkFirst.load(custody.save());require(chunkFirst.locked()&&batch.equals(chunkFirst.pending()),"chunk-first crash retains physical custody lock with receipt");
        require(!chunkFirst.durable(batch),"a new in-memory receipt cannot skip the physical chunk barrier");chunkFirst.durable(batch,true);var flushed=new MasterCityImportReceipts();flushed.load(chunkFirst.save());require(flushed.durable(batch)&&flushed.locked(),"loaded durable marker travels with the same locked physical receipt and avoids repeated full saves");chunkFirst.durable(batch,false);require(!chunkFirst.durable(batch),"a failed flush can remove the in-memory durability claim");
        rejects(()->chunkFirst.release(UUID.randomUUID()),"unrelated ledger receipt cannot release inventory");
        var receipt=chunkFirst.receipt(batch);receipt.putInt("Quantity",999);require(chunkFirst.receipt(batch).getInt("Quantity")==10,"external receipt reads cannot alter authoritative quantity");
        imports.importApplied(batch);imports.importApplied(batch);require(imports.createdUnits()==10,"creation observation counts once");UUID importOffer=UUID.randomUUID();imports.confirmImport(batch,importOffer,null);chunkFirst.release(batch);
        require(!chunkFirst.locked()&&imports.isImportOffer(importOffer),"confirmed physical batch releases to real machinery and freezes sink recipient");
        require(!chunkFirst.begin(batch,ip.item(),10),"extracted/previously confirmed batch can never mint again");
        var lockedOldChunk=new MasterCityImportReceipts();lockedOldChunk.load(custody.save());var confirmedLedger=restore(imports);require(confirmedLedger.importBatch(batch).orElseThrow().state()==MasterCityTradeBook.ImportState.CONFIRMED&&lockedOldChunk.locked(),"ledger-first release crash is distinguishable from a new import");lockedOldChunk.release(batch);require(!lockedOldChunk.locked(),"saved confirmed receipt safely reopens older locked chunk without item creation");
        var missingChunk=new MasterCityImportReceipts();require(!MasterCityImportReceipts.matches(missingChunk.receipt(batch),batch,ip.item(),10),"financial confirmation is not evidence that an older chunk contains the import");confirmedLedger.quarantineImport(batch,"Original physical receipt missing");require(confirmedLedger.hasOutstanding()&&confirmedLedger.importBatch(batch).orElseThrow().state()==MasterCityTradeBook.ImportState.QUARANTINED,"confirmed-finance/missing-chunk recovery blocks source without recreating stock");require(confirmedLedger.createdUnits()==10&&confirmedLedger.quotaUsed(ip.id())==10,"quarantine never releases goods quota or generates another batch");require(MasterCityImportReceipts.matches(custody.receipt(batch),batch,ip.item(),10),"restored original chunk receipt provides positive custody evidence");
        long shortageStart=imports.shortage(ip.id(),true);imports.time(imports.now()+123_000,100);require(imports.shortage(ip.id(),true)==shortageStart&&restore(imports).shortage(ip.id(),true)==shortageStart,"insurance import delay survives repeated checks and restart");imports.shortage(ip.id(),false);require(imports.shortage(ip.id(),true)==imports.now(),"resolved physical deficit resets the insurance timer");
        UUID revenue=UUID.randomUUID();imports.importSale(revenue,100);imports.importSale(revenue,100);require(imports.importRevenue()==100&&imports.balance()==0&&imports.allocated()==0,"import-sale sink is idempotent and never funds export budget");
        rejects(()->imports.importSale(revenue,101),"sink receipt cannot change value");var importedAgain=restore(imports);importedAgain.importSale(revenue,100);require(importedAgain.importRevenue()==100,"sink replay remains idempotent after restart");
        var partial=new MasterCityImportReceipts();UUID partialId=UUID.randomUUID();partial.begin(partialId,ip.item(),10);partial.partial(partialId,4);partial.release(partialId);require(partial.locked(),"partial insertion stays quarantined even after ordinary release");rejects(()->partial.resolve(partialId,""),"operator recovery requires an explicit reason");partial.resolve(partialId,"Inspected physical four items; quota remains spent");require(!partial.locked(),"explicit audit recovery unlocks without recreating missing units");
        var unknown=imports.save();unknown.putInt("Version",2);rejects(()->new MasterCityTradeBook(ACCOUNTS).load(unknown),"future financial format fails closed");var bad=imports.save();bad.putLong("Cash",-1);rejects(()->new MasterCityTradeBook(ACCOUNTS).load(bad),"negative restricted balances are rejected");var futureCustody=custody.save();futureCustody.putInt("Version",2);rejects(()->new MasterCityImportReceipts().load(futureCustody),"future custody format fails closed");
        var economy=new com.example.examplemod.economy.EconomyManager();UUID master=UUID.randomUUID();economy.masterTrade().bind(new MasterCityTradeBook.Binding(master,UUID.randomUUID(),UUID.randomUUID(),new CargoInfrastructure.Location(ResourceLocation.parse("minecraft:overworld"),BlockPos.ZERO),UUID.randomUUID()),null);economy.setMasterCity(master);var saved=economy.save(new CompoundTag(),null);require(saved.getUUID("MasterCity").equals(saved.getCompound("MasterCityTrade").getCompound("Binding").getUUID("City")),"global map master marker and trade binding persist together in the same financial save");
        var catalogAccounts=new CatalogAccounts();var buyer=OwnerRef.player(UUID.randomUUID());var citySeller=new OwnerRef(OwnerRef.Kind.CITY,imports.binding().city());catalogAccounts.balances.put(buyer,100L);var catalog=new CargoCommerceBook(catalogAccounts);catalog.publish(importOffer,UUID.randomUUID(),citySeller,imports.binding().warehouse(),ip.item(),ip.name(),10,10);UUID paidOrder=UUID.randomUUID();catalog.reserve(paidOrder,buyer,citySeller,paidOrder,importOffer,4,40,List.of());
        require(imports.closeImportListing(batch,UUID.randomUUID()).equals(importOffer)&&catalog.close(importOffer),"operator can retire a confirmed import's unsold listing");require(!catalog.offer(importOffer).orElseThrow().active()&&catalog.offer(importOffer).orElseThrow().remaining()==6,"closing an import does not delete remaining physical goods or offer capacity");require(catalog.order(paidOrder).orElseThrow().state()==CargoCommerceBook.State.HELD&&catalogAccounts.balance(buyer)==60,"closing stops new purchases while keeping funded delivery and escrow intact");require(imports.importBatch(batch).orElseThrow().state()==MasterCityTradeBook.ImportState.CONFIRMED&&imports.isImportOffer(importOffer)&&imports.quotaUsed(ip.id())==10,"retirement preserves physical proof, immutable sink recipient and spent creation quota");require(MasterCityTradeService.needsReceipt(catalog.offer(importOffer).orElseThrow(),catalog.orders(),importOffer),"rebind remains blocked by a funded order even after its listing closes");catalog.refundUnattempted(paidOrder);require(!MasterCityTradeService.needsReceipt(catalog.offer(importOffer).orElseThrow(),catalog.orders(),importOffer),"a closed unsold listing without pending orders no longer blocks rebind");var nextBinding=new MasterCityTradeBook.Binding(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),new CargoInfrastructure.Location(ResourceLocation.parse("minecraft:overworld"),new BlockPos(16,64,16)),UUID.randomUUID());imports.bind(nextBinding,null);require(imports.binding().equals(nextBinding)&&imports.importBatch(batch).orElseThrow().state()==MasterCityTradeBook.ImportState.CONFIRMED,"rebind retains the old confirmed receipt rather than resetting or recreating its goods");
        System.out.println("PASS: "+checks+" master-city budget, physical custody and crash-recovery checks");
    }
}
