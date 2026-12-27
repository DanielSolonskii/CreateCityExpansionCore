package com.example.examplemod.outpost;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.city.OutpostUsers;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("createcityexpansioncore")
@PrefixGameTestTemplate(false)
public final class OutpostGameTest {
    @GameTest(template = "auger_empty", timeoutTicks = 200)
    public static void outpostEncounters(GameTestHelper h) {
        ServerLevel world = h.getLevel();
        BlockPos origin = h.absolutePos(new BlockPos(4, 10, 7));
        boolean sable = Boolean.getBoolean("ccec.outpost.testSable");
        h.assertTrue(ModList.get().isLoaded("sable") == sable, "Unexpected Sable runtime");
        checkOutpostRules(h);
        checkOutpostStorage(h);
        checkOutpostCampaign(h, origin);
        OutpostStateCheck.verify(h);
        for (boolean spider : new boolean[]{false, true}) {
            checkPlans(h, origin, spider);
            checkModel(h, origin, spider);
            checkOutpostFight(h, origin, spider);
        }
        checkPhysics(h, sable);
        checkOutpostConquest(h,origin);
        // Let the same level continue to simulate after the local rotors have been disposed.
        h.runAfterDelay(5, () -> {
            h.assertTrue(parts(world).isEmpty(), "Outpost displays survived removal");
            h.succeed();
        });
    }

    private static void checkOutpostFight(GameTestHelper h, BlockPos origin, boolean spider) {
        var world = h.getLevel();
        var ctx = new OutpostCampaign(world);
        var site = new OutpostSite(origin, spider, false);
        for (int dx = -21; dx <= 21; dx += 14)
            for (int dz = -21; dz <= 21; dz += 14) world.getChunkAt(origin.offset(dx,0,dz));
        var player = FakePlayerFactory.get(world,new GameProfile(UUID.randomUUID(), "Practice"));
        player.setPos(origin.getX()-8.5,origin.getY()+2,origin.getZ()+.5);
        player.setInvulnerable(true);
        var observer = FakePlayerFactory.get(world,new GameProfile(UUID.randomUUID(), "Spectator"));
        var battle = new OutpostBattle(world,site,null,null,5,player);
        ctx.data.battles.put(site,battle);
        try {
            h.assertTrue(!battle.hit(player,100), "Damage before exposure");
            h.assertTrue(battle.join(ctx,observer).contains("не участник"), "Bystander could join training");
            if (spider) {
                for (int t = 1; t <= 76; t++) battle.tick(ctx);
            } else {
                checkKnightGait(h,ctx,battle);
            }
            h.assertTrue(ctx.data.battles.containsKey(site), "Training unexpectedly aborted");
            if (spider) {
                h.assertTrue(battle.interact(player,0).contains("Страховка"), "Winch did not prevent reversal");
                h.assertTrue(battle.interact(player,2).contains("вагонетка"), "Cart not armed");
                h.assertTrue(battle.interact(player,0).contains("Реверс"), "Reversal failed");
            }
            for (int t = 0; t < 18; t++) battle.tick(ctx);
            var weakSpot = parts(world).stream().filter(OutpostTarget.class::isInstance).findFirst().orElseThrow();
            if (!spider) {
                var body = knightJoint(parts(world), "ccec_body");
                double yaw = Math.toRadians(body.getYRot());
                double dx = weakSpot.getX() - body.getX(), dz = weakSpot.getZ() - body.getZ();
                double forward = dz * Math.cos(yaw) - dx * Math.sin(yaw);
                double sideways = dx * Math.cos(yaw) + dz * Math.sin(yaw);
                h.assertTrue(forward > .5 && forward < 3 && Math.abs(sideways) < .8,
                        "Knight target missed the front of the chest: " + forward + ", " + sideways);

                // Skip an entire damage window. The same knight must close up and expose a fresh hitbox.
                for (int t = 0; t < 160; t++) battle.tick(ctx);
                h.assertTrue(weakSpot.isRemoved() && parts(world).stream().noneMatch(OutpostTarget.class::isInstance)
                        && !battle.hit(player,16), "Knight stayed vulnerable after closing the shield");
                for (int t = 0; t < 260; t++) battle.tick(ctx);
                var targets = parts(world).stream().filter(OutpostTarget.class::isInstance).toList();
                h.assertTrue(!body.isRemoved() && targets.size() == 1, "Knight failed to reopen after a missed attack");
                weakSpot = targets.getFirst();
            }
            h.assertTrue(weakSpot.isPickable() && weakSpot.canBeHitByProjectile() && !weakSpot.shouldBeSaved()
                    && weakSpot.getBoundingBox().getXsize() > 2.5 && weakSpot.getBoundingBox().getYsize() > 2.5,
                    "Invalid boss hitbox " + weakSpot.getBoundingBox());
            h.assertTrue(!weakSpot.hurt(world.damageSources().playerAttack(observer),10), "Bystander dealt damage");
            for (int i = 0; i < 15; i++) {
                h.assertTrue(weakSpot.hurt(world.damageSources().playerAttack(player),16), "Legitimate strike ignored " + i);
                h.assertTrue(!weakSpot.hurt(world.damageSources().playerAttack(player),16), "Duplicate damage");
                if (!weakSpot.isRemoved()) for (int tick = 0; tick < 8; tick++) battle.tick(ctx);
            }
            battle.tick(ctx);
            h.assertTrue(!ctx.data.battles.containsKey(site) && parts(world).isEmpty()
                    && !site.occupied() && site.captures == 0, "Training granted land or leaked the boss");
        } finally {
            if (ctx.data.battles.remove(site) != null) battle.close();
        }
    }

