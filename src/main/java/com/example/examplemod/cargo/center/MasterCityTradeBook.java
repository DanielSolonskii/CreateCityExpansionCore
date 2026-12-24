package com.example.examplemod.cargo.center;

import net.minecraft.nbt.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Financial foreign-trade ledger. Its restricted account and Cargo escrow share one save. */
public final class MasterCityTradeBook {
    public static final UUID ACCOUNT_ID=UUID.nameUUIDFromBytes("ccec/foreign-trade/account/v1".getBytes(StandardCharsets.UTF_8));
    public interface Accounts { long maximum(); void dirty(); }
    public enum Direction { OFF,IMPORT,EXPORT,BOTH }
    public enum ContractState { OPEN,CLOSED,EXPIRED }
    public enum SupplyState { PREPARING,IN_TRANSIT,COMPLETED,CANCELLED,BLOCKED }
    public enum ImportState { INTENT,APPLIED,CONFIRMED,QUARANTINED,ABANDONED }
    public record Binding(UUID city,UUID point,UUID warehouse,CargoInfrastructure.Location buffer,UUID bufferInstance) {}
    public record Policy(UUID id,String name,CompoundTag item,Direction direction,int target,int maximumStock,int batch,int dailyQuota,long buyPrice,long sellPrice,long maximumFreight,boolean automatic,String partner,long delayMillis,long durationMillis,int sensitivity){
        public Policy(UUID id,String name,CompoundTag item,Direction direction,int target,int maximumStock,
                      int batch,int dailyQuota,long buyPrice,long sellPrice,long maximumFreight,boolean automatic,
                      String partner,long delayMillis,long durationMillis) {
            this(id,name,item,direction,target,maximumStock,batch,dailyQuota,buyPrice,sellPrice,
                    maximumFreight,automatic,partner,delayMillis,durationMillis,0);
        }
        public Policy(UUID id,String name,CompoundTag item,Direction direction,int target,int maximumStock,int batch,int dailyQuota,long buyPrice,long sellPrice,long maximumFreight,boolean automatic){this(id,name,item,direction,target,maximumStock,batch,dailyQuota,buyPrice,sellPrice,maximumFreight,automatic,"Внешний рынок",3_600_000,86_400_000);}
        public Policy { item=item.copy();if(sensitivity<0||sensitivity>50||id==null||name==null||name.isBlank()||name.length()>96||item.isEmpty()||direction==null||target<0||maximumStock<1||target>maximumStock||maximumStock>1_000_000||batch<1||batch>4096||dailyQuota<1||dailyQuota>1_000_000||buyPrice<1||sellPrice<1||maximumFreight<0||direction==Direction.BOTH&&buyPrice>=sellPrice||partner==null||partner.isBlank()||partner.length()>96||delayMillis<0||delayMillis>604_800_000L||durationMillis<60_000||durationMillis>2_592_000_000L)throw new IllegalArgumentException("master_policy_invalid"); }
        @Override public CompoundTag item(){return item.copy();}
        public int demand(int physical,int inbound,int usedQuota){if(physical<0||inbound<0||usedQuota<0)throw new IllegalArgumentException("Negative stock evidence");long expected=(long)physical+inbound;return (int)Math.max(0,Math.min(Math.min(batch,(long)dailyQuota-usedQuota),Math.min((long)target-expected,(long)maximumStock-expected)));}
    }
    public record Contract(UUID id,UUID policy,long period,String name,int quantity,long price,long budget,long expires,ContractState state) {}
    public record Supply(UUID id,UUID contract,UUID offer,UUID shipment,int quantity,long maximum,long charged,long refunded,int delivered,SupplyState state,String problem) {}
    public record ImportBatch(UUID id,UUID policy,long period,CompoundTag item,int quantity,CargoInfrastructure.Location buffer,ImportState state,UUID offer,String problem){
        public ImportBatch {item=item.copy();}
        @Override public CompoundTag item(){return item.copy();}
    }
    public record Audit(long time,UUID actor,String action,String detail) {}
    private final Accounts accounts;
    final MasterStoreBook store = new MasterStoreBook();
    void changed() { accounts.dirty(); }
    void imported(int quantity) { createdUnits = Math.addExact(createdUnits,quantity); changed(); }
    long maximum() { return accounts.maximum(); }
    int importRoom(Policy p,String id) {
        if (p != null && p.direction() != Direction.EXPORT) return p.dailyQuota()-quotaUsed(p.id());
        return 65536 - store.used(period,id);
    }
    void chargeImport(Policy p,String id,int units) {
        if (units < 1 || units > importRoom(p,id)) throw new IllegalArgumentException("master_item_quota");
        if (p != null && p.direction() != Direction.EXPORT) consumeQuota(p,units);
        else store.consume(period,id,units);
        changed();
    }
    void releaseAirImport(long day,UUID policy,String item,int quantity) {
        if (day!=period || quantity<=0) return;
        if (policy!=null) quotas.computeIfPresent(period+"/"+policy,(key,used)->Math.max(0,used-quantity));
        else store.consume(period,item,-Math.min(quantity,store.used(period,item)));
        changed();
    }

