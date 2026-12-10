package com.example.examplemod.client.quests;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

final class CreateQuestOverviewScreen extends Screen {
    private static final int WIDTH = 1600;
    private static final int HEIGHT = 900;
    private static final long SLIDE_MS = 950;
    private static final long ERA_ZOOM_MS = 430;
    private static final long ERA_BLEND_MS = 230;
    private static final long GEAR_TURN_MS = 22_000;
    private static final int SLIDE_GEAR_RADIUS = 100;
    private static final int SLIDE_CLEARANCE = 156;
    private static final int GEAR_BELT_COVER = 87;
    private static final int GEAR_CELL = 256;
    private static final int GEAR_ATLAS_WIDTH = GEAR_CELL * 5;
    private static final int IDLER = 4;
    private static final int INK = 0xFFF1E4C9;
    private static final int AMBER = 0xFFE8B577;
    private static final ResourceLocation GEARS = ResourceLocation.fromNamespaceAndPath(
            "createcityexpansioncore", "textures/gui/create_quests/overview_gears.png");
    private static final EraGear[] ERAS = {
            new EraGear(800, 246, "Андезитовая эра", "andesite_alloy", 0xFFD5D7C1),
            new EraGear(1107, 461, "Медная эра", "spout", 0xFFF4BD9A),
            new EraGear(493, 461, "Латунная эра", "brass_casing", 0xFFE7CE91),
            new EraGear(800, 676, "Железнодорожная эра", "railway_casing", 0xFFBCDAE9)
    };
    // Two concentric pulley grooves at each hub keep the two runs distinct.
    private static final Belt[] BELTS = {new Belt(0, 2, 42), new Belt(1, 3, 42),
            new Belt(0, 1, 60), new Belt(2, 3, 60)};

    private final QuestWorkshopScreen workshop;
    private final long openedAt = Util.getMillis();
    private int keyboardTarget = -1;
    private int openingEra = -1;
    private long eraZoomAt;

    CreateQuestOverviewScreen(QuestWorkshopScreen workshop) {
        super(Component.literal("Древо Create"));
        this.workshop = workshop;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = Util.getMillis();
        long elapsed = now - openedAt;
        View view = view();
        if (openingEra >= 0) {
            renderEraTransition(g, view, elapsed, now - eraZoomAt);
            return;
        }
        float progress = Mth.clamp(elapsed / (float) SLIDE_MS, 0, 1);
        float slide = smoothStep(progress);
        float clearance = SLIDE_CLEARANCE * view.scale;
        float plateY = Mth.lerp(slide, height + clearance, -clearance);
        float seam = Mth.clamp(plateY, 0, height);
        int highlighted = progress < 1 ? -1
                : keyboardTarget >= 0 ? keyboardTarget : eraAt(view, mouseX, mouseY);

        if (seam > 0) {
            g.pose().pushPose();
            g.pose().translate(0, seam - height, 0);
            workshop.render(g, -1, -1, partialTick);
            g.pose().popPose();
        }

        if (seam < height) {
            g.pose().pushPose();
            g.pose().translate(0, seam, 0);
            g.fill(0, 0, width, height, 0xFF141B1A);
            g.pose().translate(view.x, view.y, 0);
            g.pose().scale(view.scale, view.scale, 1);
            renderTree(g, elapsed, highlighted);
            g.pose().popPose();
        }

        if (progress < 1) renderSlide(g, progress, plateY, view.scale);
    }