    private static Display.BlockDisplay knightJoint(List<Entity> displays, String tag) {
        return displays.stream().filter(Display.BlockDisplay.class::isInstance)
                .filter(p -> p.getTags().contains(tag)).map(Display.BlockDisplay.class::cast)
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing knight joint " + tag));
    }

    private static void checkKnightGait(GameTestHelper h, OutpostCampaign ctx, OutpostBattle battle) {
        // Keep the original display references to catch respawns as well as static poses.
        var displays = parts(ctx.world);
        var body = knightJoint(displays, "ccec_body");
        var helm = knightJoint(displays, "ccec_helm");
        var boot0 = knightJoint(displays, "ccec_boot0");
        var boot1 = knightJoint(displays, "ccec_boot1");
        var shin0 = knightJoint(displays, "ccec_shin0");
        var shin1 = knightJoint(displays, "ccec_shin1");
        knightJoint(displays, "ccec_right_arm");
        knightJoint(displays, "ccec_left_arm");
        double minX = body.getX(), maxX = minX, minZ = body.getZ(), maxZ = minZ;
        float yaw = body.getYRot(), headYaw = helm.getYRot(), headPitch = helm.getXRot();
        float start0 = shin0.getXRot(), start1 = shin1.getXRot();
        boolean turning = false, looking = false, independent = false;
        boolean lift0 = false, lift1 = false, bend0 = false, bend1 = false;
        boolean moved0 = false, moved1 = false;
        for (int tick = 1; tick <= 260; tick++) {
            battle.tick(ctx);
            minX = Math.min(minX, body.getX());
            maxX = Math.max(maxX, body.getX());
            minZ = Math.min(minZ, body.getZ());
            maxZ = Math.max(maxZ, body.getZ());
            float turn = Mth.wrapDegrees(body.getYRot() - yaw);
            float look = Mth.wrapDegrees(helm.getYRot() - headYaw);
            float nod = Mth.wrapDegrees(helm.getXRot() - headPitch);
            turning |= Math.abs(turn) > 5;
            looking |= Math.abs(look) > 3 || Math.abs(nod) > 3;
            independent |= Math.abs(Mth.wrapDegrees(look - turn)) > 3 || Math.abs(nod) > 3;
            double rise = boot0.getY() - boot1.getY();
            float flex = Mth.wrapDegrees(shin0.getXRot() - shin1.getXRot());
            lift0 |= rise > .05;
            lift1 |= rise < -.05;
            bend0 |= flex > 3;
            bend1 |= flex < -3;
            moved0 |= Math.abs(Mth.wrapDegrees(shin0.getXRot() - start0)) > 3;
            moved1 |= Math.abs(Mth.wrapDegrees(shin1.getXRot() - start1)) > 3;
            if (tick == 180 || tick == 259)
                h.assertTrue(parts(ctx.world).stream().noneMatch(OutpostTarget.class::isInstance),
                        "Knight opened before the second reflected shot");
        }
        h.assertTrue(maxX - minX >= 3 && maxZ - minZ >= 5,
                "Knight travel X/Z: " + (maxX - minX) + "/" + (maxZ - minZ));
        h.assertTrue(turning && looking && independent, "Knight did not turn and aim independently");
        h.assertTrue(lift0 && lift1 && moved0 && moved1 && bend0 && bend1,
                "Knight must lift both feet and alternate knee flexion");
        h.assertTrue(displays.stream().noneMatch(Entity::isRemoved), "Knight respawned during attack transitions");
    }

