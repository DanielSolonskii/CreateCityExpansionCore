package com.example.examplemod.cargo.center;

import com.example.examplemod.economy.EconomyManager;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.*;

import static com.example.examplemod.cargo.center.AirdropRules.*;
import static com.example.examplemod.cargo.center.MasterCityTradeService.book;

@EventBusSubscriber(modid="createcityexpansioncore")
final class MasterAirdrop {
    private MasterAirdrop() {}

    static MasterStore.Quote quote(ServerPlayer player,ListTag lines,CompoundTag reply) {
        var level = player.serverLevel();
        var server = level.getServer();
        var b = book(server);
        if (b.binding()==null || player.isSpectator()) throw new IllegalArgumentException("master_paused");
        var pos = player.blockPosition();
        if (!safe(level,pos)) throw new IllegalArgumentException("air_sky");
        for (var previous : b.store.orders.sequencedValues().reversed()) {
            if (!previous.getBoolean("Air") || !player.getUUID().equals(previous.getUUID("Buyer"))) continue;
            if (!previous.getBoolean("Closed")) throw new IllegalArgumentException("air_active");
            if (!previous.getBoolean("Refunded") && b.now()-previous.getLong("Created") < COOLDOWN)
                throw new IllegalArgumentException("air_cooldown");
            break;
        }
        var rules = MasterStorePrices.rules(b);
        var cart = new ListTag();
        var cargo = new ListTag();
        var seen = new HashSet<String>();
        int slots = 0;
        long goods = 0;
        for (Tag raw : lines) {
            var line = (CompoundTag)raw;
            String id = line.getString("Id");
            int count = line.getInt("Quantity");
            var product = MasterCityCatalog.find(server,id);
            if (!seen.add(id) || count<1 || count>4096 || product==null || !id.equals(product.id())
                    || MasterCityCatalog.prohibited(product.stack())) throw new IllegalArgumentException("master_cart_invalid");
            var item = product.stack();
            slots += slots(count,item.getMaxStackSize());
            if (slots>CAPACITY) throw new IllegalArgumentException("air_full");
            var policy = rules.get(id);
            if (count>b.importRoom(policy,id)) throw new IllegalArgumentException("master_item_quota");
            long price = MasterStorePrices.quote(b,product,policy).ask();
            goods = Math.addExact(goods,Math.multiplyExact(price,count));
            var row = new CompoundTag();
            row.putString("Id",id);
            row.putString("Name",product.name());
            row.putInt("Quantity",count);
            row.putLong("Price",price);
            row.putInt("Import",count);
            cart.add(row);
            for (int left=count; left>0; left-=item.getMaxStackSize())
                cargo.add(item.copyWithCount(Math.min(left,item.getMaxStackSize())).save(server.registryAccess()));
        }
        long total = Math.addExact(goods,fee(goods));
        if (total>b.maximum()) throw new IllegalArgumentException("master_transaction_limit");
        var order = new CompoundTag();
        order.putBoolean("Air",true);
        order.putUUID("Buyer",player.getUUID());
        order.putUUID("City",b.binding().city());
        order.putLong("Origin",pos.asLong());
        order.putString("Dimension",level.dimension().location().toString());
        order.putString("Destination",pos.toShortString()+" · "+level.dimension().location().getPath());
        order.put("Cart",cart);
        order.put("Cargo",cargo);
        order.putLong("Total",total);
        reply.putBoolean("Air",true);
        reply.putString("Destination",order.getString("Destination"));
        reply.put("Rows",cart.copy());
        reply.putLong("Total",total);
        reply.putLong("Goods",goods);
        reply.putLong("Transport",fee(goods));
        reply.putLong("EtaSeconds",ETA/1000);
        return new MasterStore.Quote(UUID.randomUUID(),server.overworld().getGameTime()+1200,order,List.of());
    }

