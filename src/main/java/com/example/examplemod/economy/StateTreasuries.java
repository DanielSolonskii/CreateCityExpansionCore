package com.example.examplemod.economy;

import com.example.examplemod.Config;
import com.example.examplemod.alliance.AllianceBook;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.*;

/** Both legs of a transfer and its replay guard share one EconomyManager save. */
public final class StateTreasuries implements AllianceBook.Funds {
    public record Entry(UUID city, long amount, long time) {}
    private static final int LIMIT = 4096;
    private final Map<UUID, Long> balances = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, Posting> receipts = new LinkedHashMap<>();
    // Outbox deliveries may be retried long after the rolling city-transfer history has expired.
    private final Set<UUID> wars = new LinkedHashSet<>();
    // Both SavedData files may flush in either order. Retain the signed result until a later
    // startup sees its counterpart on the political side. The permanent UUID receipt stays.
    private final Map<UUID,CompoundTag> paidOutcomes = new LinkedHashMap<>();
    private final Map<UUID, WarDebt> outstanding = new LinkedHashMap<>();
    private record Posting(UUID state, Entry entry) {}
    private final EconomyManager economy;

    private static final class WarDebt {
        final UUID loser, winner;
        long award;
        final NavigableMap<UUID, Long> restoration = new TreeMap<>();

        WarDebt(UUID loser, UUID winner, long award, Map<UUID, Long> cities) {
            this.loser = Objects.requireNonNull(loser);
            this.winner = Objects.requireNonNull(winner);
            if (loser.equals(winner) || award < 0) throw new IllegalArgumentException("Invalid war award");
            this.award = award;
            cities.forEach((city, amount) -> {
                if (city == null || amount == null || amount < 0) throw new IllegalArgumentException("Invalid city award");
                if (amount > 0) restoration.put(city, amount);
            });
        }

        long remaining() {
            long total = award;
            for (long amount : restoration.values()) total = Math.addExact(total, amount);
            return total;
        }
    }

    StateTreasuries(EconomyManager economy) { this.economy = economy; }

    // A municipal war uses the existing city ledger. Never duplicate its balance here.
    private final Set<UUID> municipal=new LinkedHashSet<>();
    private boolean paying;
    public void registerCityParty(UUID city){
        if(balances.containsKey(city))throw new IllegalStateException("City and state treasury overlap");
        if(municipal.add(city))economy.setDirty();
    }
    @Override public long balance(UUID state) {
        return municipal.contains(state)?economy.treasury(state):balances.getOrDefault(state,0L);
    }
    private void book(UUID id,long value){
        if(municipal.contains(id))economy.postStateTransfer(id,value);
        else if(value==0)balances.remove(id);
        else balances.put(id,value);
    }
    void income(UUID id){
        if(paying || !municipal.contains(id))return;
        if(!outstanding.isEmpty())repayWarDebts();
        var hold=holds.get(id);
        if(hold!=null)hold.amount=reserved(id);
    }
    long protectedCityFunds(UUID city){
        return municipal.contains(city)?reserved(city):0;
    }

    // One high-water mark per state. A withdrawn challenge cannot erase a previous refusal hold.
    private final Map<UUID,Hold> holds=new HashMap<>();
    private static final class Hold {
        UUID war;
        long until, amount;
    }
    public long reserved(UUID state) {
        Hold h=holds.get(state);
        return h==null?0:Math.min(balance(state),Math.max(h.amount,balance(state)/5));
    }
    public long reserveUntil(UUID state) {
        Hold h=holds.get(state);
        return h==null?0:h.war==null?h.until:Long.MAX_VALUE;
    }
    public void expireReserves(long now) {
        if (!holds.isEmpty() && holds.values().removeIf(h->h.war==null && now>=h.until)) economy.setDirty();
    }
    public void reserveDefence(UUID state,UUID war) {
        Hold h=holds.computeIfAbsent(state,id->new Hold());
        h.war=war;
        h.amount=reserved(state);
        economy.setDirty();
    }
    public void releaseDefence(UUID state,UUID war,long until,boolean restore) {
        Hold h=holds.get(state);
        if(h==null || !war.equals(h.war)) return;
        h.war=null;
        if(!restore) h.until=until;
        if(h.until==0) holds.remove(state);
        economy.setDirty();
    }
    public void reconcileReserves(Map<UUID,UUID> active) {
        if(holds.entrySet().removeIf(e->e.getValue().war!=null && !active.containsKey(e.getKey())
                && e.getValue().until==0)) economy.setDirty();
        holds.forEach((state,h)->{
            if(h.war!=null && !active.containsKey(state)) {h.war=null; economy.setDirty();}
        });
        active.forEach(this::reserveDefence);
    }

