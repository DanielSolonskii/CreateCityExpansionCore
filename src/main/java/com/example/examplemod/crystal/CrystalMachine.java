package com.example.examplemod.crystal;

import com.example.examplemod.city.*;
import com.example.examplemod.electrical.MinePowerPortDevice;
import com.example.examplemod.machine.*;
import com.example.examplemod.mine.*;
import com.example.examplemod.multiblock.*;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.george_vi.electroenergetics.devices.device.DevicesSavedData;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import java.util.*;

final class CrystalMachine extends BlockEntity implements MachineDisplaySource {
    private final com.example.examplemod.multiblock.PlanPositions coordinates = new com.example.examplemod.multiblock.PlanPositions();
    private final com.example.examplemod.multiblock.StructureWatch watch = new com.example.examplemod.multiblock.StructureWatch();
    private UUID city;
    // Transient client timestamps, never saved or replayed on chunk load.
    final long[] pressedAt = {-100, -100};
    private boolean enabled, repeat, assembled;
    private int elapsed, duration;
    private MachineTelemetry meter = MachineTelemetry.EMPTY;
    private CrystalPlan checked;
    private CrystalMineral mineral = CrystalMineral.AMETHYST;
    private int builtTier;
    private CrystalPlan latest;
    private CrystalRecipe recipe() { return CrystalRecipe.recipes.get(mineral); }
    private Map<Item,Integer> costs = Map.of();
    private int water;
    final ItemStackHandler input = new com.example.examplemod.mine.GatewayInventory(this::setChanged) {
        public boolean isItemValid(int slot, ItemStack stack) {
            return (duration == 0 ? recipe() != null && recipe().materials().containsKey(stack.getItem())
                    : costs.containsKey(stack.getItem()));
        }
    };

    CrystalMachine(BlockPos pos, BlockState state) { super(Crystallizer.MACHINE.get(),pos,state); }

    void bind(ServerPlayer player) {
        var member = CityManager.get(player.serverLevel().getServer().overworld()).getMemberCity(player.getUUID());
        if (city == null && member != null) {
            city = member.getId();
            setChanged();
        }
    }

    boolean authorized(ServerPlayer player) {
        if (player.isSpectator() || !CityProtectionManager.canModify(player.serverLevel(),player,worldPosition)) return false;
        bind(player);
        if (city == null) return false;
        var owner = CityManager.get(player.serverLevel().getServer().overworld()).getCity(city);
        return owner != null && owner.hasMember(player.getUUID());
    }

    void control(ServerPlayer player, int button) {
        if (!authorized(player)) {
            player.displayClientMessage(Component.literal("Управление доступно участникам города"),true);
            return;
        }
        if (button == 3 || button == 4) {
            var owner = CityManager.get(player.serverLevel().getServer().overworld()).getCity(city);
            int available = Math.min(builtTier, owner.getUnlockedBlueprintTier(Structure.CRYSTALLIZER));
            if (elapsed > 0 || available == 0) {
                player.displayClientMessage(Component.literal(elapsed > 0 ? "Дождитесь завершения цикла" : "Проверьте сборку и исследование"),true);
                return;
            }
            // An empty tank can stall a cycle before the first tick is paid.
            // Discard its untouched snapshot so it cannot fund another product.
            duration = water = 0;
            costs = Map.of();
            mineral = CrystalMineral.ALL.get(Math.floorMod(mineral.ordinal() + (button == 3 ? -1 : 1), available));
            setChanged();
            player.displayClientMessage(mineral.product().getDescription(),true);
            return;
        }
        if (button == 1) enabled = !enabled;
        if (button == 2) repeat = !repeat;
        if (button == 1 || button == 2)
            player.serverLevel().blockEvent(worldPosition, getBlockState().getBlock(), Crystallizer.KEY_PRESS, button);
        checked = null;
        setChanged();
        player.displayClientMessage(Component.literal((enabled ? "Пуск" : "Пауза") + " · "
                + (repeat ? "Непрерывно" : "Один цикл") + " · " + meter.message()),true);
    }

    private BlockPos world(BlockPos local) {
        return checked.plan.worldPosition(local,worldPosition,getBlockState().getValue(Crystallizer.Controller.FACING));
    }