    private Binding binding;
    private UUID storefront;
    private final Map<UUID,Deque<Sample>> history = new HashMap<>();
    private final Map<UUID,Long> importPrices = new HashMap<>();
    public record Sample(long time, int stock, int inbound, int demand, int supply, long bid, long ask) {
        public Sample {
            if (time < 0 || stock < 0 || inbound < 0 || demand < 0 || supply < 0 || bid < 1 || ask < 1)
                throw new IllegalArgumentException("Invalid market sample");
        }
    }

    public UUID storefront() { return storefront; }
    public void storefront(UUID id, UUID actor) {
        if (id != null && binding == null) throw new IllegalArgumentException("master_not_bound");
        storefront = id;
        note(actor, "STOREFRONT", Objects.toString(id, "—"));
    }

    public List<Sample> history(UUID policy) {
        var series = history.get(policy);
        return series == null ? List.of() : List.copyOf(series);
    }

    public Optional<Sample> market(UUID policy) {
        var series = history.get(policy);
        return Optional.ofNullable(series == null ? null : series.peekLast());
    }

    Sample measure(Policy policy, int stock, int incoming, int supply, long lowestAsk) {
        if (!policy.equals(policies.get(policy.id()))) throw new IllegalArgumentException("master_policy_invalid");
        var rate = MasterCityRates.quote(policy, now(), stock, incoming, supply, accounts.maximum(), lowestAsk);
        rate = MasterStorePrices.adjust(this,policy,rate);
        if (lowestAsk > 1 && rate.bid() >= lowestAsk)
            rate = new Sample(rate.time(),stock,incoming,rate.demand(),supply,lowestAsk-1,rate.ask());
        MasterCityRates.append(history.computeIfAbsent(policy.id(), ignored -> new ArrayDeque<>()), rate);
        accounts.dirty();
        return rate;
    }

    long bidCeiling(Policy policy) { return MasterCityRates.bidCeiling(policy, accounts.maximum()); }

    long importPrice(UUID batch) {
        return Objects.requireNonNull(importPrices.get(batch), "Missing import price");
    }
    static long freightLimit(Contract c) {
        return Math.subtractExact(c.budget(), Math.multiplyExact(c.price(), c.quantity()));
    }
    private boolean enabled;
    private long dailyBudget,period=Long.MIN_VALUE,allocated,cash,paid,refunded,importRevenue,createdUnits,receivedUnits;
    private long highestTime;
    private final Map<UUID,Policy> policies=new LinkedHashMap<>();
    private final Map<UUID,Contract> contracts=new LinkedHashMap<>();
    private final Set<UUID> openContractIds = new LinkedHashSet<>();
    private final Map<UUID,Supply> supplies=new LinkedHashMap<>();
    private final Map<UUID,ImportBatch> imports=new LinkedHashMap<>();
    private final Set<UUID> importOffers=new HashSet<>();
    private final Map<UUID,Long> importSaleReceipts=new HashMap<>();
    private final Map<String,Integer> quotas=new HashMap<>();
    private final Map<UUID,Long> shortages=new HashMap<>();
    private final List<Audit> audit=new ArrayList<>();
    private UUID funding;
    public MasterCityTradeBook(Accounts accounts){this.accounts=Objects.requireNonNull(accounts);}
    public Binding binding(){return binding;} public boolean enabled(){return enabled;} public long dailyBudget(){return dailyBudget;} public long period(){return period;} public long allocated(){return allocated;} public long remainingBudget(){return Math.max(0,dailyBudget-allocated);} public long paid(){return paid;} public long refunded(){return refunded;} public long importRevenue(){return importRevenue;} public long createdUnits(){return createdUnits;} public long receivedUnits(){return receivedUnits;}
    public List<Policy> policies(){
        if (store.automatic.isEmpty()) return List.copyOf(policies.values());
        return policies.values().stream().filter(p -> !store.automatic.contains(p.id()) || store.live.contains(p.id()) || hasOpen(p.id())).toList();
    }
    Collection<Policy> allPolicies() { return Collections.unmodifiableCollection(policies.values()); }
    void generated(Policy p) {
        if (policies.containsKey(p.id()) && !store.automatic.contains(p.id())) return;
        if (hasOpen(p.id())) return;
        store.automatic.add(p.id());
        store.live.add(p.id());
        policies.put(p.id(),p);
        accounts.dirty();
    }
    public List<Contract> contracts(){return List.copyOf(contracts.values());}
    List<Contract> mapCandidates(int limit) {
        return openContractIds.stream().limit(limit).map(contracts::get).toList();
    }