    private void renderEraTransition(GuiGraphics g, View view, long elapsed, long transitionAge) {
        float zoom = smoothStep(transitionAge / (float) ERA_ZOOM_MS);
        float blend = smoothStep((transitionAge - ERA_ZOOM_MS) / (float) ERA_BLEND_MS);
        EraGear selected = ERAS[openingEra];
        float centerX = Mth.lerp(zoom, selected.x, CreateQuestScreen.WHEEL_CENTER_X);
        float centerY = Mth.lerp(zoom, selected.y, CreateQuestScreen.wheelCenterY(openingEra));
        float scale = Mth.lerp(zoom, 1f, 258f / 117f);
        g.fill(0, 0, width, height, 0xFF111616);
        g.enableScissor(Math.round(view.x), Math.round(view.y),
                Math.round(view.x + WIDTH * view.scale), Math.round(view.y + HEIGHT * view.scale));
        try {
            g.pose().pushPose();
            g.pose().translate(view.x, view.y, 0);
            g.pose().scale(view.scale, view.scale, 1);
            if (blend < 1) {
                g.pose().pushPose();
                g.pose().translate(centerX, centerY, 0);
                g.pose().scale(scale, scale, 1);
                g.pose().translate(-selected.x, -selected.y, 0);
                renderTree(g, elapsed, openingEra);
                g.pose().popPose();
            }
            if (blend > 0) {
                g.pose().translate(0, 0, 350);
                RenderSystem.enableBlend();
                g.setColor(1, 1, 1, blend);
                g.blit(CreateQuestScreen.eraBackdrop(openingEra), 0, 0, 0, 0, WIDTH, HEIGHT, WIDTH, HEIGHT);
                g.setColor(1, 1, 1, 1);
            }
            g.pose().popPose();
        } finally {
            g.disableScissor();
        }
    }

    @Override
    public void tick() {
        if (openingEra >= 0 && Util.getMillis() - eraZoomAt >= ERA_ZOOM_MS + ERA_BLEND_MS) {
            int era = openingEra;
            openingEra = -1;
            minecraft.setScreen(new CreateQuestScreen(this, era));
        }
    }

    private static float smoothStep(float fraction) {
        float t = Mth.clamp(fraction, 0, 1);
        return t * t * (3 - 2 * t);
    }

    @SuppressWarnings("deprecation")
    private void renderTree(GuiGraphics g, long elapsed, int highlighted) {
        g.drawManaged(() -> {
            g.fillGradient(0, 0, WIDTH, HEIGHT, 0xFF29342F, 0xFF161E20);
            g.fillGradient(80, 102, 1520, 850, 0xFF283632, 0xFF1B2728);
            for (int x = 112; x < 1520; x += 32) {
                g.fill(x, 103, x + 1, 850, x % 128 == 112 ? 0x344C6968 : 0x24405756);
            }
            for (int y = 118; y < 850; y += 32) {
                g.fill(81, y, 1520, y + 1, y % 128 == 118 ? 0x344C6968 : 0x24405756);
            }
            g.renderOutline(80, 102, 1440, 748, 0xFF536661);
            g.fillGradient(18, 16, 1582, 83, 0xFF3C463D, 0xFF262F2D);
            g.renderOutline(18, 16, 1564, 67, 0xFF726D55);
            g.fill(221, 32, 222, 68, 0xFF666B5A);
            for (Belt belt : BELTS) renderBelt(g, belt, elapsed);
        });

        boolean railOpen = CreateQuestScreen.railAvailable();
        float rotation = (elapsed % GEAR_TURN_MS) * (360f / GEAR_TURN_MS);
        for (int i = 0; i < ERAS.length; i++) {
            EraGear era = ERAS[i];
            gear(g, i, era.x, era.y, highlighted == i ? 117 : 110, rotation);
        }
        for (Belt belt : BELTS) {
            EraGear from = ERAS[belt.from], to = ERAS[belt.to];
            float dx = to.x - from.x, dy = to.y - from.y;
            float offset = (belt.radius - 25) / (float) Math.hypot(dx, dy);
            float idlerRotation = (float) (elapsed * 360d * belt.radius / (25 * GEAR_TURN_MS) % 360);
            gear(g, IDLER, (from.x + to.x) / 2f + dy * offset, (from.y + to.y) / 2f - dx * offset,
                    27, idlerRotation);
        }
        for (int i = 0; i < ERAS.length; i++) {
            EraGear era = ERAS[i];
            drawEraLabel(g, era, highlighted == i);
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", era.item));
            g.pose().pushPose();
            g.pose().translate(era.x - 23, era.y - 23, 0);
            g.pose().scale(2.875f, 2.875f, 1);
            g.renderItem(new ItemStack(item), 0, 0);
            g.pose().popPose();
        }
        if (!railOpen) {
            centered(g, "Закрыто · предпросмотр", ERAS[3].x, 826, AMBER, 1.7f);
        }
        text(g, "‹  Мастерская", 53, 41, INK, 2.2f);
        text(g, "Create", 248, 35, INK, 3.15f);
        centered(g, "Выбери эру", WIDTH / 2, 43, 0xFFD4DAD1, 2.15f);
    }

