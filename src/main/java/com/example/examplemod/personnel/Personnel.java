package com.example.examplemod.personnel;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import java.util.function.Supplier;

@Mod(Personnel.ID)
public final class Personnel {
    public static final String ID = "createcityexpansioncore";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    public static final Supplier<Terminal> TERMINAL = ITEMS.register("personnel_terminal", () -> new Terminal(new Item.Properties().stacksTo(1)));
    public static final Supplier<EntityType<StaffNpc>> NPC = ENTITIES.register("personnel", () ->
            EntityType.Builder.of(StaffNpc::new, MobCategory.MISC).sized(0.65f, 1.95f).clientTrackingRange(10).build(ID + ":personnel"));
    public Personnel(IEventBus bus) {
        StaffWorkBlocks.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        bus.addListener(Personnel::creative);
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) event.accept(TERMINAL.get());
    }
    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }
}
