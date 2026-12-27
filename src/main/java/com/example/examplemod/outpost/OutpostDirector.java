package com.example.examplemod.outpost;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import java.util.ArrayList;
import java.util.List;

/** Display-only residents exist only near players. No AI, chunk tickets or physics while idle. */
final class OutpostDirector {
    private OutpostModel guardian;
    private final List<OutpostMarker> signs = new ArrayList<>();
    private String label;
    private int equipment = -1;

    static void refresh(OutpostCampaign ctx, OutpostSite site) {
        var world = ctx.world;
        boolean nearby = world.players().stream().anyMatch(p -> p.distanceToSqr(site.origin.getX()+.5,
                site.origin.getY()+3,site.origin.getZ()+.5) <= 56*56);
        if (!nearby || !OutpostInstallation.loaded(world,site)) {
            clear(ctx.data,site);
            return;
        }
        var resident = ctx.data.residents.computeIfAbsent(site,s -> new OutpostDirector());
        resident.display(ctx,site);
    }

    private void display(OutpostCampaign ctx, OutpostSite site) {
        String title = "§6" + site.variant() + "  §f•  " + ctx.owner(site) + "\n§b" + site.title()
                + "  §f•  Ур. " + site.level + "  §7[ПКМ]";
        if (!title.equals(label) || signs.stream().anyMatch(OutpostMarker::isRemoved)) {
            signs.forEach(OutpostMarker::discard);
            signs.clear();
            label = title;
            signs.add(new OutpostMarker(ctx.world,site.core(),title));
            for (int i=0;i<4;i++) {
                String text = !site.spider ? "§eОтражатель" : i < 2 ? "§bРеверс  [ПКМ]" : "§6Вагонетка  [ПКМ]";
                signs.add(new OutpostMarker(ctx.world,site.post(i),text));
            }
        }
        int config = site.level * 4 + (site.fitted & ~site.damaged);
        if (equipment != config || ctx.data.battles.containsKey(site)) hideBoss();
        if (guardian == null && !ctx.data.battles.containsKey(site)) {
            guardian = new OutpostModel(ctx.world,site.origin,site.spider,site.level,site.active(1),site.active(2));
            equipment = config;
        }
    }

    void hideBoss() {
        if (guardian != null) guardian.remove();
        guardian = null;
    }

    static void clear(OutpostData data, OutpostSite site) {
        var old = data.residents.remove(site);
        if (old == null) return;
        old.hideBoss();
        old.signs.forEach(OutpostMarker::discard);
        old.signs.clear();
    }

    private static final class OutpostMarker extends Display.TextDisplay {
        OutpostMarker(ServerLevel level,BlockPos block,String message) {
            super(EntityType.TEXT_DISPLAY,level);
            var tag = new CompoundTag();
            tag.putString(TAG_TEXT, Component.Serializer.toJson(Component.literal(message),level.registryAccess()));
            tag.putString("billboard","center");
            tag.putString("alignment","center");
            tag.putInt("line_width",300);
            readAdditionalSaveData(tag);
            addTag("ccec_outpost_part");
            setPos(block.getX()+.5,block.getY()+1.65,block.getZ()+.5);
            setInvulnerable(true);
            level.addFreshEntity(this);
        }
        @Override public boolean shouldBeSaved() { return false; }
    }
}