    // Called immediately after server-side re-quote on the same thread. Reserve the full import quota.
    static void reserve(MinecraftServer server,CompoundTag order) {
        var b = book(server);
        var buyer = OwnerRef.player(order.getUUID("Buyer"));
        var rules = MasterStorePrices.rules(b);
        if (b.store.airborne.size()>=128) throw new IllegalArgumentException("master_store_busy");
        if (!EconomyManager.get(server.overworld()).accounts().debit(buyer,order.getLong("Total")))
            throw new IllegalArgumentException("insufficient_cr");
        order.putLong("ImportDay",b.period());
        for (Tag raw : order.getList("Cart",Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)raw;
            String id = row.getString("Id");
            var policy = rules.get(id);
            if (policy!=null && policy.direction()!=MasterCityTradeBook.Direction.EXPORT)
                row.putUUID("ImportPolicy",policy.id());
            b.chargeImport(policy,id,row.getInt("Quantity"));
        }
        b.store.add(order);
        b.note(buyer.id(),"AIRDROP",order.getUUID("Id")+" / "+order.getLong("Total")+" CR");
    }

    private static boolean safe(ServerLevel level,BlockPos pos) {
        return !level.dimensionType().hasCeiling() && level.hasChunkAt(pos)
                && level.getWorldBorder().isWithinBounds(pos) && pos.getY()+5<level.getMaxBuildHeight()
                && level.getHeight(Heightmap.Types.MOTION_BLOCKING,pos.getX(),pos.getZ())==pos.getY()
                && level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                && level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir();
    }

    private static long remaining(CompoundTag order) {
        return order.getLong("Created")+ETA-System.currentTimeMillis();
    }

    // The wall clock schedules dispatch. Only simulated entity ticks move the crate:
    // a delayed spawn or an unloaded chunk must not consume the parachute animation.
    private static final int MILLIS_PER_TICK = 50;
    private static final int FLIGHT_TICKS = Math.toIntExact(DESCENT/MILLIS_PER_TICK);