    private static net.minecraft.server.level.ServerPlayer mayor(ServerLevel world,String name) {
        // A simulated server player with a packet sink. Full login would ask unrelated mods
        // to negotiate client payloads with the headless GameTest server.
        var profile = new GameProfile(UUID.randomUUID(),name);
        var player = new net.minecraft.server.level.ServerPlayer(world.getServer(),world,profile,
                net.minecraft.server.level.ClientInformation.createDefault());
        player.connection = new net.minecraft.server.network.ServerGamePacketListenerImpl(world.getServer(),
                new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),player,
                net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false)) {
            // Tracking the other mayor queries negotiated payloads. This player has no Netty transport.
            @Override public boolean hasChannel(net.minecraft.resources.ResourceLocation payloadId) { return false; }
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet) {}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,net.minecraft.network.PacketSendListener listener) {}
        };
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        player.setInvulnerable(true);
        return player;
    }

    private static void checkOutpostConquest(GameTestHelper h, BlockPos near) {
        var world = h.getLevel();
        var ctx = new OutpostCampaign(world);
        var player = mayor(world,"OutpostMayor");
        h.assertTrue(world.getServer().getCommands().getDispatcher().getRoot().getChild("outpost") != null,
                "Outpost commands not registered");
        var city = ctx.cities.createCity("Foundry",player.getUUID(),world.dimension().location(),new BlockPos(91551,72,91851));
        h.assertTrue(city != null && ctx.fighter(player), "No eligible mayor");
        var plot = OutpostData.plot(near);
        var origin = new BlockPos(plot.centerX(),150,plot.centerZ());
        for (int dx = -21; dx <= 21; dx += 14)
            for (int dz = -21; dz <= 21; dz += 14) world.getChunkAt(origin.offset(dx,0,dz));
        player.setPos(origin.getX()+.5,144,origin.getZ()+.5);
        world.addNewPlayer(player);
        world.setBlockAndUpdate(origin,Blocks.GLASS.defaultBlockState());
        OutpostInstallation.run(player,ctx.data,false,false,true);
        h.assertTrue(!ctx.data.sites.containsKey(plot) && world.getBlockState(origin).is(Blocks.GLASS),
                "Placement overwrote an obstruction");
        world.removeBlock(origin,false);
        String result = OutpostInstallation.run(player,ctx.data,false,false,true);
        var site = ctx.data.sites.get(plot);
        h.assertTrue(site != null && world.getBlockState(site.core()).is(Blocks.LODESTONE)
                && !ctx.cities.isPlotFree(plot),"Installation failed " + result);
        OutpostDirector.refresh(ctx,site);
        h.assertTrue(!parts(world).isEmpty(), "Resident not visible");
        result = ctx.launch(player,site,false,0);
        var battle = ctx.data.battles.get(site);
        h.assertTrue(battle != null, "Mayor could not launch " + result);
        player.setPos(origin.getX()-8.5,152,origin.getZ()+.5);
        for (int t = 0; t < 152; t++) battle.tick(ctx);
        var target = parts(world).stream().filter(OutpostTarget.class::isInstance).findFirst().orElseThrow();
        for (int t=0;t<7;t++) {
            h.assertTrue(target.hurt(world.damageSources().playerAttack(player),16),"No damage");
            if (t<6) for (int n=0;n<8;n++) battle.tick(ctx);
        }
        player.setPos(origin.getX()+.5,151,origin.getZ()+9.5);
        for (int t=1;t<OutpostRules.HOLD;t++) battle.tick(ctx);
        h.assertTrue(!site.occupied(),"Early conquest");
        battle.tick(ctx);
        h.assertTrue(site.own(city.getId(),null) && site.captures == 1 && ctx.data.battles.isEmpty(),
                "Conquest did not transfer to the city");
        for (int i=1;i<=4;i++) {
            player.getInventory().add(new ItemStack(Items.IRON_INGOT,16*i));
            player.getInventory().add(new ItemStack(Items.COAL,8*i));
            OutpostCommands.use(player,"upgrade",0);
            h.assertTrue(site.level == i+1, "Upgrade failed");
        }
        player.getInventory().add(new ItemStack(Items.IRON_INGOT,24));
        OutpostCommands.use(player,"a",0);
        OutpostCommands.use(player,"b",0);
        h.assertTrue(site.active(1) && site.active(2),"Modules were not installed");
        var rival = mayor(world,"OutpostRival");
        var second = ctx.cities.createCity("Quarry",rival.getUUID(),world.dimension().location(),new BlockPos(94451,72,94451));
        rival.setPos(origin.getX()+.5,151,origin.getZ()+9.5);
        world.addNewPlayer(rival);
        rival.getInventory().add(new ItemStack(Items.IRON_INGOT,8));
        OutpostCommands.use(rival,"challenge",0);
        h.assertTrue(site.challenger == null && rival.getInventory().countItem(Items.IRON_INGOT)==8, "Violated post-capture truce");
        site.protectedUntil = 0;
        OutpostCommands.use(rival,"challenge",0);
        OutpostCommands.use(rival,"attack",0);
        OutpostCommands.use(player,"unfit",0);
        h.assertTrue(site.challenger.equals(second.getId()) && site.active(1) && site.active(2)
                && ctx.data.battles.isEmpty(), "Loadout changed or attack started early");
        site.opens = ctx.now;
        OutpostCommands.use(rival,"attack",0);
        var rematch = ctx.data.battles.get(site);
        h.assertTrue(rematch != null && rematch.tier == 5 && !rematch.practice, "Rematch lost previous upgrades");
        OutpostCommands.use(player,"join",0);
        h.assertTrue(rematch.defenders.contains(player),"Garrison cannot join");
        rival.setPos(origin.getX()-8.5,152,origin.getZ()+.5);
        for (int t=0;t<280;t++) rematch.tick(ctx);
        var weak = parts(world).stream().filter(OutpostTarget.class::isInstance).findFirst().orElseThrow();
        h.assertTrue(!weak.hurt(world.damageSources().playerAttack(player),16),"Garrison could hit own boss");
        for (int t=0;t<15;t++) {
            h.assertTrue(weak.hurt(world.damageSources().playerAttack(rival),16),"Rematch strike failed");
            if (t<14) for (int n=0;n<8;n++) rematch.tick(ctx);
        }
        rival.setPos(origin.getX()+.5,151,origin.getZ()+9.5);
        for (int t=0;t<40;t++) rematch.tick(ctx);
        player.setPos(origin.getX()+.5,151,origin.getZ()+15.5);
        for (int t=1;t<OutpostRules.HOLD;t++) rematch.tick(ctx);
        h.assertTrue(site.garrison.equals(city.getId()),"Contested hold did not pause");
        rematch.tick(ctx);
        h.assertTrue(site.garrison.equals(second.getId()) && site.level==5 && site.damaged==3 && site.captures==2,
                "Rematch did not transfer the upgraded fort");
        OutpostDirector.clear(ctx.data,site);
        h.assertTrue(parts(world).isEmpty(), "Resident left behind");
        world.removePlayerImmediately(rival, Entity.RemovalReason.DISCARDED);
        world.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
    }

    private static void checkPlans(GameTestHelper h, BlockPos origin, boolean spider) {
        var standard = OutpostArena.plan(origin, spider, false);
        var alternate = OutpostArena.plan(origin, spider, true);
        h.assertTrue(!standard.equals(alternate), "No difference between arena variants");
        for (var plan : List.of(standard, alternate)) {
            h.assertTrue(plan.size() > 500, "Incomplete arena");
            h.assertTrue(Blocks.LODESTONE.defaultBlockState().equals(plan.get(origin.offset(0, 0, 9))), "Core");
            for (int x : new int[]{-9, 9}) {
                for (int z : new int[]{0, 9}) {
                    var control = plan.get(origin.offset(x, 1, z));
                    h.assertTrue(control != null && control.is(spider ? Blocks.WAXED_COPPER_BLOCK : Blocks.GOLD_BLOCK),
                            "Missing control at " + x + ", " + z);
                    h.assertTrue(!plan.containsKey(origin.offset(x, 2, z)), "Control covered");
                }
            }
            for (BlockPos p : plan.keySet()) {
                int x = Math.abs(p.getX() - origin.getX());
                int y = p.getY() - origin.getY();
                int z = p.getZ() - origin.getZ();
                h.assertTrue(x <= 21 && Math.abs(z) <= 21 && y >= -6 && y <= 21, "Arena outside its guard");
                h.assertTrue(x > 7 || z < -10 || z > -1 || y < 1 || y > 12, "Blocked boss path");
            }
        }
    }

    private static void checkOutpostRules(GameTestHelper h) {
        var site = new OutpostSite(new BlockPos(-25, 80, 25), false, false);
        UUID city = UUID.randomUUID(), rival = UUID.randomUUID(), country = UUID.randomUUID();
        h.assertTrue(!OutpostRules.eligible(site, null, null, 0)
                && OutpostRules.eligible(site, city, null, 0), "Neutral assault eligibility");
        site.capture(city, null, 100, "Founders");
        h.assertTrue(site.protectedUntil == 100 + 48 * OutpostRules.HOUR, "Capture truce");
        site.challenger = rival;
        site.challengerState = country;
        site.opens = site.protectedUntil + OutpostRules.NOTICE;
        site.closes = site.opens + OutpostRules.HOUR;
        h.assertTrue(!OutpostRules.eligible(site, rival, country, site.opens - 1)
                && OutpostRules.eligible(site, rival, country, site.opens)
                && !OutpostRules.eligible(site, rival, null, site.opens)
                && !OutpostRules.eligible(site, rival, country, site.closes), "Challenge boundaries");
        h.assertTrue(OutpostRules.progress(55, false, false) == 0
                && OutpostRules.progress(55, true, true) == 55
                && OutpostRules.progress(55, true, false) == 56
                && OutpostRules.progress(1200, true, false) == 1200, "Hold reset, pause and cap");
        h.assertTrue(OutpostRules.DEADLINE == 36000 && OutpostRules.PARTY == 5
                && OutpostRules.health(1, 0) == 100
                && OutpostRules.health(5, 6) == OutpostRules.health(5, 5), "Time and party limits");
        h.assertTrue(OutpostRules.installCost(site, 1) < 0 && OutpostRules.slots(2) == 1
                && OutpostRules.slots(3) == 1 && OutpostRules.slots(4) == 2, "Module progression");
        site.supplies = 1;
        site.nextBatch = 200;
        site.produce(200);
        h.assertTrue(site.localStock == 10 && site.nationalStock == 0, "Independent income");
        site.capture(rival, country, site.opens, "Rival");
        h.assertTrue(site.localStock == 0 && site.challenger == null && site.opens == 0
                && site.own(city, country) && !site.own(rival, null), "State takes ownership");
    }

    private static void checkOutpostStorage(GameTestHelper h) {
        var site = new OutpostSite(new BlockPos(-25, 70, -75), true, true);
        var plot = OutpostData.plot(site.origin);
        var cities = new CityManager();
        h.assertTrue(cities.isPublicPlot(plot), "Unexpected reservation");
        OutpostUsers.reserve(cities, List.of(plot));
        h.assertTrue(!cities.isPublicPlot(plot) && cities.isPublicPlot(plot.offset(1, 0))
                && new CityManager().isPublicPlot(plot), "Reservation leaked across managers or plots");
        OutpostUsers.reserve(cities, List.of());
        h.assertTrue(cities.isPublicPlot(plot), "Plot was not released");

        site.level = 5;
        site.fitted = 3;
        site.capture(UUID.randomUUID(), UUID.randomUUID(), 1, "Victory");
        site.supplies = 3;
        site.nextBatch = 200;
        site.produce(199);
        h.assertTrue(site.supplies == 3, "Production before deadline");
        site.produce(200 + OutpostRules.PRODUCTION);
        h.assertTrue(site.localStock == 12 && site.nationalStock == 28 && site.supplies == 1, "30/70 split");
        site.challenger = UUID.randomUUID();
        site.challengerState = UUID.randomUUID();
        site.opens = site.protectedUntil + OutpostRules.NOTICE;
        site.closes = site.opens + OutpostRules.HOUR;
        var data = new OutpostData();
        data.sites.put(plot, site);
        var registries = h.getLevel().registryAccess();
        CompoundTag tag = data.save(new CompoundTag(), registries);
        var restored = OutpostData.read(tag.copy(), registries);
        var copy = restored.at(site.core());
        h.assertTrue(copy != null && copy != site && copy.write().equals(site.write())
                && restored.battles.isEmpty() && restored.at(site.origin.above(22)) == null, "NBT round trip");
        copy.produce(site.nextBatch + 10 * OutpostRules.PRODUCTION);
        copy.produce(site.nextBatch + 11 * OutpostRules.PRODUCTION);
        h.assertTrue(copy.localStock == 18 && copy.nationalStock == 42 && copy.supplies == 0,
                "Production replayed after fuel depletion");
    }

    private static void checkOutpostCampaign(GameTestHelper h, BlockPos origin) {
        var ctx = new OutpostCampaign(h.getLevel());
        var player = FakePlayerFactory.get(ctx.world, new GameProfile(UUID.randomUUID(), "OutpostTester"));
        var city = ctx.cities.createCity("OutpostTest", player.getUUID(), ctx.world.dimension().location(),
                new BlockPos(80751, 70, 80751));
        h.assertTrue(city != null, "Test garrison missing");
        var id = city.getId();
        var country = UUID.randomUUID();
        BlockPos remote = origin.offset(5000, 0, 5000);
        var plot = OutpostData.plot(remote);
        var site = new OutpostSite(remote, false, false);
        h.assertTrue(!OutpostInstallation.loaded(ctx.world, site), "Expected an unloaded arena");
        ctx.launch(player, site, false, 1);
        h.assertTrue(ctx.data.battles.isEmpty() && !site.occupied() && !OutpostInstallation.loaded(ctx.world, site)
                && !ctx.world.getChunkSource().hasChunk(remote.getX() >> 4, remote.getZ() >> 4),
                "Unloaded arena launched a battle or loaded terrain");
        site.level = 4;
        site.fitted = 3;
        site.capture(id, null, ctx.now, "Captured");
        h.assertTrue(!site.active(1) && !site.active(2) && OutpostRules.installCost(site, 2) == 0,
                "Modules survived capture intact");
        player.getInventory().add(new ItemStack(Items.IRON_INGOT, 6));
        OutpostLoot.apply(ctx, player, site, "b");
        h.assertTrue(site.active(2) && !site.active(1) && OutpostRules.installCost(site, 1) == 6
                && player.getInventory().countItem(Items.IRON_INGOT) == 6, "First salvage was not free");
        OutpostLoot.apply(ctx, player, site, "a");
        h.assertTrue(site.active(1) && site.active(2) && player.getInventory().countItem(Items.IRON_INGOT) == 0,
                "Paid workshop repair");
        h.assertTrue(ctx.capacity(id, null) && ctx.data.sites.isEmpty(), "Expected an empty test world");
        try {
            ctx.data.sites.put(plot, site);
            h.assertTrue(!ctx.capacity(id, null), "Independent city cap");
            site.state = country;
            for (int i = 1; i < 3; i++) {
                h.assertTrue(ctx.capacity(id, country), "Country cap reached too early");
                var other = new OutpostSite(remote.offset(50 * i, 0, 0), true, false);
                other.capture(UUID.randomUUID(), country, ctx.now, "Other garrison");
                ctx.data.sites.put(plot.offset(i, 0), other);
            }
            h.assertTrue(!ctx.capacity(id, country), "State holdings split across garrisons bypassed the cap");
        } finally {
            for (int i = 0; i < 3; i++) ctx.data.sites.remove(plot.offset(i, 0));
        }
    }

    private static void checkModel(GameTestHelper h, BlockPos origin, boolean spider) {
        ServerLevel world = h.getLevel();
        h.assertTrue(parts(world).isEmpty(), "Unowned outpost display");
        var model = new OutpostModel(world, origin, spider, 5, true, true);
        try {
            List<Entity> parts = parts(world);
            h.assertTrue(parts.size() >= 75, "Missing model parts: " + parts.size());
            h.assertTrue(parts.stream().allMatch(p -> p instanceof Display.BlockDisplay && !p.shouldBeSaved()),
                    "Model should consist of transient block displays");
            double x = origin.getX() + 2.5;
            double y = origin.getY() + (spider ? 8 : 1);
            double z = origin.getZ() + .5 - (spider ? 3 : 6);
            model.pose(x, y, z, .6, false, true, 3);
            h.assertTrue(parts.stream().anyMatch(p -> Math.abs(p.getX() - x) < .001), "Body did not move");
            h.assertTrue(parts.stream().anyMatch(p -> Math.abs(spider ? p.getXRot() : p.getYRot()) > 30),
                    "No angular movement from the shield or hopper");
            model.pose(x, y, z, 0, true, false, 4);
            h.assertTrue(parts(world).size() == parts.size(), "Animation respawned model parts");
        } finally {
            model.remove();
        }
        h.assertTrue(parts(world).isEmpty(), "Leaked display after model.remove()");
    }

    private static List<Entity> parts(ServerLevel world) {
        List<Entity> parts = new ArrayList<>();
        for (Entity entity : world.getAllEntities()) {
            if (!entity.isRemoved() && entity.getTags().contains("ccec_outpost_part")) parts.add(entity);
        }
        return parts;
    }

    private static void checkPhysics(GameTestHelper h, boolean sable) {
        var shield = new OutpostPhysics(h.getLevel(), false);
        try (shield) {
            try (var hopper = new OutpostPhysics(h.getLevel(), true)) {
                h.assertTrue(shield.usingSable() == sable && hopper.usingSable() == sable, "Rotor initialization");
                hopper.impulse(1);
                double peak = 0;
                double guard = 0;
                for (int tick = 0; tick < 24; tick++) {
                    guard = shield.step(true, false);
                    double swing = hopper.step(false, true);
                    h.assertTrue(Math.abs(swing) <= 1 && guard >= 0 && guard <= 1.5, "Rotor out of range");
                    peak = Math.max(peak, swing);
                }
                h.assertTrue(peak > .35 && Math.abs(guard - 1.4) < .02, "Rotors failed to move independently");
                h.assertTrue(hopper.usingSable() == sable, "Hopper lost its physics backend");
            }
            double guard = 0;
            for (int tick = 0; tick < 24; tick++) guard = shield.step(false, true);
            h.assertTrue(Math.abs(guard) < .02, "Shield failed to close");
            shield.impulse(1);
            h.assertTrue(shield.step(false, false) > .02, "Shield ignored impact");
            h.assertTrue(shield.usingSable() == sable, "Disposing the hopper broke the shield");
        }
        h.assertTrue(!shield.usingSable(), "Rotor did not release its scene");
    }
}