    private boolean inspect(ServerLevel level) {
        for (int index=0; index<checked.plan.parts().size(); index++) {
            var part=checked.plan.parts().get(index);
            var pos = coordinates.at(checked.plan,worldPosition,getBlockState().getValue(Crystallizer.Controller.FACING),index);
            if (!level.hasChunkAt(pos)) return false;
            var state = level.getBlockState(pos);
            if (!BlueprintMaterials.matches(part.state(),state)) return false;
        }
        for (var screen : checked.screens) {
            if (level.getBlockEntity(world(screen)) instanceof MachineDisplayBlockEntity display) display.bind(worldPosition);
        }
        return true;
    }

    private int count(Item item) {
        int total = 0;
        for (int i = 0; i < input.getSlots(); i++) {
            var stack = input.getStackInSlot(i);
            if (stack.is(item)) total += stack.getCount();
        }
        return total;
    }

    private void consume(Item item, int amount) {
        for (int i = 0; amount > 0 && i < input.getSlots(); i++)
            if (input.getStackInSlot(i).is(item)) amount -= input.extractItem(i,amount,false).getCount();
    }

    private int used(int amount, int ticks) {
        return duration == 0 ? 0 : (int)((long)amount * ticks / duration);
    }

    private boolean drain(ServerLevel level, int amount) {
        if (amount == 0) return true;
        var handlers = new LinkedHashSet<IFluidHandler>();
        for (var local : checked.tanks) {
            var pos = world(local);
            if (!level.hasChunkAt(pos)) return false;
            var handler = level.getCapability(Capabilities.FluidHandler.BLOCK,pos,Direction.DOWN);
            if (handler != null) handlers.add(handler);
        }
        for (var action : List.of(IFluidHandler.FluidAction.SIMULATE, IFluidHandler.FluidAction.EXECUTE)) {
            int left = amount;
            for (var handler : handlers) {
                left -= handler.drain(new FluidStack(Fluids.WATER,left),action).getAmount();
                if (left == 0) break;
            }
            if (left > 0) return false;
        }
        return true;
    }

    private String advance(ServerLevel level, CrystalRecipe recipe, MineGatewayBuffer output, double volts, double amps) {
        var result = new ItemStack(mineral.product());
        if (!output.canInsert(result)) return "OUTPUT_BLOCKED";
        var materials = duration == 0 ? recipe.materials() : costs;
        for (var entry : materials.entrySet()) {
            int missing = entry.getValue() - used(entry.getValue(),elapsed) - count(entry.getKey());
            if (missing > 0) return missing + " × " + entry.getKey().getDescription().getString();
        }
        double target = Math.clamp(volts, recipe.minVoltage(), recipe.maxVoltage());
        MinePowerDemand.publishWatts(level, world(checked.port), 500d * 500 * recipe.amps() / target);
        if (volts > recipe.maxVoltage()) return "OVERLOAD";
        if (volts < recipe.minVoltage() || amps < recipe.amps() * .99) return "NO_POWER";
        if (duration == 0) {
            duration = Math.min(Crystallizer.Limit.get(level).seconds,recipe.seconds()) * 20;
            water = recipe.water();
            costs = materials;
            setChanged();
        }
        int due = used(water,duration-elapsed) - used(water,duration-elapsed-1);
        if (!drain(level,due)) return "NO_WATER";
        for (var entry : costs.entrySet())
            consume(entry.getKey(),used(entry.getValue(),elapsed+1)-used(entry.getValue(),elapsed));
        elapsed++;
        setChanged();
        if (elapsed == duration) {
            output.insertExact(result);
            com.example.examplemod.personnel.CityGrowth.produced(level,this,city,"CRYSTALLIZER",builtTier,result.getItem(),60d/recipe.seconds());
            level.blockEvent(world(checked.holder), Crystallizer.HOLDER.get(), Crystallizer.BURST, 0);
            level.playSound(null,worldPosition,SoundEvents.AMETHYST_CLUSTER_BREAK,SoundSource.BLOCKS,.8f,1.35f);
            duration = elapsed = 0;
            costs = Map.of();
            enabled = repeat;
        }
        return "RUNNING";
    }