    public boolean warProcessed(UUID war) { return wars.contains(war); }
    public void rememberWarOutcome(UUID war,CompoundTag result) {
        if (!warProcessed(war) || !result.hasUUID("Id") || !war.equals(result.getUUID("Id"))
                || !"FINISHED".equals(result.getString("Phase"))) throw new IllegalArgumentException("Unpaid war outcome");
        paidOutcomes.put(war,result.copy());
        economy.setDirty();
    }
    public CompoundTag warOutcome(UUID war) {
        var saved=paidOutcomes.get(war);
        return saved==null?null:saved.copy();
    }
    public void acknowledgeWarOutcome(UUID war) {
        if (paidOutcomes.remove(war)!=null) economy.setDirty();
    }
    /** A negotiated payment cannot issue currency, override an older debt or create a new IOU. */
    public boolean canOfferPeace(UUID from,UUID to,long amount) {
        return from!=null && to!=null && !from.equals(to) && amount>0 && amount<=1_000_000_000L
                && debt(from)==0 && balance(from)>=amount && balance(to)<=Long.MAX_VALUE-amount
                && amount<=Config.ECONOMY_MAX_TRANSACTION.get();
    }

    public long warDebt(UUID war) {
        var due = outstanding.get(war);
        return due == null ? 0 : due.remaining();
    }

    public long debt(UUID state) {
        long amount = 0;
        for (var due : outstanding.values())
            if (due.loser.equals(state)) amount = Math.addExact(amount, due.remaining());
        return amount;
    }

    @Override public boolean hasWarObligations(UUID state) {
        return outstanding.values().stream().anyMatch(d -> d.loser.equals(state) || d.award > 0 && d.winner.equals(state));
    }

    /** Server thread. All values use the same whole CR as city contributions. */
    public void settleWar(UUID war, UUID loser, UUID winner, long damages, long fine, Map<UUID, Long> restoration) {
        if (warProcessed(Objects.requireNonNull(war))) return;
        if (damages < 0 || fine < 0) throw new IllegalArgumentException("Negative war compensation");
        var due = new WarDebt(loser, winner, Math.addExact(damages, fine), restoration);
        long total = due.remaining();
        Math.addExact(debt(loser), total); // validate aggregate before recording or moving money
        wars.add(war);
        if (total > 0) outstanding.put(war, due);
        repayWarDebts();
        economy.setDirty();
    }

    /** Defence is cash-only, including replay against an older treasury snapshot. */
    public long defenceBudget(UUID state) {
        return debt(state)==0 ? Math.max(reserved(state),balance(state)/5) : 0;
    }

    public void payDefence(UUID war,UUID loser,UUID winner,long award,Map<UUID,Long> rebuilding) {
        if (warProcessed(Objects.requireNonNull(war))) return;
        var payment=new WarDebt(loser,winner,award,rebuilding);
        long budget=defenceBudget(loser);
        long paid=Math.min(Math.min(budget,payment.award),Long.MAX_VALUE-balance(winner));
        if (paid>0) book(winner,balance(winner)+paid);
        for (var entry:payment.restoration.entrySet()) {
            long before=economy.treasury(entry.getKey());
            long amount=Math.min(Math.min(budget-paid,entry.getValue()),Long.MAX_VALUE-before);
            if (amount>0) economy.postStateTransfer(entry.getKey(),before+amount);
            paid+=amount;
        }
        if (paid>0) book(loser,balance(loser)-paid);
        // Even a zero award closes the claim permanently. Future income is never charged.
        wars.add(war);
        repayWarDebts();
        economy.setDirty();
    }

    /** Oldest war first, winner before cities. Credits from other victories can repay a losing state. */
    private void repayWarDebts() {
        if(paying)return;
        paying=true;
        try{settleOutstanding();}
        finally{paying=false;}
    }
    private void settleOutstanding() {
        while (!outstanding.isEmpty()) {
            var first = new LinkedHashMap<UUID, WarDebt>();
            for (var due : outstanding.values()) first.putIfAbsent(due.loser, due);
            boolean changed = false;
            for (var due : first.values()) {
                long funds = balance(due.loser);
                if (funds == 0) continue;
                if (due.award > 0 && offsetCycle(first, due)) {
                    changed = true;
                    continue;
                }
                boolean city = due.award == 0;
                if (city && due.restoration.isEmpty()) continue;
                UUID recipient = city ? due.restoration.firstKey() : due.winner;
                long before = city ? economy.treasury(recipient) : balance(recipient);
                long owed = city ? due.restoration.get(recipient) : due.award;
                long paid = Math.min(Math.min(funds, owed), Long.MAX_VALUE - before);
                if (paid == 0) continue;
                book(due.loser,funds-paid);
                if (city) {
                    economy.postStateTransfer(recipient, before + paid);
                    if (paid == owed) due.restoration.remove(recipient);
                    else due.restoration.put(recipient, owed - paid);
                } else {
                    book(recipient,before+paid);
                    due.award -= paid;
                }
                changed = true;
            }
            if (!changed) return; // no available funds or a recipient has reached the balance ceiling
            outstanding.values().removeIf(d -> d.award == 0 && d.restoration.isEmpty());
        }
    }