    private static void renderBelt(GuiGraphics g, Belt belt, long elapsed) {
        EraGear from = ERAS[belt.from], to = ERAS[belt.to];
        float x = to.x - from.x, y = to.y - from.y;
        float length = (float) Math.hypot(x, y);
        int radius = belt.radius;
        int innerEdge = radius - 8;
        int inset = (int) Math.ceil(Math.sqrt(GEAR_BELT_COVER * GEAR_BELT_COVER - innerEdge * innerEdge));
        int end = (int) Math.floor(length) - inset;
        // The hidden wraps still count toward the phase on each visible strand.
        float wrapLength = Mth.PI * radius;
        float perimeter = 2 * (length + wrapLength);
        int links = Math.round(perimeter / 13);
        float pitch = perimeter / links;
        float phase = (float) ((elapsed * (2 * Math.PI / GEAR_TURN_MS) * radius) % pitch);
        g.pose().pushPose();
        g.pose().translate(from.x, from.y, 0);
        g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y, x)));
        beltStrand(g, inset, end, -radius, pitch, phase);
        beltStrand(g, inset, end, radius, pitch, 2 * length + wrapLength - phase);
        g.pose().popPose();
    }

    private static void beltStrand(GuiGraphics g, int start, int end, int y, float pitch, float phase) {
        g.fill(start, y - 7, end, y + 8, 0xFF171D1C);
        g.fill(start, y - 5, end, y + 6, 0xFF75634B);
        g.fill(start, y - 3, end, y + 4, 0xFF574634);
        float first = phase + Mth.floor((start - 2 - phase) / pitch) * pitch;
        for (float x = first; x < end + 2; x += pitch) {
            int left = Math.max(start, Math.round(x - 2));
            int right = Math.min(end, Math.round(x + 2));
            if (left < right) g.fill(left, y - 5, right, y + 6, 0xFF392F28);
        }
    }

    private void drawEraLabel(GuiGraphics g, EraGear era, boolean highlighted) {
        float scale = 2.5f;
        int half = Math.round(font.width(era.name) * scale / 2) + 16;
        int y = era.y + 91;
        g.fillGradient(era.x - half, y, era.x + half, y + 41,
                highlighted ? 0xFF4D4940 : 0xFF303A36, 0xFF222A28);
        g.renderOutline(era.x - half, y, half * 2, 41, highlighted ? era.color : 0xFF687468);
        centered(g, era.name, era.x, y + 10, era.color, scale);
    }

    static void gear(GuiGraphics g, int tile, float x, float y, float radius, float rotation) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().mulPose(Axis.ZP.rotationDegrees(rotation));
        float scale = radius / 101;
        g.pose().scale(scale, scale, 1);
        RenderSystem.enableBlend();
        g.blit(GEARS, -128, -128, tile * GEAR_CELL, 0, GEAR_CELL, GEAR_CELL, GEAR_ATLAS_WIDTH, GEAR_CELL);
        g.pose().popPose();
    }

    @SuppressWarnings("deprecation")
    private void renderSlide(GuiGraphics g, float progress, float plateY, float scale) {
        int plateWidth = (int) Math.ceil(width / scale);
        g.pose().pushPose();
        g.pose().translate(0, plateY, 300);
        g.pose().scale(scale, scale, 1);
        g.drawManaged(() -> drawSlidePlate(g, plateWidth));
        for (int side = -1; side <= 1; side += 2) {
            float x = side < 0 ? 37 : plateWidth - 37;
            float spin = side * (25 + progress * 320);
            gear(g, IDLER, x, 0, SLIDE_GEAR_RADIUS, spin);
            for (int i = 0; i < 14; i++) {
                spark(g, i, side, x - side * 80, progress);
            }
        }
        g.pose().popPose();
    }

    private static void drawSlidePlate(GuiGraphics g, int width) {
        g.fill(0, -38, width, 42, 0xFF14191A);
        g.fillGradient(0, -33, width, 34, 0xFF879088, 0xFF303836);
        g.fill(0, -32, width, -29, 0xFFD0C5AA);
        g.fill(0, -24, width, -21, 0xFF48514C);
        g.fill(0, 25, width, 27, 0xFFAB9C7B);
        g.fill(0, 32, width, 36, 0xFF242927);
        for (int x = 172; x < width - 125; x += 158) {
            g.fill(x - 6, -6, x + 7, 7, 0xFF292E2C);
            g.fillGradient(x - 4, -4, x + 5, 5, 0xFFB3AA95, 0xFF5C5C51);
            g.fill(x - 2, 0, x + 3, 1, 0xFF3D4037);
        }
    }

    private static void spark(GuiGraphics g, int i, int side, float x, float progress) {
        float age = (progress - (0.15f + i % 7 * 0.082f)) * 3.2f;
        if (age <= 0 || age >= 1) return;
        float vx = -side * (40 + i * 12);
        float vy = (i % 7 - 3) * 31;
        float dx = vx * age;
        float dy = vy * age + 65 * age * age;
        int color = opacity(i % 3 == 0 ? 0xFFFFDF9D : 0xFFFFA65D, (1 - age) * 245);
        g.pose().pushPose();
        g.pose().translate(x + dx, 17 + dy, 0);
        g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(vy + 130 * age, vx)));
        g.fill(-13 - i % 4 * 3, -1, 2, 2, color);
        g.pose().popPose();
    }

    private static int opacity(int color, float alpha) {
        return (color & 0xFFFFFF) | Math.round(alpha) << 24;
    }

    private void centered(GuiGraphics g, String value, int x, int y, int color, float scale) {
        text(g, value, x - Math.round(font.width(value) * scale / 2), y, color, scale);
    }

    private void text(GuiGraphics g, String value, int x, int y, int color, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, value, 0, 0, color, true);
        g.pose().popPose();
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        keyboardTarget = -1;
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(mouseX, mouseY, button);
        if (openingEra >= 0 || Util.getMillis() - openedAt < SLIDE_MS) return true;
        View view = view();
        double x = (mouseX - view.x) / view.scale, y = (mouseY - view.y) / view.scale;
        if (x >= 32 && x <= 220 && y >= 20 && y <= 80) {
            onClose();
            return true;
        }
        int era = eraAt(view, mouseX, mouseY);
        if (era < 0) return super.mouseClicked(mouseX, mouseY, button);
        openEra(era);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (openingEra >= 0) {
            if (key == GLFW.GLFW_KEY_ESCAPE) openingEra = -1;
            return true;
        }
        if (Util.getMillis() - openedAt < SLIDE_MS && key != GLFW.GLFW_KEY_ESCAPE) return true;
        if (key == GLFW.GLFW_KEY_TAB || key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT
                || key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            boolean backwards = key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_UP
                    || (key == GLFW.GLFW_KEY_TAB && hasShiftDown());
            keyboardTarget = keyboardTarget < 0 ? (backwards ? ERAS.length - 1 : 0)
                    : Math.floorMod(keyboardTarget + (backwards ? -1 : 1), ERAS.length);
            return true;
        }
        if (keyboardTarget >= 0 && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE)) {
            openEra(keyboardTarget);
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private void openEra(int era) {
        keyboardTarget = -1;
        openingEra = era;
        eraZoomAt = Util.getMillis();
    }

    private int eraAt(View view, double mouseX, double mouseY) {
        double x = (mouseX - view.x) / view.scale, y = (mouseY - view.y) / view.scale;
        for (int i = 0; i < ERAS.length; i++) {
            EraGear era = ERAS[i];
            if (Math.hypot(x - era.x, y - era.y) <= 116
                    || (y >= era.y + 91 && y <= era.y + 132
                        && Math.abs(x - era.x) <= font.width(era.name) * 1.25f + 16)) {
                return i;
            }
        }
        return -1;
    }

    private View view() {
        float scale = Math.min(width / (float) WIDTH, height / (float) HEIGHT);
        return new View((width - WIDTH * scale) / 2, (height - HEIGHT * scale) / 2, scale);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(workshop);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record EraGear(int x, int y, String name, String item, int color) {}

    private record Belt(int from, int to, int radius) {}

    private record View(float x, float y, float scale) {}
}