    void work(ServerLevel level) {
        long now = level.getGameTime();
        var top = CrystalPlan.current(com.example.examplemod.multiblock.BlueprintCatalog.Tier.IV);
        var face = getBlockState().getValue(Crystallizer.Controller.FACING);
        // Keep probing for higher tiers outside the current footprint.
        if (checked == null || latest != top || (builtTier == 4
                ? !watch.fresh(level, top.plan, worldPosition, face)
                : (now + worldPosition.asLong()) % 20 == 0)) {
            latest = top;
            builtTier = 0;
            for (int tier = 4; tier >= 1; tier--) {
                checked = CrystalPlan.current(Structure.CRYSTALLIZER.tierFromLevel(tier));
                if (inspect(level)) {
                    builtTier = tier;
                    break;
                }
            }
            assembled = builtTier > 0;
            if (builtTier == 4) watch.remember(level, top.plan, worldPosition, face);
        }
        var plan = checked;
        var recipe = recipe();
        if (recipe == null) return;
        var port = world(plan.port);
        var gate = world(plan.output);
        var holder = world(plan.holder);
        var output = assembled && level.hasChunkAt(gate) && level.getBlockEntity(gate) instanceof MineGatewayBlockEntity be ? be.output() : null;
        var device = assembled && level.hasChunkAt(port) ? DevicesSavedData.load(level).getDevice(port,MinePowerPortDevice.class) : null;
        double v = device == null ? 0 : device.getVoltage();
        double a = device == null ? 0 : device.getCurrent();
        var owner = city == null ? null : CityManager.get(level.getServer().overworld()).getCity(city);
        String state;
        if (output == null || !level.hasChunkAt(holder) || !level.getBlockState(holder).is(Crystallizer.HOLDER.get())
                || level.getBlockState(holder).getValue(Crystallizer.DECORATIVE)
                || !level.getBlockState(world(BlockPos.ZERO.west())).is(com.example.examplemod.CreateCityExpansionCore.MINE_GATEWAY.get()))
            state = "UNFORMED";
        else if (owner == null || owner.getUnlockedBlueprintTier(Structure.CRYSTALLIZER) <= mineral.ordinal()) state = "RESEARCH_REQUIRED";
        else if (builtTier <= mineral.ordinal()) state = "TIER_REQUIRED";
        else if (!enabled) state = "PAUSED";
        else state = advance(level,recipe,output,v,a);
        if (assembled && level.hasChunkAt(holder)) {
            int stage = duration == 0 ? 0 : 1 + (int)(4L * elapsed / duration);
            var block = level.getBlockState(holder);
            if (block.is(Crystallizer.HOLDER.get()) && !block.getValue(Crystallizer.DECORATIVE)
                    && (block.getValue(Crystallizer.FACING) != net.minecraft.core.Direction.DOWN || block.getValue(Crystallizer.STAGE) != stage || block.getValue(Crystallizer.MINERAL) != mineral.ordinal()))
                level.setBlockAndUpdate(holder,block.setValue(Crystallizer.FACING, net.minecraft.core.Direction.DOWN).setValue(Crystallizer.STAGE,stage).setValue(Crystallizer.MINERAL,mineral.ordinal()));
            if (state.equals("RUNNING") && stage > 0) {
                if (now % 5 == 0) {
                    double length = switch (stage) {
                        case 1 -> 1.70;
                        case 2 -> 2.45;
                        case 3 -> 3.20;
                        default -> 3.95;
                    };
                    level.sendParticles(ParticleTypes.END_ROD, holder.getX() + .5, holder.getY() + .65 - length,
                            holder.getZ() + .5, 1, .10, .07, .10, .012);
                }
                if (builtTier >= 3 && now % 24 == 0) {
                    for (int side : new int[]{-9,9}) {
                        var exhaust = world(new BlockPos(side, 9, 2));
                        var front = getBlockState().getValue(Crystallizer.Controller.FACING);
                        if (level.hasChunkAt(exhaust) && level.getBlockState(exhaust).is(com.example.examplemod.CreateCityExpansionCore.TECHNICAL_BLOCK.get()))
                            level.sendParticles(ParticleTypes.CLOUD, exhaust.getX()+.5+front.getStepX()*.6, exhaust.getY()+.5,
                                    exhaust.getZ()+.5+front.getStepZ()*.6, 2,.12,.1,.12,.018);
                    }
                }
                if (now % 8 == 0) level.sendParticles(ParticleTypes.BUBBLE,holder.getX()+.5,holder.getY()-2,holder.getZ()+.5,6,1,.25,1,.04);
                if (now % 60 == 0) level.playSound(null,holder,SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT,SoundSource.BLOCKS,.45f,.75f);
                if (now % 80 == 0) level.playSound(null,worldPosition,SoundEvents.BEACON_AMBIENT,SoundSource.BLOCKS,.22f,.65f);
            }
        }
        if (now % 10 != 0 && mineral.id().equals(meter.product()) && repeat == meter.production().continuous() && (state.equals(meter.state())
                || meter.state().equals("MISSING_MATERIALS") && state.equals(meter.message()))) return;
        var message = switch (state) {
            case "UNFORMED" -> "Нет сборки";
            case "TIER_REQUIRED" -> "Нужен тир " + (mineral.ordinal()+1);
            case "RESEARCH_REQUIRED" -> "Исследование";
            case "NO_POWER" -> "Нет питания";
            case "NO_WATER" -> "Нет воды";
            case "PAUSED" -> "Пауза";
            case "OVERLOAD" -> "Перегрузка";
            case "OUTPUT_BLOCKED" -> "Шлюз полон";
            case "RUNNING" -> repeat ? "Цикл ∞" : "Рост";
            default -> state;
        };
        var status = switch (state) {
            case "RUNNING" -> MachineTelemetry.Status.READY;
            case "UNFORMED" -> MachineTelemetry.Status.INCOMPLETE;
            case "NO_POWER" -> MachineTelemetry.Status.NO_POWER;
            case "OVERLOAD" -> MachineTelemetry.Status.UNSAFE;
            default -> MachineTelemetry.Status.WARNING;
        };
        var next = new MachineTelemetry(assembled,Math.max(1,builtTier),mineral.id(),
                state.equals(message) ? "MISSING_MATERIALS" : state,message,status,
                new MachineTelemetry.Power(v,a,v*a,recipe.amps()*(recipe.minVoltage()+recipe.maxVoltage())/2d,
                        recipe.minVoltage(),recipe.maxVoltage(),recipe.amps(),recipe.amps(),recipe.minVoltage()*recipe.amps(),recipe.maxVoltage()*recipe.amps()),
                new MachineTelemetry.Production(duration == 0 ? 0 : (double)elapsed/duration,
                        duration == 0 ? Math.min(recipe.seconds(),Crystallizer.Limit.get(level).seconds) : duration/20d,
                        60d/recipe.seconds(),output == null ? 0 : output.itemCount(),output == null ? 0 : output.totalCapacity(), repeat));
        if (!meter.equals(next)) {
            meter = next;
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
    }

    void dismantle(ServerLevel level) {
        for (int i = 0; i < input.getSlots(); i++) Block.popResource(level,worldPosition,input.extractItem(i,64,false));
        if (checked == null) checked = CrystalPlan.current();
        var pos = world(checked.holder);
        if (level.hasChunkAt(pos) && level.getBlockState(pos).is(Crystallizer.HOLDER.get())
                && !level.getBlockState(pos).getValue(Crystallizer.DECORATIVE))
            level.setBlockAndUpdate(pos,level.getBlockState(pos).setValue(Crystallizer.STAGE,0));
    }
    public MachineTelemetry telemetry() { return meter; }
    public Role displayRole() { return Role.CONTROLLER; }
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.put("Meter",meter.save());
        return tag;
    }
    public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (city != null) tag.putUUID("City",city);
        tag.putString("Mineral",mineral.key);
        tag.putBoolean("Enabled",enabled);
        tag.putBoolean("Repeat",repeat);
        tag.putInt("Elapsed",elapsed);
        tag.putInt("Duration",duration);
        tag.putInt("Water",water);
        var materials = new CompoundTag();
        costs.forEach((item,count) -> materials.putInt(BuiltInRegistries.ITEM.getKey(item).toString(),count));
        tag.put("Costs",materials);
        tag.put("Input",input.serializeNBT(registries));
    }
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag,registries);
        if (tag.contains("Meter")) { meter = MachineTelemetry.read(tag.getCompound("Meter")); return; }
        city = tag.hasUUID("City") ? tag.getUUID("City") : null;
        mineral = CrystalMineral.ALL.stream().filter(m -> m.key.equals(tag.getString("Mineral")))
                .findFirst().orElse(CrystalMineral.AMETHYST);
        enabled = tag.getBoolean("Enabled");
        repeat = tag.getBoolean("Repeat");
        elapsed = tag.getInt("Elapsed");
        duration = tag.getInt("Duration");
        water = tag.getInt("Water");
        var materials = tag.getCompound("Costs");
        costs = new LinkedHashMap<>();
        for (var key : materials.getAllKeys()) costs.put(BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(key)),materials.getInt(key));
        input.deserializeNBT(registries,tag.getCompound("Input"));
        checked = null;
    }
}
