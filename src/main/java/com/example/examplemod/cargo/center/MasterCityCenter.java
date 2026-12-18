package com.example.examplemod.cargo.center;

import com.example.examplemod.city.CityManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Authoritative OP editor and public contract workflow for the logistics center. */
public final class MasterCityCenter {
    private MasterCityCenter(){}
    public static boolean handles(String action){return action.startsWith("MASTER_")||action.equals("CONTRACT_SUPPLY");}
    public static CompoundTag quoteSupply(ServerPlayer actor,UUID selected,CompoundTag values){return MasterCityTradeService.quoteSupply(actor,selected,values);}
    public static CompoundTag snapshot(ServerPlayer actor, CompoundTag q) {
        boolean admin = q.getString("Section").equals("master_city");
        if (admin) MasterCityTradeService.requireOp(actor);
        var s = actor.getServer();
        MasterCityTradeService.clock(s);
        var b = MasterCityTradeService.book(s);
        String focus = q.getString("Focus");
        if ("MARKET_BOARD".equals(focus) || admin && "MARKET_CONFIG".equals(focus))
            return MasterExchangeView.view(actor,b,q,admin);
        var data = new CompoundTag();
        data.putString("Section", admin ? "master_city" : "trade_contracts");
        var ledger = admin && "ARCHIVE".equals(focus) ? MasterLedgerPage.read(b,q) : null;
        var all = new ArrayList<CompoundTag>();
        var choices = new CompoundTag();
        if (admin && ledger == null) {
            var warehouses = new ListTag();
            for (var w : CargoWarehouseRegistry.get(s).all()) {
                var owner = CargoWarehouseRegistry.access(s, w).owner();
                if (owner.kind() != OwnerRef.Kind.CITY || !owner.available(s)) continue;
                // Keep both IDs in one choice so a changed owner cannot silently rebind the city.
                option(warehouses, owner.id() + "/" + w.id(), owner.name(s) + " · " + w.name());
            }
            choices.put("MasterWarehouses", warehouses);
        }
        if(admin){var row=row(MasterCityTradeService.stable("settings"),"master_settings","Внешняя торговля Моржеграда",b.enabled()?"CONFIGURED":"DISABLED","Сутки: Europe/Minsk · осталось "+b.remainingBudget()+" CR");row.putBoolean("Enabled",b.enabled());row.putString("Budget",Long.toString(b.dailyBudget()));var details=new ListTag();detail(details,"Суточный бюджет",b.dailyBudget()+" CR");detail(details,"Выделено контрактам",b.allocated()+" CR");detail(details,"Доступно для новых контрактов",b.remainingBudget()+" CR");detail(details,"В ограниченном счёте",b.balance()+" CR");detail(details,"Оплачено по поставкам",b.paid()+" CR");detail(details,"Возвращено в escrow",b.refunded()+" CR");detail(details,"Выведено продажами импорта",b.importRevenue()+" CR");detail(details,"Создано импортом",Long.toString(b.createdUnits()));detail(details,"Физически принято по контрактам",Long.toString(b.receivedUnits()));if(b.binding()!=null){var city=CityManager.get(s.overworld()).getCity(b.binding().city());detail(details,"Город",city==null?"Удалён":city.getName());detail(details,"Склад",CargoWarehouseRegistry.get(s).find(b.binding().warehouse()).map(CargoWarehouseRegistry.Warehouse::name).orElse("Удалён"));row.put("Location",b.binding().buffer().save());try{MasterCityTradeService.warehouse(s);var buffer=MasterCityTradeService.buffer(s);detail(details,"Таможенный буфер",buffer.buffer().locked()?"Заблокирован до сверки партии":"Доступен автоматике");}catch(IllegalArgumentException invalid){detail(details,"Диагностика",Objects.toString(invalid.getMessage(),"Недоступно"));}}else detail(details,"Подключение","Выберите город/склад, глядя на таможенный буфер");for(var a:b.audit().stream().skip(Math.max(0,b.audit().size()-12)).toList())detail(details,a.action(),a.detail());row.put("Facts",details);all.add(row);
            if(ledger==null) for(var p:b.policies()){var r=row(p.id(),"master_policy",p.name(),p.direction()==MasterCityTradeBook.Direction.OFF?"DISABLED":"CONFIGURED",p.direction()+" · лимит "+b.quotaUsed(p.id())+"/"+p.dailyQuota());r.merge(MasterExchangeView.editor(p));var d=new ListTag();detail(d,"Целевой/максимальный запас",p.target()+" / "+p.maximumStock());detail(d,"Закупка/продажа",p.buyPrice()+" / "+p.sellPrice()+" CR");b.market(p.id()).ifPresent(sample->{detail(d,"Входящие поставки",Integer.toString(sample.inbound()));detail(d,"Физический остаток",Integer.toString(sample.stock()));});r.put("Facts",d);all.add(r);}
            var batches = ledger==null ? b.imports() : ledger.requested().stream().map(b::importBatch).flatMap(Optional::stream).toList();
            for(var batch:batches){var r=row(batch.id(),"master_import",b.policy(batch.policy()).map(MasterCityTradeBook.Policy::name).orElse("?")+" · ×"+batch.quantity(),batch.state()==MasterCityTradeBook.ImportState.CONFIRMED?"COMPLETED":batch.state()==MasterCityTradeBook.ImportState.ABANDONED?"DISABLED":"RECONCILE","");r.putInt("Quantity",batch.quantity());r.put("Facts",importFacts(batch));r.put("Location",batch.buffer().save());all.add(r);}}
        var destination = b.binding() == null ? "" : CargoWarehouseRegistry.get(s).find(b.binding().warehouse())
                .map(CargoWarehouseRegistry.Warehouse::name).orElse("");
        var candidates = ledger!=null ? ledger.requested().stream().map(b::contract).flatMap(Optional::stream).toList()
                : admin ? b.contracts() : b.mapCandidates(128);
        var committed = b.mapCommitted(candidates);
        for (var c : candidates) {
            int remaining = Math.max(0, c.quantity() - committed.get(c.id()));
            boolean open = c.state() == MasterCityTradeBook.ContractState.OPEN && remaining > 0 && c.expires() > b.now();
            if (!admin && (!open || b.policy(c.policy()).map(p -> MasterCityCatalog.prohibited(
                    ItemStack.parseOptional(s.registryAccess(),p.item()))).orElse(true))) continue;
            var status = open ? (b.enabled() ? "QUEUED" : "DISABLED")
                    : c.state() == MasterCityTradeBook.ContractState.EXPIRED ? "EXPIRED" : "COMPLETED";
            var r = row(c.id(), "trade_contract", c.name(), status,
                    remaining + " шт. · " + c.price() + " CR/шт.");
            r.putLong("Price", c.price());
            r.putInt("Remaining", remaining);
            r.putLong("ExpiresAt", c.expires());
            r.putString("DestinationName", destination);
            if (open && !b.enabled()) r.putString("BlockedReason", "master_paused");
            b.policy(c.policy()).ifPresent(policy -> r.putString("Item", policy.item().getString("id")));
            var d = new ListTag();
            detail(d, "Физический получатель", destination.isBlank() ? "Удалён" : "Моржеград · " + destination);
            detail(d, "Оплата перевозки", "Из выделенного бюджета контракта, в пределах резерва");
            detail(d, "Срок", java.time.Instant.ofEpochMilli(c.expires()).atZone(java.time.ZoneId.of("Europe/Minsk"))
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm 'UTC+3'")));
            if (admin && q.hasUUID("Selected") && c.id().equals(q.getUUID("Selected"))) detail(d, "Остаток бюджета", b.contractAvailable(c) + " CR");
            r.put("Facts", d);
            all.add(r);
        }

        var rows = new ListTag();
        if (ledger != null) {
            data.putInt("Total",ledger.total());
            data.putInt("Page",ledger.page());
            var index=new HashMap<UUID,CompoundTag>();
            for(var r:all)index.put(r.getUUID("Id"),r);
            for(var id:ledger.ids())rows.add(index.get(id));
        } else {
            String search = q.getString("Search").strip().toLowerCase(Locale.ROOT);
            all.removeIf(r -> !r.getString("Name").toLowerCase(Locale.ROOT).contains(search)
                    && !r.getString("Item").toLowerCase(Locale.ROOT).contains(search));
            Comparator<CompoundTag> byName = Comparator.comparing(r -> r.getString("Name"), String.CASE_INSENSITIVE_ORDER);
            all.sort(admin ? byName : Comparator.<CompoundTag>comparingLong(r -> r.getLong("ExpiresAt")).thenComparing(byName));
            data.putInt("Total", all.size());
            int page = Math.clamp(q.getInt("Page"), 0, Math.max(0, (all.size() - 1) / 32));
            data.putInt("Page", page);
            rows.addAll(all.subList(page * 32, Math.min(all.size(), page * 32 + 32)));
        }
        data.put("Rows", rows);
        data.put("Choices", choices);
        CompoundTag selected = null;
        if (q.hasUUID("Selected")) for (var r : all) if (r.getUUID("Id").equals(q.getUUID("Selected"))) selected = r;
        var forms = new ListTag();
        if (admin && ledger == null) {
            CenterForms.add(forms, "MASTER_BIND", false, "Warehouse@MasterWarehouses");
            CenterForms.add(forms, "MASTER_BUDGET", false, "Budget#" + b.dailyBudget());
            CenterForms.add(forms, "MASTER_TOGGLE", false, b.enabled() ? "Enabled=false|true" : "Enabled=true|false");
            forms.getCompound(forms.size() - 1).getList("Fields", Tag.TAG_COMPOUND)
                    .getCompound(0).putString("Default", Boolean.toString(!b.enabled()));
            CenterForms.add(forms, "MASTER_RUN", false);
            if (selected == null || !selected.getString("Kind").equals("master_import")) {
                CenterForms.add(forms, "MASTER_POLICY", selected != null && selected.getString("Kind").equals("master_policy"),
                        "Name", "Item", "Direction=OFF|IMPORT|EXPORT|BOTH", "Target#0", "Maximum#4096", "Batch#64",
                        "Quota#256", "Price#1", "SellPrice#2", "DispatchFee#0", "Automatic=false|true", "Partner",
                        "DelayMinutes#60", "DurationHours#24", "Sensitivity#20");
                if (selected == null || !selected.getString("Kind").equals("master_policy")) {
                    var fields = forms.getCompound(forms.size() - 1).getList("Fields", Tag.TAG_COMPOUND);
                    var held = actor.getMainHandItem();
                    for (Tag tag : fields) {
                        var field = (CompoundTag)tag;
                        switch (field.getString("Key")) {
                            case "Name" -> field.putString("Default", held.isEmpty() ? ""
                                    : net.minecraft.util.StringUtil.truncateStringIfNecessary(held.getHoverName().getString(), 64, false));
                            case "Item" -> field.putString("Default", held.isEmpty() ? "" : "hand");
                            case "Partner" -> field.putString("Default", "Моржеград");
                        }
                    }
                }
            }
        }
        if (admin && selected!=null && selected.getString("Kind").equals("master_import")) {
                var batch = b.importBatch(selected.getUUID("Id")).orElseThrow();
                if (batch.state() == MasterCityTradeBook.ImportState.CONFIRMED)
                    CenterForms.add(forms, "MASTER_IMPORT_CLOSE", true);
                else if (batch.state()!=MasterCityTradeBook.ImportState.ABANDONED) {
                    CenterForms.add(forms, "MASTER_IMPORT_RECONCILE", true);
                    CenterForms.add(forms, "MASTER_IMPORT_ABANDON", true, "Reason");
                }
        }
        if (selected != null && selected.getString("Kind").equals("trade_contract")) {
            if (admin && b.contract(selected.getUUID("Id")).orElseThrow().state()==MasterCityTradeBook.ContractState.OPEN)
                CenterForms.add(forms, "MASTER_CONTRACT_CLOSE", true);
            if (selected.getString("Status").equals("QUEUED"))
                MasterCitySupplyPlan.prepare(actor, b, selected, choices, forms);
        }
        decorateForms(forms);
        data.put("Forms", forms);
        if (selected != null) data.put("SelectedRow", selected);
        data.putBoolean("Implemented", true);
        return data;
    }
    public static void execute(ServerPlayer actor,CompoundTag q){String action=q.getString("Action");if(action.startsWith("MASTER_"))MasterCityTradeService.requireOp(actor);if(!q.hasUUID("Request"))throw new IllegalArgumentException("master_request_required");if(!q.getBoolean("Confirmed"))throw new IllegalArgumentException("master_confirmation_required");var s=actor.getServer();MasterCityTradeService.clock(s);var b=MasterCityTradeService.book(s);var v=q.getCompound("Values");switch(action){
        case "MASTER_BIND" -> {
            String[] pair = v.getString("Warehouse").split("/", -1);
            // Legacy forms provide the two UUIDs in separate fields.
            if (pair.length == 1) MasterCityTradeService.bind(actor, id(v,"City"), id(v,"Warehouse"));
            else if (pair.length == 2) MasterCityTradeService.bind(actor, UUID.fromString(pair[0]), UUID.fromString(pair[1]));
            else throw new IllegalArgumentException("master_binding_invalid");
        }
        case "MASTER_STOREFRONT" -> MasterExchangeView.link(actor,b,v.getString("Counter"));
        case "MASTER_BUDGET"->b.configureBudget(number(v,"Budget"),actor.getUUID());
        case "MASTER_TOGGLE"->{boolean enable=Boolean.parseBoolean(v.getString("Enabled"));if(enable){MasterCityTradeService.warehouse(s);MasterCityTradeService.buffer(s);}b.enabled(enable,actor.getUUID());}
        case "MASTER_POLICY" -> {
            var existing = q.hasUUID("Selected") ? b.policy(q.getUUID("Selected")) : Optional.<MasterCityTradeBook.Policy>empty();
            if (v.contains("Editing") && Boolean.parseBoolean(v.getString("Editing")) != existing.isPresent())
                throw new IllegalArgumentException("master_policy_changed");
            if (existing.isPresent() && v.contains("Revision") && !Integer.toString(existing.get().hashCode()).equals(v.getString("Revision")))
                throw new IllegalArgumentException("master_policy_changed");
            UUID policy = existing.map(MasterCityTradeBook.Policy::id).orElseGet(() ->
                    MasterCityTradeService.stable("policy/" + actor.getUUID() + "/" + q.getUUID("Request")));
            ItemStack item;
            if (v.getString("Item").equalsIgnoreCase("hand")) {
                item = actor.getMainHandItem().copyWithCount(1);
            } else {
                var key = ResourceLocation.tryParse(v.getString("Item"));
                if (key == null || !BuiltInRegistries.ITEM.containsKey(key))
                    throw new IllegalArgumentException("master_item_unknown");
                // An edit to the price or quota must not strip item components from an existing rule.
                item = existing.filter(p -> p.item().getString("id").equals(key.toString()))
                        .map(p -> ItemStack.parseOptional(s.registryAccess(), p.item()))
                        .orElseGet(() -> new ItemStack(BuiltInRegistries.ITEM.get(key)));
            }
            if (MasterCityCatalog.prohibited(item)) throw new IllegalArgumentException("master_item_forbidden");
            var sample = (CompoundTag)item.save(s.registryAccess());
            if (existing.isEmpty()) {
                // Dormant replenishment policies are absent from the OP list but still own historical receipts.
                for (var previous : b.allPolicies()) {
                    if (b.store.automatic.contains(previous.id()) && previous.item().equals(sample)) {
                        policy = previous.id();
                        break;
                    }
                }
            }
            b.policy(new MasterCityTradeBook.Policy(policy, v.getString("Name"), sample,
                    MasterCityTradeBook.Direction.valueOf(v.getString("Direction")), integer(v,"Target"),
                    integer(v,"Maximum"), integer(v,"Batch"), integer(v,"Quota"), number(v,"Price"),
                    number(v,"SellPrice"), number(v,"DispatchFee"), Boolean.parseBoolean(v.getString("Automatic")),
                    v.getString("Partner"), Math.multiplyExact(number(v,"DelayMinutes"), 60_000),
                    Math.multiplyExact(number(v,"DurationHours"), 3_600_000),
                    v.contains("Sensitivity") ? integer(v,"Sensitivity") : existing.map(MasterCityTradeBook.Policy::sensitivity).orElse(0)), actor.getUUID());
            q.putUUID("Selected",policy);
        }
        case "MASTER_RUN"->{MasterCityTradeService.reconcile(s);MasterCityTradeService.run(s,actor.getUUID());}
        case "MASTER_CONTRACT_CLOSE"->MasterCityTradeService.closeContract(actor,q.getUUID("Selected"));
        case "MASTER_IMPORT_CLOSE"->MasterCityTradeService.closeImportListing(actor,q.getUUID("Selected"));
        case "MASTER_IMPORT_RECONCILE"->MasterCityTradeService.confirmImport(s,q.getUUID("Selected"),actor.getUUID());
        case "MASTER_IMPORT_ABANDON"->MasterCityTradeService.abandonImport(actor,q.getUUID("Selected"),v.getString("Reason"));
        case "CONTRACT_SUPPLY"->{if(!q.hasUUID("QuoteToken"))throw new IllegalArgumentException("delivery_quote_expired");MasterCityTradeService.supply(actor,q.getUUID("Selected"),v,q.getUUID("Request"),q.getUUID("QuoteToken"));}
        default->throw new IllegalArgumentException("master_action_unknown");}}
    private static ListTag importFacts(MasterCityTradeBook.ImportBatch batch){var facts=new ListTag();var state=new CompoundTag();state.putString("LabelKey","ccec.center.master.import_batch");state.putString("ValueKey","ccec.center.master.import_state."+batch.state());facts.add(state);if(!batch.problem().isBlank()){var problem=new CompoundTag();problem.putString("LabelKey","ccec.center.master.diagnostics");if(batch.problem().matches("master_[a-z_]+"))problem.putString("ValueKey","ccec.center.error."+batch.problem());else if(batch.problem().equals("physical receipt pending reconciliation"))problem.putString("ValueKey","ccec.center.master.import_waiting");else problem.putString("Value",batch.problem());facts.add(problem);}return facts;}
    private static void decorateForms(ListTag forms){for(Tag raw:forms){var form=(CompoundTag)raw;if(!form.getString("Action").equals("MASTER_POLICY"))continue;for(Tag f:form.getList("Fields",10)){var field=(CompoundTag)f;String key=field.getString("Key");field.putString("LabelKey","ccec.center.master.field."+key);field.putString("HintKey","ccec.center.master.hint."+key);if(field.getString("Kind").equals("number"))field.putLong("Min",Set.of("Target","DispatchFee","DelayMinutes","Sensitivity").contains(key)?0:1);}}}
    private static UUID id(CompoundTag t,String key){return UUID.fromString(t.getString(key));}private static long number(CompoundTag t,String key){return Long.parseLong(t.getString(key));}private static int integer(CompoundTag t,String key){return Math.toIntExact(number(t,key));}
    private static CompoundTag row(UUID id,String kind,String name,String status,String detail){var t=CenterService.row(id,name,detail,status);t.putString("Kind",kind);t.putBoolean("Manage",kind.startsWith("master_"));return t;}
    private static void option(ListTag list,String value,String name){if(list.size()>=256)return;var t=new CompoundTag();t.putString("Value",value);t.putString("Name",name);list.add(t);}
    private static void detail(ListTag list,String name,String value){var labels=Map.ofEntries(Map.entry("Суточный бюджет","daily_budget"),Map.entry("Выделено контрактам","allocated"),Map.entry("Доступно для новых контрактов","remaining_budget"),Map.entry("В ограниченном счёте","held_cash"),Map.entry("Оплачено по поставкам","paid"),Map.entry("Возвращено в escrow","refunded"),Map.entry("Выведено продажами импорта","import_sink"),Map.entry("Создано импортом","created"),Map.entry("Физически принято по контрактам","received"),Map.entry("Город","city"),Map.entry("Склад","warehouse"),Map.entry("Таможенный буфер","buffer"),Map.entry("Диагностика","diagnostics"),Map.entry("Подключение","binding"),Map.entry("Целевой/максимальный запас","target_max"),Map.entry("Закупка/продажа","bid_ask"),Map.entry("Входящие поставки","inbound"),Map.entry("Физический остаток","stock"),Map.entry("Физический получатель","receiver"),Map.entry("Оплата перевозки","freight"),Map.entry("Срок","expires"),Map.entry("Остаток бюджета","contract_budget"));var values=Map.of("Заблокирован до сверки партии","buffer_locked","Доступен автоматике","buffer_open","Склад недоступен","warehouse_unavailable","Выберите город/склад, глядя на таможенный буфер","binding_help","Склад Моржеграда; товар остаётся собственностью города","goods_stay","Из выделенного бюджета контракта, в пределах резерва","freight_budget","Удалён","deleted");var t=new CompoundTag();String key=labels.get(name);t.putString("LabelKey","ccec.center.master."+(key==null?"audit":key));if(values.containsKey(value))t.putString("ValueKey","ccec.center.master."+values.get(value));else t.putString("Value",(key==null?name+": ":"")+value);t.putInt("Icon",4);list.add(t);}
}


