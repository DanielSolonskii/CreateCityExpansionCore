package com.example.examplemod.cargo.center;

import com.drmangotea.tfmg.recipes.WindingRecipe;
import com.simibubi.create.content.kinetics.deployer.ItemApplicationRecipe;
import com.simibubi.create.content.processing.recipe.ProcessingRecipe;
import com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;
import rbasamoyai.createbigcannons.crafting.BlockRecipe;
import rbasamoyai.createbigcannons.crafting.boring.DrillBoringBlockRecipe;
import rbasamoyai.createbigcannons.crafting.builtup.BuiltUpHeatingRecipe;
import rbasamoyai.createbigcannons.crafting.casting.CannonCastingRecipe;
import rbasamoyai.createbigcannons.crafting.incomplete.IncompleteWithItemsCannonBlock;

import java.util.*;
import java.util.function.Predicate;

import static com.example.examplemod.cargo.center.MasterCityPricing.Input;
import static com.example.examplemod.cargo.center.MasterCityPricing.Rule;

/** Reads the active recipe manager, including the modpack's recipe replacements. Used once per reload. */
final class MasterCityRecipes {
    private final MinecraftServer server;
    private final int fee;
    private final Map<ResourceLocation, Long> fluids;
    private final List<ItemStack> samples = new ArrayList<>();

    MasterCityRecipes(MinecraftServer server, int fee, Map<ResourceLocation, Long> fluids) {
        this.server = server;
        this.fee = fee;
        this.fluids = fluids;
    }