    private static int progress(CompoundTag order) {
        return order.getBoolean("Landed") ? FLIGHT_TICKS : Math.clamp(order.getInt("FlightTicks"),0,FLIGHT_TICKS);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        if (server.getTickCount()%10!=0) return;
        var store = book(server).store;
        for (UUID id : List.copyOf(store.airborne)) {
            var order = store.orders.get(id);
            var level = server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(order.getString("Dimension"))));
            var pos = BlockPos.of(order.getLong("Origin"));
            if (level==null || !level.hasChunkAt(pos) || level.getEntity(id)!=null) continue;
            int elapsed = progress(order);
            long left = elapsed==0 ? remaining(order) : 0;
            if (left>30_000) continue;
            if (left>DESCENT) {
                level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,pos.getX()+.5,pos.getY()+.2,pos.getZ()+.5,3,.1,.2,.1,.015);
                if (left<=15_000 && !order.getBoolean("Signal")) {
                    order.putBoolean("Signal",true);
                    level.playSound(null,pos,SoundEvents.ELYTRA_FLYING,SoundSource.BLOCKS,3,.6f);
                }
                continue;
            }
            var crate = new AirdropCrate(AirdropCrate.type,level);
            crate.setUUID(id);
            position(crate,pos,elapsed);
            if (order.getBoolean("Landed")) crate.land();
            if (level.addFreshEntity(crate) && elapsed==0) {
                var buyer = server.getPlayerList().getPlayer(order.getUUID("Buyer"));
                if (buyer!=null && buyer.serverLevel()==level)
                    buyer.displayClientMessage(Component.translatable("ccec.center.store.air_incoming",pos.toShortString()),true);
            }
        }
    }

    private static void position(AirdropCrate crate,BlockPos pos,int elapsed) {
        double height = Math.clamp(crate.level().getMaxBuildHeight()-pos.getY()-5,0,80);
        double offset = altitude(DESCENT-(long)elapsed*MILLIS_PER_TICK)*height/80;
        crate.setPos(pos.getX()+.5,pos.getY()+offset,pos.getZ()+.5);
    }

    static void update(AirdropCrate crate) {
        var level = (ServerLevel)crate.level();
        var server = level.getServer();
        var b = book(server);
        var order = b.store.orders.get(crate.getUUID());
        if (order==null || order.getBoolean("Closed")) { crate.discard(); return; }
        var pos = BlockPos.of(order.getLong("Origin"));
        if (!crate.flying()) return;
        int elapsed = Math.min(FLIGHT_TICKS,progress(order)+1);
        order.putInt("FlightTicks",elapsed);
        b.changed();
        position(crate,pos,elapsed);
        if (elapsed<FLIGHT_TICKS) return;
        if (!order.getBoolean("Landed")) {
            var origin = pos;
            var landing = BlockPos.withinManhattanStream(origin,8,2,8)
                    .filter(p -> p.distSqr(origin)<=64 && safe(level,p))
                    .filter(p -> level.getEntitiesOfClass(AirdropCrate.class,new net.minecraft.world.phys.AABB(p),
                            other -> other!=crate && !other.flying()).isEmpty())
                    .findFirst().map(BlockPos::immutable);
            if (landing.isEmpty()) {
                var accounts = EconomyManager.get(server.overworld()).accounts();
                var buyer = OwnerRef.player(order.getUUID("Buyer"));
                long total = order.getLong("Total");
                if (!accounts.canCredit(buyer,total)) return;
                accounts.credit(buyer,total);
                for (Tag raw : order.getList("Cart",Tag.TAG_COMPOUND)) {
                    var row = (CompoundTag)raw;
                    b.releaseAirImport(order.getLong("ImportDay"),
                            row.hasUUID("ImportPolicy") ? row.getUUID("ImportPolicy") : null,
                            row.getString("Id"),row.getInt("Quantity"));
                }
                order.putBoolean("Refunded",true);
                order.remove("Cargo");
                b.store.finish(crate.getUUID());
                b.changed();
                crate.discard();
                return;
            }
            pos = landing.get();
            order.putLong("Origin",pos.asLong());
            order.putString("Destination",pos.toShortString()+" · "+level.dimension().location().getPath());
            position(crate,pos,FLIGHT_TICKS);
            b.importSale(order.getLong("Total"));
            for (Tag raw : order.getList("Cart",Tag.TAG_COMPOUND)) {
                var row = (CompoundTag)raw;
                b.imported(row.getInt("Quantity"));
                b.store.volume(row.getString("Id"),row.getInt("Quantity"),System.currentTimeMillis(),row.getLong("Price"),0);
            }
            order.putBoolean("Landed",true);
            b.changed();
            level.playSound(null,pos,SoundEvents.BARREL_CLOSE,SoundSource.BLOCKS,2,.75f);
            level.sendParticles(ParticleTypes.POOF,crate.getX(),crate.getY(),crate.getZ(),16,.5,.1,.5,.05);
        }
        crate.land();
    }

    static void collect(ServerPlayer player,AirdropCrate crate) {
        var b = book(player.serverLevel().getServer());
        var order = b.store.orders.get(crate.getUUID());
        if (order==null || order.getBoolean("Closed") || !order.getBoolean("Landed") || player.isSpectator()
                || !player.getUUID().equals(order.getUUID("Buyer")) || player.distanceToSqr(crate)>36) return;
        var cargo = order.getList("Cargo",Tag.TAG_COMPOUND);
        for (int i=cargo.size()-1;i>=0;i--) {
            var stack = ItemStack.parseOptional(player.registryAccess(),cargo.getCompound(i));
            if (stack.isEmpty()) continue;
            int before = stack.getCount();
            // Inventory.add can discard overflow in creative mode. Only offer what actually fits.
            var inventory = player.getInventory();
            while (!stack.isEmpty()) {
                int slot = inventory.getSlotWithRemainingSpace(stack);
                if (slot<0) slot = inventory.getFreeSlot();
                if (slot<0) break;
                int available = inventory.getMaxStackSize(stack)-inventory.getItem(slot).getCount();
                if (available<=0) break;
                var part = stack.copyWithCount(Math.min(stack.getCount(),available));
                int amount = part.getCount();
                inventory.add(slot,part);
                if (part.getCount()==amount) break;
                stack.shrink(amount-part.getCount());
            }
            order.putInt("Delivered",order.getInt("Delivered")+before-stack.getCount());
            if (stack.isEmpty()) cargo.remove(i);
            else cargo.set(i,stack.save(player.registryAccess()));
        }
        player.containerMenu.broadcastChanges();
        if (cargo.isEmpty()) {
            b.store.finish(crate.getUUID());
            crate.discard();
        } else player.displayClientMessage(Component.translatable("ccec.center.store.air_space"),true);
        b.changed();
    }
}