    // A single incoming CR could otherwise circulate billions of times. Net only the funded
    // cycle of first-priority awards. Each state pays and receives the same amount.
    private static boolean offsetCycle(Map<UUID, WarDebt> first, WarDebt start) {
        var path = new HashSet<WarDebt>();
        long amount = Long.MAX_VALUE;
        for (var leg = start; leg != null && leg.award > 0; leg = first.get(leg.winner)) {
            if (!path.add(leg)) {
                if (leg != start) return false;
                for (var claim : path) claim.award -= amount;
                return true;
            }
            amount = Math.min(amount, leg.award);
        }
        return false;
    }

    public List<Entry> history(UUID state) {
        return receipts.reversed().values().stream().filter(p -> p.state.equals(state))
                .limit(12).map(Posting::entry).toList();
    }

    /** Called on the server thread only after the mayor's signature or the deciding council vote. */
    @Override public boolean transfer(UUID request, UUID state, UUID city, long amount, boolean deposit) {
        if (request == null || state == null || city == null || receipts.containsKey(request)
                || amount <= 0 || amount > 1_000_000_000L || amount > Config.ECONOMY_MAX_TRANSACTION.get()) return false;
        long delta = deposit ? amount : -amount;
        long funds = balance(state), local = economy.treasury(city);
        if(municipal.contains(state))return false;
        if (deposit ? local-protectedCityFunds(city) < amount || funds > Long.MAX_VALUE - amount
                : funds - reserved(state) < amount || local > Long.MAX_VALUE - amount || debt(state) > 0) return false;
        // The deciding vote, including a proposal submitted before the challenge, comes through here.
        var hold=holds.get(state);
        if (hold!=null) hold.amount=reserved(state);
        economy.postStateTransfer(city, local - delta);
        if (funds + delta == 0) balances.remove(state);
        else balances.put(state, funds + delta);
        repayWarDebts();
        if (hold!=null) hold.amount=reserved(state);
        receipts.put(request, new Posting(state, new Entry(city, delta, System.currentTimeMillis())));
        if (receipts.size() > LIMIT) receipts.pollFirstEntry();
        economy.setDirty();
        return true;
    }

    void save(CompoundTag root) {
        var data = new CompoundTag();
        data.putInt("Version", wars.isEmpty() ? 1 : 2);
        if(!municipal.isEmpty()){
            var cities=new ListTag();
            for(var id:municipal){var c=new CompoundTag();c.putUUID("City",id);cities.add(c);}
            data.put("Municipal",cities);
        }
        var accounts = new ListTag();
        balances.forEach((state, value) -> {
            var row = new CompoundTag();
            row.putUUID("State", state);
            row.putLong("Balance", value);
            accounts.add(row);
        });
        var log = new ListTag();
        receipts.forEach((request, posting) -> {
            var row = new CompoundTag();
            row.putUUID("Id", request);
            row.putUUID("State", posting.state);
            row.putUUID("City", posting.entry.city);
            row.putLong("Amount", posting.entry.amount);
            row.putLong("Time", posting.entry.time);
            log.add(row);
        });
        data.put("Accounts", accounts);
        data.put("Receipts", log);
        if (!wars.isEmpty()) {
            var payments = new ListTag();
            for (UUID war : wars) {
                var row = new CompoundTag();
                row.putUUID("War", war);
                var due = outstanding.get(war);
                row.putBoolean("Paid", due == null);
                if (due != null) {
                    row.putUUID("Loser", due.loser);
                    row.putUUID("Winner", due.winner);
                    row.putLong("Award", due.award);
                    var cities = new ListTag();
                    due.restoration.forEach((id, amount) -> {
                        var city = new CompoundTag();
                        city.putUUID("City", id);
                        city.putLong("Amount", amount);
                        cities.add(city);
                    });
                    row.put("Restoration", cities);
                }
                payments.add(row);
            }
            data.put("Wars", payments);
            if (!paidOutcomes.isEmpty()) {
                var results=new ListTag();
                for (CompoundTag outcome:paidOutcomes.values()) results.add(outcome.copy());
                data.put("PaidOutcomes",results);
            }
        }
        var locks=new ListTag();
        holds.forEach((state,h)->{
            var row=new CompoundTag();
            row.putUUID("State",state);
            if (h.war!=null) row.putUUID("War",h.war);
            row.putLong("Until",h.until);
            row.putLong("Amount",reserved(state));
            locks.add(row);
        });
        if(!locks.isEmpty()) data.put("Defence",locks);
        root.put("StateTreasuries", data);
    }

