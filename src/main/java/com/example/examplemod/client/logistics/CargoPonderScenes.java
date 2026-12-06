package com.example.examplemod.client.logistics;

import com.example.examplemod.cargo.CargoBlocks;
import com.simibubi.create.content.logistics.box.PackageEntity;
import com.simibubi.create.content.logistics.box.PackageItem;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.EntityElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

final class CargoPonderScenes {
    private static final BlockPos SUPPLY = new BlockPos(1, 3, 3);
    private static final BlockPos PACKAGER = SUPPLY.east();
    private static final BlockPos ROUTER = PACKAGER.east().below();
    private static final BlockPos RECEIVER = ROUTER.east().below();
    private static final BlockPos WORKSHOP = RECEIVER.east();
    private static final BlockPos TICKER = new BlockPos(1, 1, 1);
    private static final BlockPos SECOND_TICKER = new BlockPos(5, 1, 1);

    static void terminal(SceneBuilder scene, SceneBuildingUtil util) {
        var router = new BlockPos(3, 1, 3);
        var station = new BlockPos(4, 1, 4);
        begin(scene, "cargo_terminal", "Set up a cargo terminal");
        show(scene, util, router);
        explain(scene, router, "Place a Cargo Router. In the logistics center, open Terminals → Actions and create a named terminal.");
        scene.overlay().showControls(util.vector().topOf(router), Pointing.DOWN, 40).rightClick();
        explain(scene, router, "Look at the router and open the center. Select your terminal and use Bind router.");
        show(scene, util, router.above());
        explain(scene, router.above(), "Place a Create Postbox directly on the router. The receiving warehouse wizard looks for it here.");
        scene.world().showSection(util.select().fromTo(0, 1, 5, 6, 1, 5), Direction.DOWN);
        show(scene, util, station);
        explain(scene, station, "For rail deliveries, link this Postbox to a working Create station. Look at the station and bind it in the terminal’s Actions.");
        explain(scene, router.above(), "Set the Postbox address in Actions. Check the terminal card for the bound equipment.");
        scene.markAsFinished();
    }

    static void warehouse(SceneBuilder scene, SceneBuildingUtil util) {
        begin(scene, "cargo_warehouse", "Connect a warehouse");
        scene.world().showSection(util.select().fromTo(1, 1, 3, 2, 4, 3), Direction.DOWN);
        explain(scene, PACKAGER, "Put a barrel behind a Packager. Face its opening away from the barrel, then attach a Stock Link to the Packager.");
        scene.overlay().showControls(util.vector().topOf(PACKAGER.above()), Pointing.DOWN, 50)
                .rightClick().withItem(CargoBlocks.TICKER_ITEM.toStack());
        explain(scene, PACKAGER.above(), "Right-click the Stock Link with a Cargo Ticker in hand, then place the tuned ticker.");
        show(scene, util, TICKER);
        explain(scene, TICKER, "Look at the ticker. In Warehouses → Actions, connect the warehouse and choose its terminal. Its linked stock is now available for dispatch.");
        scene.world().showSection(util.select().fromTo(3, 1, 3, 5, 3, 3), Direction.DOWN);
        show(scene, util, SECOND_TICKER);
        explain(scene, RECEIVER, "For a second warehouse, repeat with a separate stock network. Put its receiving Packager within 16 blocks of the terminal router, with storage behind it.");
        scene.overlay().showControls(util.vector().topOf(RECEIVER), Pointing.DOWN, 40).rightClick();
        explain(scene, ROUTER.above(), "In that warehouse’s Actions, connect the receiving Packager. Click it in the world, check the Postbox above the router and save the pair.");
        scene.markAsFinished();
    }

    static void delivery(SceneBuilder scene, SceneBuildingUtil util) {
        begin(scene, "cargo_delivery", "Send four iron ingots to a workshop");
        scene.world().showSection(util.select().layersFrom(1), Direction.DOWN);
        var iron = new ItemStack(Items.IRON_INGOT, 4);
        scene.world().modifyBlockEntity(SUPPLY, BarrelBlockEntity.class, barrel -> barrel.setItem(0, iron.copy()));
        scene.overlay().showControls(util.vector().topOf(SUPPLY), Pointing.DOWN, 60).withItem(iron);
        explain(scene, SUPPLY, "Put four iron ingots into the supply barrel. Both warehouses use this terminal, each on its own stock network.");
        explain(scene, TICKER, "Select the supply warehouse → Actions → Send physical goods. Choose iron, quantity 4 and the workshop warehouse. Review and confirm.");
        scene.world().modifyBlockEntity(SUPPLY, BarrelBlockEntity.class, barrel -> barrel.setItem(0, ItemStack.EMPTY));
        var box = PackageItem.containing(List.of(iron.copy()));
        // Keep the moving box on the near face so the player can follow it through the hoppers.
        var start = Vec3.atCenterOf(PACKAGER).add(0, 0, -0.75);
        var parcel = scene.world().createEntity(level -> {
            var entity = PackageEntity.fromItemStack(level, start, box.copy());
            entity.setNoGravity(true);
            return entity;
        });
        explain(scene, PACKAGER.below(), "The source Packager boxes the four ingots. A hopper below feeds the package into the bound Cargo Router.");
        move(scene, parcel, start, start.add(0, -1, 0));
        move(scene, parcel, start.add(0, -1, 0), start.add(1, -1, 0));
        explain(scene, ROUTER.below(), "This is the destination terminal. A second hopper takes the arrived package from below the router into the workshop’s receiving Packager.");
        move(scene, parcel, start.add(1, -1, 0), start.add(1, -2, 0));
        move(scene, parcel, start.add(1, -2, 0), start.add(2, -2, 0));
        scene.world().modifyEntity(parcel, Entity::discard);
        scene.world().modifyBlockEntity(WORKSHOP, BarrelBlockEntity.class, barrel -> barrel.setItem(0, iron.copy()));
        scene.overlay().showControls(util.vector().topOf(WORKSHOP), Pointing.DOWN, 65).withItem(iron);
        explain(scene, WORKSHOP, "The Packager unpacks into the barrel behind it. Check the four ingots there and the delivered quantity on the shipment card.");
        scene.markAsFinished();
    }

    private static void move(SceneBuilder scene, ElementLink<EntityElement> parcel,
                             Vec3 from, Vec3 to) {
        for (int step = 1; step <= 12; step++) {
            var position = from.lerp(to, step / 12d);
            scene.world().modifyEntity(parcel, entity -> entity.setPos(position));
            scene.idle(1);
        }
    }

    private static void begin(SceneBuilder scene, String id, String title) {
        scene.title(id, title);
        scene.configureBasePlate(0, 0, 7);
        scene.showBasePlate();
        scene.idle(10);
    }

    private static void show(SceneBuilder scene, SceneBuildingUtil util, BlockPos pos) {
        scene.world().showSection(util.select().position(pos), Direction.DOWN);
        scene.idle(8);
    }

    private static void explain(SceneBuilder scene, BlockPos pos, String text) {
        scene.overlay().showText(100).text(text).pointAt(Vec3.atCenterOf(pos)).placeNearTarget().attachKeyFrame();
        scene.idle(109);
    }
}