    private void storeContract(Contract contract) {
        contracts.put(contract.id(), contract);
        if (contract.state() == ContractState.OPEN) openContractIds.add(contract.id());
        else openContractIds.remove(contract.id());
    }
     public List<Supply> supplies(){return List.copyOf(supplies.values());} public List<ImportBatch> imports(){return List.copyOf(imports.values());} public List<Audit> audit(){return List.copyOf(audit);}
    public Optional<Policy> policy(UUID id){return Optional.ofNullable(policies.get(id));} public Optional<Contract> contract(UUID id){return Optional.ofNullable(contracts.get(id));} public Optional<Supply> supply(UUID id){return Optional.ofNullable(supplies.get(id));} public Optional<ImportBatch> importBatch(UUID id){return Optional.ofNullable(imports.get(id));}
    public long balance(){return cash;}
    /** Only a synchronous, pre-reserved supply operation may spend this account. */
    public boolean debit(long amount){var s=supplies.get(funding);if(amount<0||s==null||s.state()!=SupplyState.PREPARING||amount>s.maximum()-s.charged()||amount>cash)return false;cash-=amount;supplies.put(s.id(),new Supply(s.id(),s.contract(),s.offer(),s.shipment(),s.quantity(),s.maximum(),s.charged()+amount,0,0,s.state(),s.problem()));accounts.dirty();return true;}
    public boolean canCredit(long amount){return amount>=0&&cash<=Long.MAX_VALUE-amount;}
    /** Cargo refunds restore held cash, never the daily allocation or item quota. */
    public void credit(long amount){if(!canCredit(amount))throw new ArithmeticException("Foreign trade balance overflow");cash+=amount;refunded=Math.addExact(refunded,amount);accounts.dirty();}
    public boolean isImportOffer(UUID id){return id!=null&&importOffers.contains(id);}
    /** Actual import-sale revenue is a sink; it cannot replenish the issuance allowance. */
    public void importSale(long amount){if(amount<0)throw new IllegalArgumentException("Negative import revenue");importRevenue=Math.addExact(importRevenue,amount);accounts.dirty();}
    public void importSale(UUID receipt,long amount){var old=importSaleReceipts.get(receipt);if(old!=null){if(old!=amount)throw new IllegalArgumentException("Import sale receipt conflict");return;}if(receipt==null)throw new IllegalArgumentException("Import receipt limit");importSale(amount);importSaleReceipts.put(receipt,amount);accounts.dirty();}
    public void time(long now,long day){highestTime=Math.max(highestTime,now);if(day>period){period=day;allocated=0;quotas.keySet().removeIf(k->!k.startsWith(day+"/"));accounts.dirty();}}
    public long now(){return highestTime;}
    public void bind(Binding next,UUID actor){if(next==null||next.city()==null||next.point()==null||next.warehouse()==null||next.buffer()==null||next.bufferInstance()==null)throw new IllegalArgumentException("master_binding_invalid");if(hasOutstanding())throw new IllegalArgumentException("master_active_obligations");if (binding == null || !binding.city().equals(next.city())) storefront = null;
        if (!next.equals(binding)) { history.clear(); shortages.clear(); }
        binding=next;enabled=false;note(actor,"BIND",next.city()+" / "+next.warehouse());}
    public void configureBudget(long value,UUID actor){if(value<0||value>accounts.maximum())throw new IllegalArgumentException("master_budget_invalid");dailyBudget=value;note(actor,"BUDGET",Long.toString(value));}
    public void enabled(boolean value,UUID actor){if(value&&(binding==null||dailyBudget<1))throw new IllegalArgumentException("master_not_configured");enabled=value;note(actor,value?"ENABLE":"PAUSE","");}
    public void policy(Policy next, UUID actor) {
        if (next.buyPrice() > accounts.maximum() || next.sellPrice() > accounts.maximum()
                || next.maximumFreight() > accounts.maximum() || policies.size() - store.automatic.size() >= 128
                && (!policies.containsKey(next.id()) || store.automatic.contains(next.id())))
            throw new IllegalArgumentException("master_policy_limit");
        // Compare the owned tags in place. The public accessors copy the entire component tree.
        if (policies.values().stream().anyMatch(p -> !p.id().equals(next.id()) && p.item.equals(next.item)))
            throw new IllegalArgumentException("master_duplicate_item_policy");
        var prior = policies.get(next.id());
        if (prior != null) {
            boolean sameItem = prior.item.equals(next.item);
            if (!sameItem && store.automatic.contains(next.id()))
                throw new IllegalArgumentException("master_policy_in_use");
            // Only future work uses edited prices. Keep the receiver's existing capacity guarantee.
            if (hasOpen(next.id()) && (!sameItem || next.maximumStock() < prior.maximumStock())
                    || imports.values().stream().anyMatch(i -> i.policy().equals(next.id())
                    && i.state() != ImportState.CONFIRMED && i.state() != ImportState.ABANDONED))
                throw new IllegalArgumentException("master_policy_in_use");
            if (!sameItem) { history.remove(next.id()); shortages.remove(next.id()); }
        }
        store.automatic.remove(next.id());
        store.live.remove(next.id());
        policies.put(next.id(), next);
        note(actor, "POLICY", next.name());
    }
    public int quotaUsed(UUID policy){return quotas.getOrDefault(period+"/"+policy,0);}
    public long shortage(UUID policy,boolean missing){if(!missing){if(shortages.remove(policy)!=null)accounts.dirty();return highestTime;}if(!shortages.containsKey(policy)){shortages.put(policy,highestTime);accounts.dirty();}return shortages.get(policy);}
    private void consumeQuota(Policy p,int quantity){if(quantity<1||quantity>p.dailyQuota()-quotaUsed(p.id()))throw new IllegalArgumentException("master_item_quota");quotas.merge(period+"/"+p.id(),quantity,Math::addExact);}
    Map<UUID,Integer> mapCommitted(List<Contract> candidates) {
        var totals=new HashMap<UUID,Integer>();
        for(var c:candidates)totals.put(c.id(),0);
        for(var supply:supplies.values()) {
            if(totals.containsKey(supply.contract()))totals.merge(supply.contract(),committedQuantity(supply),Integer::sum);
        }
        return totals;
    }
    private static int committedQuantity(Supply supply) {
        return supply.state()==SupplyState.CANCELLED?supply.delivered():supply.quantity();
    }
    public int contractRemaining(Contract c){int committed=supplies.values().stream().filter(s->s.contract().equals(c.id())).mapToInt(MasterCityTradeBook::committedQuantity).sum();return Math.max(0,c.quantity()-committed);}
    public long contractAvailable(Contract c) {
        long used = 0;
        for (var supply : supplies.values()) {
            if (!supply.contract().equals(c.id())) continue;
            // Keep the entire preparation ceiling until Cargo has debited both freight and tolls.
            long reserved = supply.state() == SupplyState.PREPARING ? supply.maximum() : supply.charged() - supply.refunded();
            used = Math.addExact(used, reserved);
        }
        return Math.max(0,c.budget()-used);
    }
    public int inbound(UUID policy){return supplies.values().stream().filter(s->s.state()!=SupplyState.COMPLETED&&s.state()!=SupplyState.CANCELLED).filter(s->contracts.get(s.contract()).policy().equals(policy)).mapToInt(Supply::quantity).sum();}
    Optional<Contract> open(UUID policy) {
        return openContractIds.stream().map(contracts::get).filter(c -> c.policy().equals(policy)).findFirst();
    }
    public boolean hasOpen(UUID policy) { return open(policy).isPresent(); }