    void load(CompoundTag root) {
        if (!root.contains("StateTreasuries")) return;
        var data = root.getCompound("StateTreasuries");
        int version = data.getInt("Version");
        if ((version != 1 && version != 2) || !(data.get("Accounts") instanceof ListTag accounts)
                || !(data.get("Receipts") instanceof ListTag log) || log.size() > LIMIT)
            throw new IllegalStateException("Unsupported state treasury storage");
        for (var item : accounts) {
            if (!(item instanceof CompoundTag row) || !row.contains("Balance", Tag.TAG_LONG)
                    || row.getLong("Balance") <= 0 || balances.putIfAbsent(row.getUUID("State"), row.getLong("Balance")) != null)
                throw new IllegalStateException("Invalid state treasury");
        }
        if(data.contains("Municipal") && !(data.get("Municipal") instanceof ListTag))
            throw new IllegalStateException("Invalid city war treasuries");
        for(var item:data.getList("Municipal",Tag.TAG_COMPOUND)){
            var id=((CompoundTag)item).getUUID("City");
            if(balances.containsKey(id) || !municipal.add(id))throw new IllegalStateException("Duplicate municipal account");
        }
        if(data.contains("Defence") && !(data.get("Defence") instanceof ListTag))
            throw new IllegalStateException("Invalid defence reserve list");
        for(var item:data.getList("Defence",Tag.TAG_COMPOUND)) {
            var row=(CompoundTag)item;
            var state=row.getUUID("State");
            var h=new Hold();
            h.war=row.hasUUID("War")?row.getUUID("War"):null;
            h.until=row.getLong("Until");
            h.amount=row.getLong("Amount");
            if(h.until<0 || h.war==null && h.until==0 || h.amount<0 || h.amount>balance(state)
                    || holds.putIfAbsent(state,h)!=null) throw new IllegalStateException("Invalid defence reserve");
        }
        for (var item : log) {
            if (!(item instanceof CompoundTag row) || !row.contains("Amount", Tag.TAG_LONG)
                    || row.getLong("Amount") == 0 || row.getLong("Time") <= 0)
                throw new IllegalStateException("Invalid state receipt");
            var entry = new Entry(row.getUUID("City"), row.getLong("Amount"), row.getLong("Time"));
            if (receipts.putIfAbsent(row.getUUID("Id"), new Posting(row.getUUID("State"), entry)) != null)
                throw new IllegalStateException("Duplicate state receipt");
        }
        if (version == 1 && !data.contains("Wars")) return;
        if (version != 2 || !(data.get("Wars") instanceof ListTag payments) || payments.isEmpty())
            throw new IllegalStateException("Missing war receipts");
        var totals = new HashMap<UUID, Long>();
        for (var item : payments) {
            if (!(item instanceof CompoundTag row) || !row.hasUUID("War") || !row.contains("Paid", Tag.TAG_BYTE)
                    || !wars.add(row.getUUID("War"))) throw new IllegalStateException("Invalid war receipt");
            if (row.getBoolean("Paid")) {
                if (row.size() != 2 || row.getByte("Paid") != 1) throw new IllegalStateException("Invalid paid war receipt");
                continue;
            }
            if (!row.hasUUID("Loser") || !row.hasUUID("Winner") || !row.contains("Award", Tag.TAG_LONG)
                    || !(row.get("Restoration") instanceof ListTag cities)) throw new IllegalStateException("Invalid war debt");
            var restoration = new HashMap<UUID, Long>();
            for (var city : cities) {
                if (!(city instanceof CompoundTag entry) || !entry.hasUUID("City") || !entry.contains("Amount", Tag.TAG_LONG)
                        || entry.getLong("Amount") <= 0 || restoration.put(entry.getUUID("City"), entry.getLong("Amount")) != null)
                    throw new IllegalStateException("Invalid restoration debt");
            }
            var due = new WarDebt(row.getUUID("Loser"), row.getUUID("Winner"), row.getLong("Award"), restoration);
            if (due.remaining() == 0) throw new IllegalStateException("Missing outstanding debt");
            totals.merge(due.loser, due.remaining(), Math::addExact);
            outstanding.put(row.getUUID("War"), due);
        }
        if (data.contains("PaidOutcomes")) {
            if (!(data.get("PaidOutcomes") instanceof ListTag saved) || saved.size()>wars.size())
                throw new IllegalStateException("Invalid war outcomes");
            for (Tag item:saved) {
                if (!(item instanceof CompoundTag outcome) || !outcome.hasUUID("Id")
                        || !warProcessed(outcome.getUUID("Id")) || !"FINISHED".equals(outcome.getString("Phase"))
                        || paidOutcomes.putIfAbsent(outcome.getUUID("Id"),outcome.copy())!=null)
                    throw new IllegalStateException("Invalid paid war outcome");
            }
        }
    }
}
