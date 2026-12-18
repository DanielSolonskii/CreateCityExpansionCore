package com.example.examplemod.estate;

import com.example.examplemod.cargo.CargoBlocks;
import com.example.examplemod.cargo.CargoPointRegistry;
import com.example.examplemod.city.City;
import com.example.examplemod.city.CityProject;
import com.example.examplemod.city.CityProjectType;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.UUID;

/** Exercises real project registrations and the Cargo Center visibility rules in the existing office GameTest. */
final class EstateFacilitiesCheck {
    static void check(GameTestHelper h, ServerPlayer mayor, City city, Estate estate) {
        var world = mayor.serverLevel();
        var server = world.getServer();
        var position = estate.office();
        var outsider = new ServerPlayer(server, world, new GameProfile(UUID.randomUUID(), "RemoteSupplier"),
                ClientInformation.createDefault());
        var distant = position.offset(250_000, 0, 0);
        h.assertTrue(!world.hasChunkAt(distant), "Distant comparison project starts unloaded");
        var projects = List.of(project(city, estate.dimension(), position.above(4)),
                project(city, Level.NETHER.location(), position.above(4)), project(city, estate.dimension(), distant));
        var owned = CargoPointRegistry.create(server, mayor.getUUID(), "Местная пристань");
        var hidden = CargoPointRegistry.create(server, outsider.getUUID(), "Чужая пристань");
        try {
            for (var project : projects) h.assertTrue(city.addProject(project), "Register comparison mine");
            // All three routers are in the same loaded chunk as the test desk.
            addRouter(h, mayor, owned.id(), position.above());
            addRouter(h, mayor, owned.id(), position.above(2));
            addRouter(h, outsider, hidden.id(), position.above(3));
            var summary = EstateFacilities.inspect(mayor, city, estate);
            h.assertTrue(summary.projects() == 1 && summary.stations() == 0 && summary.cargoPoints() == 1
                    && summary.entries().size() == 2, "Filter mines by dimension and plot, count a logical point once");
            h.assertTrue(summary.entries().stream().anyMatch(entry -> entry.kind().equals("CARGO")
                    && entry.pos().equals(position.above()) && entry.name().equals(owned.name())),
                    "The visible point has a stable local router, not a private neighbour");
            h.assertTrue(EstateFacilities.inspect(outsider, city, estate).entries().isEmpty(),
                    "Owning a router gives no access to the city's estate overview");
            h.assertTrue(!world.hasChunkAt(distant), "Inspecting infrastructure never requests a distant chunk");
        } finally {
            for (int i = 1; i <= 3; i++) {
                var pos = position.above(i);
                if (world.getBlockState(pos).is(CargoBlocks.ROUTER.get())) world.removeBlock(pos, false);
            }
            CargoPointRegistry.delete(server, mayor.getUUID(), owned.id());
            CargoPointRegistry.delete(server, outsider.getUUID(), hidden.id());
            for (var project : projects) city.removeProject(project.projectId());
        }
        h.assertTrue(EstateFacilities.inspect(mayor, city, estate).entries().isEmpty(),
                "The office shows current registrations after fixture removal");
    }

    private static CityProject project(City city, ResourceLocation dimension, BlockPos pos) {
        var ore = ResourceLocation.parse("minecraft:iron_ore");
        return new CityProject(UUID.randomUUID(), city.getId(), CityProjectType.INDUSTRIAL_MINE, dimension,
                pos, city.getOwner(), ore, ore, 0.5D);
    }

    private static void addRouter(GameTestHelper h, ServerPlayer owner, UUID point, BlockPos pos) {
        var world = owner.serverLevel();
        var block = CargoBlocks.ROUTER.get();
        var state = block.defaultBlockState();
        h.assertTrue(world.isEmptyBlock(pos) && world.setBlockAndUpdate(pos, state), "Create temporary cargo router");
        block.setPlacedBy(world, pos, state, owner, ItemStack.EMPTY);
        h.assertTrue(CargoPointRegistry.bindRouter(owner, point, world, pos), "Bind temporary cargo point");
    }
}