    public Contract createContract(UUID id, UUID policyId, int quantity, String event, long expires, UUID actor) {
        var old = contracts.get(id);
        if (old != null) {
            if (!old.policy().equals(policyId) || old.quantity() != quantity || !old.name().equals(event) || old.expires() != expires)
                throw new IllegalArgumentException("Contract identity conflict");
            return old;
        }
        var p = policy(policyId).orElseThrow();
        if (!enabled || p.direction() == Direction.IMPORT || p.direction() == Direction.OFF || hasOpen(p.id())
                || openContractIds.size() >= 128) throw new IllegalArgumentException("master_contract_unavailable");
        long price = market(p.id()).map(Sample::bid).orElse(p.buyPrice());
        long cost = Math.addExact(Math.multiplyExact(price, quantity), p.maximumFreight());
        if (cost > accounts.maximum() || cost > remainingBudget()) throw new IllegalArgumentException("master_budget_exhausted");
        long nextCash = Math.addExact(cash, cost);
        consumeQuota(p, quantity);
        var c = new Contract(id, p.id(), period, event, quantity, price, cost, expires, ContractState.OPEN);
        storeContract(c);
        allocated += cost;
        cash = nextCash;
        note(actor, "CONTRACT", event + " / " + quantity);
        return c;
    }
    // Never use the money for still-unclaimed units to fund a second carrier.
    // Previously shipped goods bought below the bid may leave a surplus, but each route
    // remains bounded by the freight amount fixed in the original contract.
    long shipmentLimit(Contract c, int remaining, int quantity) {
        if (quantity < 1 || quantity > remaining) throw new IllegalArgumentException("master_contract_changed");
        long otherGoods = Math.multiplyExact(c.price(), remaining - quantity);
        long available = contractAvailable(c) - otherGoods;
        long authorised = Math.addExact(Math.multiplyExact(c.price(), quantity), freightLimit(c));
        return Math.max(0, Math.min(available, authorised));
    }