    Rule read(RecipeHolder<?> holder) {
        var recipe = holder.value();
        var ingredients = new ArrayList<Ingredient>();
        var liquids = new ArrayList<SizedFluidIngredient>();
        var inputs = new ArrayList<Input>();
        int surcharge = fee;
        int batch = 0;
        double chance = 1;
        if (recipe instanceof SequencedAssemblyRecipe assembly) {
            int loops = assembly.getLoops();
            if (loops < 1 || loops > 256) return null;
            ingredients.add(assembly.getIngredient());
            var parts = new ArrayList<Ingredient>();
            var filling = new ArrayList<SizedFluidIngredient>();
            for (var step : assembly.getSequence()) {
                if (step.getRecipe() instanceof ItemApplicationRecipe use && use.shouldKeepHeldItem()) continue;
                if (step.getRecipe() instanceof WindingRecipe winding) {
                    inputs.add(wire(winding, loops));
                    continue;
                }
                var operation = step.getAsAssemblyRecipe();
                operation.addAssemblyIngredients(parts);
                operation.addAssemblyFluidIngredients(filling);
            }
            if ((long) (parts.size() + filling.size()) * loops > 255) return null;
            for (int i = 0; i < loops; i++) {
                ingredients.addAll(parts);
                liquids.addAll(filling);
            }
            surcharge *= loops;
            chance = assembly.getOutputChance();
        } else if (recipe instanceof ProcessingRecipe<?, ?> process) {
            var outputs = process.getRollableResults();
            if (outputs.isEmpty() || !process.getFluidResults().isEmpty()) return null;
            // Some mills roll extra units of the main product. Use the mean for sale and
            // the maximum for buyback. Do not assign the whole cost to two co-products.
            double expected = 0;
            var primary = outputs.getFirst().getStack().getItem();
            for (var output : outputs) {
                if (!output.getStack().is(primary)) {
                    if (output.getChance() >= 1 || outputs.getFirst().getChance() < 1) return null;
                    continue;
                }
                int units = output.getStack().getCount();
                batch = Math.addExact(batch, units);
                expected += units * (double) output.getChance();
            }
            chance = expected / batch;
            if (process instanceof WindingRecipe winding) {
                ingredients.add(winding.getIngredient());
                inputs.add(wire(winding, 1));
            } else if (process instanceof ItemApplicationRecipe use && use.shouldKeepHeldItem())
                ingredients.add(use.getProcessedItem());
            else ingredients.addAll(process.getIngredients());
            liquids.addAll(process.getFluidIngredients());
        } else if (recipe instanceof SmithingTransformRecipe smithing) {
            // In 1.21.1 smithing exposes slot predicates and an empty getIngredients().
            if (smithing.isBaseIngredient(recipe.getResultItem(server.registryAccess()))) return null;
            ingredients.add(matching(smithing::isTemplateIngredient));
            ingredients.add(matching(smithing::isBaseIngredient));
            ingredients.add(matching(smithing::isAdditionIngredient));
            if (ingredients.stream().anyMatch(Ingredient::isEmpty)) return null;
        } else {
            boolean mechanical = "create:mechanical_crafting".equals(
                    BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()).toString());
            if (!mechanical && (recipe.isSpecial() || !(recipe instanceof CraftingRecipe
                    || recipe instanceof AbstractCookingRecipe || recipe instanceof StonecutterRecipe))) return null;
            ingredients.addAll(recipe.getIngredients());
            if (recipe instanceof AbstractCookingRecipe) surcharge *= 2;
        }
        var result = recipe.getResultItem(server.registryAccess());
        if (result.isEmpty() || !(chance > 0 && chance <= 1) || ingredients.size() + liquids.size() > 256) return null;
        int count = batch > 0 ? batch : result.getCount();
        for (Ingredient ingredient : ingredients) {
            if (ingredient.isEmpty()) continue; // Blank slot in a shaped recipe.
            var choices = Arrays.stream(ingredient.getItems()).filter(s -> !s.isEmpty())
                    .map(ItemStack::getItem).distinct().toArray(Item[]::new);
            if (choices.length == 0) return null;
            // Copying a smithing template consumes one original and produces two. Only one is new.
            if (choices.length == 1 && choices[0] == result.getItem()) count--;
            else inputs.add(new Input(choices));
        }
        if (count < 1 || inputs.isEmpty() && liquids.isEmpty()) return null;
        long fluidCost = 0;
        for (var liquid : liquids) {
            long portion = fluidCost(liquid.getFluids(), liquid.amount());
            if (portion == 0) return null;
            fluidCost += portion;
        }
        return new Rule(holder.id().toString(), result.getItem(), count, inputs, fluidCost, surcharge, chance);
    }

    // TFMG uses one turn per processing tick. A crafted spool supplies 1,000 turns.
    private static Input wire(WindingRecipe winding, int loops) {
        var spools = Arrays.stream(winding.getSpool().getItems()).map(ItemStack::getItem).toArray(Item[]::new);
        return new Input(spools, Math.multiplyExact(loops, winding.getProcessingDuration()));
    }

    private Ingredient matching(Predicate<ItemStack> accepts) {
        if (samples.isEmpty()) {
            for (Item item : BuiltInRegistries.ITEM) if (item != Items.AIR) samples.add(new ItemStack(item));
        }
        return Ingredient.of(samples.stream().filter(accepts));
    }

    private long fluidCost(FluidStack[] choices, int amount) {
        long cheapest = Long.MAX_VALUE;
        for (var stack : choices) {
            Long price = fluids.get(BuiltInRegistries.FLUID.getKey(stack.getFluid()));
            if (price != null) cheapest = Math.min(cheapest, price);
        }
        return cheapest == Long.MAX_VALUE ? 0 : Math.ceilDiv(cheapest * amount, 1000L);
    }

    // CBC keeps mould volumes, boring and heat treatment outside Minecraft's RecipeManager.
    Rule blockRecipe(BlockRecipe recipe) {
        Item result = recipe.getResultBlock().asItem();
        if (result == Items.AIR) return null;
        var inputs = new ArrayList<Input>();
        long melt = 0;
        if (recipe instanceof CannonCastingRecipe casting) {
            melt = fluidCost(casting.ingredient().getStacks(), casting.shape().fluidSize());
            if (melt == 0) return null;
        } else if (recipe instanceof DrillBoringBlockRecipe boring) {
            inputs.add(new Input(boring.ingredients().stream().map(ItemStack::getItem).toArray(Item[]::new)));
        } else if (recipe instanceof BuiltUpHeatingRecipe heating && !heating.layerList().isEmpty()) {
            for (var layer : heating.layerList())
                inputs.add(new Input(layer.getBlockItems().stream().map(ItemStack::getItem).toArray(Item[]::new)));
        } else return null;
        return new Rule("block/" + BuiltInRegistries.ITEM.getKey(result), result, 1, inputs, melt, fee, 1);
    }

    void addAssemblyParts(List<Rule> rules) {
        for (var block : BuiltInRegistries.BLOCK) {
            if (!(block instanceof IncompleteWithItemsCannonBlock assembly)) continue;
            var result = assembly.getCompleteBlockState(block.defaultBlockState()).getBlock().asItem();
            if (result == Items.AIR || block.asItem() == Items.AIR || result == block.asItem()) continue;
            var inputs = new ArrayList<Input>();
            inputs.add(new Input(block.asItem()));
            for (var part : assembly.requiredItems()) inputs.add(new Input(part.asItem()));
            rules.add(new Rule("assembly/" + BuiltInRegistries.BLOCK.getKey(block), result, 1, inputs, 0, fee, 1));
        }
    }

    void addVariants(List<Rule> rules) {
        // Dynamic dyeing returns an empty preview. Every colour carries the full cost of the original.
        for (DyeColor color : DyeColor.values()) {
            String name = color.getName();
            variant(rules, "simulated:red_portable_engine", "simulated:" + name + "_portable_engine");
            variant(rules, "create:brown_toolbox", "create:" + name + "_toolbox");
            variant(rules, "minecraft:" + name + "_concrete_powder", "minecraft:" + name + "_concrete");
            variant(rules, "createframed:framed_radon_lamp_white", "createframed:framed_radon_lamp_" + name);
            combined(rules, "aeronautics:" + name + "_envelope_encased_shaft", "aeronautics:" + name + "_envelope", "create:shaft");
        }
        variant(rules, "create:redstone_contact", "create:elevator_contact");
        variant(rules, "create_connected:kinetic_battery", "create_connected:charged_kinetic_battery");
        variant(rules, "tfmg:steel_gearbox", "tfmg:steel_vertical_gearbox");
        variant(rules, "tfmg:asphalt_mixture", "tfmg:asphalt");
        variant(rules, "tfmg:concrete_mixture", "tfmg:concrete");
        combined(rules, "tfmg:rebar_concrete", "tfmg:concrete", "tfmg:rebar");
        for (String material : List.of("bronze", "cast_iron", "steel"))
            combined(rules, "createbigcannons:" + material + "_quickfiring_breech",
                    "createbigcannons:" + material + "_sliding_breech", "createbigcannons:quickfiring_mechanism");
        // CBC AT assembles loaded rounds dynamically. Price the projectile and its charge together.
        Map.of("solid", "solid_shot", "armor_piercing", "ap_shot", "armor_piercing_shell", "ap_shell",
                "fluid_shell", "fluid_shell", "high_explosive", "he_shell", "shrapnel", "shrapnel_shell",
                "smoke", "smoke_shell", "cluster", "cluster").forEach((round, shell) -> {
            String projectile = (round.equals("cluster") ? "cbc_at:" : "createbigcannons:") + shell;
            combined(rules, "cbc_at:" + round + "_caseless", projectile, "createbigcannons:powder_charge");
            combined(rules, "cbc_at:" + round + "_cartridge", "cbc_at:" + round + "_caseless", "createbigcannons:big_cartridge");
        });
        addCasings(rules);
        addRailwayVariants(rules);
        for (String part : List.of("beam", "block", "board", "box", "catwalk", "fence", "fence_gate", "slab",
                "stairs", "vertical_step", "wall"))
            variant(rules, "copycats:copycat_" + part, "create_connected:copycat_" + part);
        fluids.forEach((id, price) -> BuiltInRegistries.FLUID.getOptional(id).ifPresent(fluid -> {
            Item filled = fluid.getBucket();
            if (filled != null && filled != Items.AIR && filled != Items.BUCKET)
                rules.add(new Rule("bucket/" + id, filled, 1, List.of(new Input(Items.BUCKET)), price, 0, 1));
        }));
    }

    // Applying a casing to a placed shaft or gear has no standalone crafting recipe.
    private void addCasings(List<Rule> rules) {
        for (String material : List.of("andesite", "brass", "industrial_iron", "weathered_iron")) {
            boolean iron = material.endsWith("_iron");
            String casing = "create:" + material + (iron ? "_block" : "_casing");
            String prefix = material + "_encased_";
            for (String part : List.of("shaft", "cogwheel", "large_cogwheel"))
                combined(rules, (iron ? "bits_n_bobs:" : "create:") + prefix + part, casing, "create:" + part);
            combined(rules, "bits_n_bobs:" + prefix + "piston_extension_pole", casing, "create:piston_extension_pole");
            combined(rules, "bits_n_bobs:" + prefix + "flanged_cogwheel", casing, "bits_n_bobs:small_flanged_cogwheel");
            combined(rules, "bits_n_bobs:" + prefix + "large_flanged_cogwheel", casing, "bits_n_bobs:large_flanged_cogwheel");
            if (!iron) combined(rules, "create_connected:" + prefix + "cross_connector", casing, "create_connected:cross_connector");
        }
        for (String material : List.of("steel", "heavy_casing")) {
            String casing = material.equals("steel") ? "tfmg:steel_casing" : "tfmg:heavy_machinery_casing";
            String prefix = "tfmg:" + material + "_encased_";
            combined(rules, prefix + "shaft", casing, "create:shaft");
            for (String part : List.of("aluminum_cogwheel", "large_aluminum_cogwheel", "steel_cogwheel", "large_steel_cogwheel"))
                combined(rules, prefix + part, casing, "tfmg:" + part);
        }
    }

    private static void addRailwayVariants(List<Rule> rules) {
        for (String model : List.of("coalburner", "long", "oilburner", "streamlined", "woodburner")) {
            String stack = "railways:smokestack_" + model;
            for (String finish : List.of("brass", "copper", "iron")) {
                variant(rules, stack, stack + "_" + finish);
                for (String cap : List.of("brass", "copper", "steel"))
                    variant(rules, stack, stack + "_" + finish + "_cap_" + cap);
            }
        }
        for (String prefix : List.of("railways:", "railways:wooden_headstock_", "railways:copycat_headstock_")) {
            for (String type : List.of("knuckle_coupler", "link_and_pin_linkless", "screwlink_coupler", "split_knuckle_coupler"))
                variant(rules, prefix + "link_and_pin", prefix + type);
            if (prefix.endsWith("_")) {
                variant(rules, prefix + "link_and_pin", prefix + "buffer");
                variant(rules, prefix + "link_and_pin", prefix.substring(0, prefix.length() - 1));
            }
        }
    }

    private void combined(List<Rule> rules, String target, String first, String second) {
        var items = BuiltInRegistries.ITEM;
        var result = items.getOptional(ResourceLocation.parse(target));
        var a = items.getOptional(ResourceLocation.parse(first));
        var b = items.getOptional(ResourceLocation.parse(second));
        if (result.isPresent() && a.isPresent() && b.isPresent())
            rules.add(new Rule("assembly/" + target, result.get(), 1,
                    List.of(new Input(a.get()), new Input(b.get())), 0, fee, 1));
    }

    private static void variant(List<Rule> rules, String source, String target) {
        if (source.equals(target)) return;
        var items = BuiltInRegistries.ITEM;
        items.getOptional(ResourceLocation.parse(target)).ifPresent(result ->
                items.getOptional(ResourceLocation.parse(source)).ifPresent(input ->
                        rules.add(new Rule("variant/" + source, result, 1, List.of(new Input(input)), 0, 0, 1))));
    }
}