    public Supply beginSupply(UUID id, UUID contract, UUID offer, int quantity, long now) {
        var old = supplies.get(id);
        if (old != null) {
            if (!old.contract().equals(contract) || !old.offer().equals(offer) || old.quantity() != quantity)
                throw new IllegalArgumentException("Supply identity conflict");
            return old;
        }
        var c = contract(contract).orElseThrow();
        if (!enabled || c.state() != ContractState.OPEN || Math.max(now, highestTime) >= c.expires())
            throw new IllegalArgumentException("master_contract_changed");
        long cap = shipmentLimit(c, contractRemaining(c), quantity);
        if (cap < Math.multiplyExact(c.price(), quantity)) throw new IllegalArgumentException("master_contract_budget");
        var supply = new Supply(id,c.id(),offer,id,quantity,cap,0,0,0,SupplyState.PREPARING,"");
        supplies.put(id,supply);
        accounts.dirty();
        return supply;
    }
    public AutoCloseable funding(UUID supply){if(funding!=null||supplies.get(supply)==null||supplies.get(supply).state()!=SupplyState.PREPARING)throw new IllegalStateException("Foreign funding unavailable");funding=supply;return ()->funding=null;}
    public void dispatched(UUID id){var s=supply(id).orElseThrow();if(s.state()!=SupplyState.PREPARING||s.charged()<1)throw new IllegalArgumentException("master_supply_unfunded");supplies.put(id,new Supply(s.id(),s.contract(),s.offer(),s.shipment(),s.quantity(),s.maximum(),s.charged(),s.refunded(),0,SupplyState.IN_TRANSIT,""));accounts.dirty();}
    public void failed(UUID id,String reason){var s=supplies.get(id);if(s==null)return;supplies.put(id,new Supply(s.id(),s.contract(),s.offer(),s.shipment(),s.quantity(),s.maximum(),s.charged(),s.refunded(),s.delivered(),SupplyState.BLOCKED,reason));accounts.dirty();}
    public void resolved(UUID id,int delivered,long refund,boolean cancelled){var s=supply(id).orElseThrow();if(s.state()==SupplyState.COMPLETED||s.state()==SupplyState.CANCELLED){if(s.delivered()!=delivered||s.refunded()!=refund||(s.state()==SupplyState.CANCELLED)!=cancelled)throw new IllegalArgumentException("master_supply_receipt_invalid");return;}if(delivered<0||delivered>s.quantity()||!cancelled&&delivered!=s.quantity()||refund<0||refund>s.charged())throw new IllegalArgumentException("master_supply_receipt_invalid");supplies.put(id,new Supply(s.id(),s.contract(),s.offer(),s.shipment(),s.quantity(),s.maximum(),s.charged(),refund,delivered,cancelled?SupplyState.CANCELLED:SupplyState.COMPLETED,""));paid=Math.addExact(paid,s.charged()-refund);receivedUnits=Math.addExact(receivedUnits,delivered);
        if (delivered > 0) {
            var c = contracts.get(s.contract());
            var p = policies.get(c.policy());
            store.volume(p.item.getString("id"), -delivered, now(), p.sellPrice(), c.price());
        }
        accounts.dirty();}
    public void closeContract(UUID id,boolean expired,UUID actor){var c=contract(id).orElseThrow();if(c.state()!=ContractState.OPEN)return;if(supplies.values().stream().anyMatch(s->s.contract().equals(id)&&s.state()!=SupplyState.COMPLETED&&s.state()!=SupplyState.CANCELLED))return;long unused=contractAvailable(c);if(unused>cash)throw new IllegalStateException("Foreign reservation mismatch");cash-=unused;if(c.period()==period){String key=period+"/"+c.policy();int unfulfilled=contractRemaining(c);quotas.computeIfPresent(key,(k,v)->Math.max(0,v-unfulfilled));}storeContract(new Contract(c.id(),c.policy(),c.period(),c.name(),c.quantity(),c.price(),c.budget(),c.expires(),expired?ContractState.EXPIRED:ContractState.CLOSED));note(actor,"CONTRACT_CLOSE",id.toString());}
    public ImportBatch beginImport(UUID id,UUID policy,int quantity,UUID actor){var old=imports.get(id);if(old!=null){if(!old.policy().equals(policy)||old.quantity()!=quantity)throw new IllegalArgumentException("Import identity conflict");return old;}var p=policy(policy).orElseThrow();if(!enabled||binding==null||p.direction()==Direction.EXPORT||p.direction()==Direction.OFF||imports.values().stream().anyMatch(i->i.policy().equals(policy)&&i.state()!=ImportState.CONFIRMED&&i.state()!=ImportState.ABANDONED))throw new IllegalArgumentException("master_import_unavailable");consumeQuota(p,quantity);var b=new ImportBatch(id,policy,period,p.item(),quantity,binding.buffer(),ImportState.INTENT,null,"");imports.put(id,b);importPrices.put(id,market(policy).map(Sample::ask).orElse(p.sellPrice()));note(actor,"IMPORT_INTENT",id+" / "+quantity);return b;}
    public void importApplied(UUID id){var b=importBatch(id).orElseThrow();if(b.state()!=ImportState.INTENT)return;imports.put(id,new ImportBatch(b.id(),b.policy(),b.period(),b.item(),b.quantity(),b.buffer(),ImportState.APPLIED,null,"physical receipt pending reconciliation"));createdUnits=Math.addExact(createdUnits,b.quantity());accounts.dirty();}
    public void confirmImport(UUID id,UUID offer,UUID actor){var b=importBatch(id).orElseThrow();if(b.state()==ImportState.CONFIRMED){if(!Objects.equals(b.offer(),offer))throw new IllegalArgumentException("master_import_changed");return;}if(b.state()!=ImportState.APPLIED&&b.state()!=ImportState.INTENT&&b.state()!=ImportState.QUARANTINED)throw new IllegalArgumentException("master_import_changed");if(b.state()==ImportState.INTENT)createdUnits=Math.addExact(createdUnits,b.quantity());imports.put(id,new ImportBatch(b.id(),b.policy(),b.period(),b.item(),b.quantity(),b.buffer(),ImportState.CONFIRMED,offer,""));importOffers.add(offer);note(actor,"IMPORT_CONFIRMED",id.toString());}
    public void quarantineImport(UUID id,String problem){var b=importBatch(id).orElseThrow();if(b.state()==ImportState.ABANDONED)return;imports.put(id,new ImportBatch(b.id(),b.policy(),b.period(),b.item(),b.quantity(),b.buffer(),ImportState.QUARANTINED,b.offer(),problem));note(null,"IMPORT_QUARANTINE",id+" / "+problem);}
    public UUID closeImportListing(UUID id,UUID actor){var batch=importBatch(id).orElseThrow();if(batch.state()!=ImportState.CONFIRMED||batch.offer()==null)throw new IllegalArgumentException("master_import_changed");note(actor,"IMPORT_LISTING_CLOSE",id.toString());return batch.offer();}
    public void abandonImport(UUID id,UUID actor,String reason){var b=importBatch(id).orElseThrow();if(reason==null||reason.isBlank())throw new IllegalArgumentException("master_recovery_reason_required");if(b.state()==ImportState.CONFIRMED)throw new IllegalArgumentException("master_import_changed");imports.put(id,new ImportBatch(b.id(),b.policy(),b.period(),b.item(),b.quantity(),b.buffer(),ImportState.ABANDONED,null,reason));note(actor,"IMPORT_ABANDONED",id+" / "+reason);}
    public boolean hasOutstanding(){return !store.active.isEmpty() || contracts.values().stream().anyMatch(c->c.state()==ContractState.OPEN)||imports.values().stream().anyMatch(i->i.state()==ImportState.INTENT||i.state()==ImportState.APPLIED||i.state()==ImportState.QUARANTINED);}
    public void note(UUID actor,String action,String detail){audit.add(new Audit(highestTime,actor==null?ACCOUNT_ID:actor,action,detail));if(audit.size()>512)audit.removeFirst();accounts.dirty();}
    private static ListTag list(Collection<CompoundTag> values){var t=new ListTag();values.forEach(t::add);return t;}
    public CompoundTag save(){var r=new CompoundTag();r.putInt("Version",1);r.putBoolean("Enabled",enabled);r.putLong("DailyBudget",dailyBudget);r.putLong("Period",period);r.putLong("Allocated",allocated);r.putLong("Cash",cash);r.putLong("Paid",paid);r.putLong("Refunded",refunded);r.putLong("ImportRevenue",importRevenue);r.putLong("CreatedUnits",createdUnits);r.putLong("ReceivedUnits",receivedUnits);r.putLong("HighestTime",highestTime);
        r.put("Store", store.save());
        if (storefront != null) r.putUUID("Storefront", storefront);
        if(binding!=null){var t=new CompoundTag();t.putUUID("City",binding.city());t.putUUID("Point",binding.point());t.putUUID("Warehouse",binding.warehouse());t.put("Buffer",binding.buffer().save());t.putUUID("BufferInstance",binding.bufferInstance());r.put("Binding",t);}
        r.put("Policies",list(policies.values().stream().map(p->{var t=new CompoundTag();t.putUUID("Id",p.id());t.putString("Name",p.name());t.put("Item",p.item());t.putString("Direction",p.direction().name());t.putInt("Target",p.target());t.putInt("MaximumStock",p.maximumStock());t.putInt("Batch",p.batch());t.putInt("Quota",p.dailyQuota());t.putLong("BuyPrice",p.buyPrice());t.putLong("SellPrice",p.sellPrice());t.putLong("Freight",p.maximumFreight());t.putBoolean("Automatic",p.automatic());t.putString("Partner",p.partner());t.putLong("Delay",p.delayMillis());t.putLong("Duration",p.durationMillis());t.putInt("Sensitivity",p.sensitivity());
            var series = history.get(p.id());
            if (series != null) t.putLongArray("History", MasterCityRates.encode(series));
            return t;}).toList()));
        r.put("Contracts",list(contracts.values().stream().map(c->{var t=new CompoundTag();t.putUUID("Id",c.id());t.putUUID("Policy",c.policy());t.putLong("Period",c.period());t.putString("Name",c.name());t.putInt("Quantity",c.quantity());t.putLong("Price",c.price());t.putLong("Budget",c.budget());t.putLong("Expires",c.expires());t.putString("State",c.state().name());return t;}).toList()));
        r.put("Supplies",list(supplies.values().stream().map(s->{var t=new CompoundTag();t.putUUID("Id",s.id());t.putUUID("Contract",s.contract());t.putUUID("Offer",s.offer());t.putUUID("Shipment",s.shipment());t.putInt("Quantity",s.quantity());t.putLong("Maximum",s.maximum());t.putLong("Charged",s.charged());t.putLong("Refunded",s.refunded());t.putInt("Delivered",s.delivered());t.putString("State",s.state().name());t.putString("Problem",s.problem());return t;}).toList()));
        r.put("Imports",list(imports.values().stream().map(b->{var t=new CompoundTag();t.putUUID("Id",b.id());t.putUUID("Policy",b.policy());t.putLong("Period",b.period());t.put("Item",b.item());t.putInt("Quantity",b.quantity());t.put("Buffer",b.buffer().save());t.putString("State",b.state().name());if(b.offer()!=null)t.putUUID("Offer",b.offer());t.putString("Problem",b.problem());t.putLong("Ask",importPrice(b.id()));return t;}).toList()));
        r.put("ImportOffers",list(importOffers.stream().sorted().map(id->{var t=new CompoundTag();t.putUUID("Id",id);return t;}).toList()));r.put("ImportSaleReceipts",list(importSaleReceipts.entrySet().stream().map(e->{var t=new CompoundTag();t.putUUID("Id",e.getKey());t.putLong("Amount",e.getValue());return t;}).toList()));r.put("Shortages",list(shortages.entrySet().stream().map(e->{var t=new CompoundTag();t.putUUID("Policy",e.getKey());t.putLong("Since",e.getValue());return t;}).toList()));r.put("Quotas",list(quotas.entrySet().stream().map(e->{var t=new CompoundTag();t.putString("Key",e.getKey());t.putInt("Count",e.getValue());return t;}).toList()));r.put("Audit",list(audit.stream().map(a->{var t=new CompoundTag();t.putLong("Time",a.time());t.putUUID("Actor",a.actor());t.putString("Action",a.action());t.putString("Detail",a.detail());return t;}).toList()));return r;
    }
    public void load(CompoundTag r){if(r.isEmpty())return;if(r.getInt("Version")!=1)throw new IllegalArgumentException("Master city trade version");enabled=r.getBoolean("Enabled");dailyBudget=r.getLong("DailyBudget");period=r.getLong("Period");allocated=r.getLong("Allocated");cash=r.getLong("Cash");paid=r.getLong("Paid");refunded=r.getLong("Refunded");importRevenue=r.getLong("ImportRevenue");createdUnits=r.getLong("CreatedUnits");receivedUnits=r.getLong("ReceivedUnits");highestTime=r.getLong("HighestTime");if(dailyBudget<0||allocated<0||cash<0||paid<0||refunded<0||importRevenue<0||createdUnits<0||receivedUnits<0)throw new IllegalArgumentException("Invalid foreign balances");
        history.clear();
        importPrices.clear();
        store.load(r.getCompound("Store"));
        storefront = r.hasUUID("Storefront") ? r.getUUID("Storefront") : null;
        binding = null;
        if(r.contains("Binding")){var t=r.getCompound("Binding");binding=new Binding(t.getUUID("City"),t.getUUID("Point"),t.getUUID("Warehouse"),CargoInfrastructure.Location.load(t.getCompound("Buffer")),t.getUUID("BufferInstance"));}
        policies.clear();contracts.clear();openContractIds.clear();supplies.clear();imports.clear();importOffers.clear();importSaleReceipts.clear();shortages.clear();quotas.clear();audit.clear();
        for(Tag raw:r.getList("Policies",10)){var t=(CompoundTag)raw;var p=new Policy(t.getUUID("Id"),t.getString("Name"),t.getCompound("Item"),Direction.valueOf(t.getString("Direction")),t.getInt("Target"),t.getInt("MaximumStock"),t.getInt("Batch"),t.getInt("Quota"),t.getLong("BuyPrice"),t.getLong("SellPrice"),t.getLong("Freight"),t.getBoolean("Automatic"),t.contains("Partner")?t.getString("Partner"):"Внешний рынок",t.contains("Delay")?t.getLong("Delay"):3_600_000,t.contains("Duration")?t.getLong("Duration"):86_400_000,t.getInt("Sensitivity"));if(policies.putIfAbsent(p.id(),p)!=null)throw new IllegalArgumentException("Duplicate trade policy");
            if (t.contains("History")) history.put(p.id(), MasterCityRates.decode(t.getLongArray("History"), now()));
        }
        for(Tag raw:r.getList("Contracts",10)){var t=(CompoundTag)raw;var c=new Contract(t.getUUID("Id"),t.getUUID("Policy"),t.getLong("Period"),t.getString("Name"),t.getInt("Quantity"),t.getLong("Price"),t.getLong("Budget"),t.getLong("Expires"),ContractState.valueOf(t.getString("State")));if(c.quantity()<1||c.price()<1||c.budget()<1||!policies.containsKey(c.policy())||contracts.containsKey(c.id()))throw new IllegalArgumentException("Invalid trade contract");storeContract(c);}
        for(Tag raw:r.getList("Supplies",10)){var t=(CompoundTag)raw;var s=new Supply(t.getUUID("Id"),t.getUUID("Contract"),t.getUUID("Offer"),t.getUUID("Shipment"),t.getInt("Quantity"),t.getLong("Maximum"),t.getLong("Charged"),t.getLong("Refunded"),t.getInt("Delivered"),SupplyState.valueOf(t.getString("State")),t.getString("Problem"));if(s.quantity()<1||s.maximum()<0||s.charged()<0||s.refunded()<0||s.refunded()>s.charged()||s.delivered()<0||s.delivered()>s.quantity()||!contracts.containsKey(s.contract())||supplies.putIfAbsent(s.id(),s)!=null)throw new IllegalArgumentException("Invalid trade supply");}
        for(Tag raw:r.getList("Imports",10)){var t=(CompoundTag)raw;var b=new ImportBatch(t.getUUID("Id"),t.getUUID("Policy"),t.getLong("Period"),t.getCompound("Item"),t.getInt("Quantity"),CargoInfrastructure.Location.load(t.getCompound("Buffer")),ImportState.valueOf(t.getString("State")),t.hasUUID("Offer")?t.getUUID("Offer"):null,t.getString("Problem"));if(b.quantity()<1||b.item().isEmpty()||!policies.containsKey(b.policy())||imports.putIfAbsent(b.id(),b)!=null)throw new IllegalArgumentException("Invalid import batch");
            long ask = t.contains("Ask") ? t.getLong("Ask") : policies.get(b.policy()).sellPrice();
            if (ask <= 0) throw new IllegalArgumentException("Invalid import price");
            importPrices.put(b.id(), ask);
        }
        for(Tag raw:r.getList("ImportOffers",10))importOffers.add(((CompoundTag)raw).getUUID("Id"));for(Tag raw:r.getList("ImportSaleReceipts",10)){var t=(CompoundTag)raw;if(t.getLong("Amount")<0||importSaleReceipts.putIfAbsent(t.getUUID("Id"),t.getLong("Amount"))!=null)throw new IllegalArgumentException("Invalid import sale receipt");}for(Tag raw:r.getList("Shortages",10)){var t=(CompoundTag)raw;if(!policies.containsKey(t.getUUID("Policy"))||t.getLong("Since")<0)throw new IllegalArgumentException("Invalid shortage timestamp");shortages.put(t.getUUID("Policy"),t.getLong("Since"));}for(Tag raw:r.getList("Quotas",10)){var t=(CompoundTag)raw;if(t.getInt("Count")<0||quotas.putIfAbsent(t.getString("Key"),t.getInt("Count"))!=null)throw new IllegalArgumentException("Invalid trade quota");}for(Tag raw:r.getList("Audit",10)){var t=(CompoundTag)raw;audit.add(new Audit(t.getLong("Time"),t.getUUID("Actor"),t.getString("Action"),t.getString("Detail")));}
        if(!policies.keySet().containsAll(store.automatic) || policies.size()-store.automatic.size()>128 || store.live.size()>24 || audit.size()>512)throw new IllegalArgumentException("Trade ledger limit");funding=null;
    }
}
