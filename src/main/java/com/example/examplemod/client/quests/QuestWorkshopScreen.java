package com.example.examplemod.client.quests;

import com.google.gson.Gson;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

public final class QuestWorkshopScreen extends Screen {
    private static final String NAMESPACE = "createcityexpansioncore";
    private static final String TEXT = "screen.createcityexpansioncore.quest_workshop";
    private static final String TEXTURES = "textures/gui/quest_workshop/";
    private static final ResourceLocation SCENE = ResourceLocation.fromNamespaceAndPath(NAMESPACE, TEXTURES + "scene.png");
    private static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath(NAMESPACE, TEXTURES + "atlas.png");
    private static final int SCENE_WIDTH = 1672;
    private static final int SCENE_HEIGHT = 941;
    private static final int ATLAS_SIZE = 2048;
    private static final int MATTE = 0xFF101015;
    private static final int TOOLTIP_BACKGROUND = 0xF51B1511;
    private static final int TOOLTIP_TEXT = 0xFFEDE0C8;
    private static final float HOVER_GROWTH = 0.067f;

    private final Layout layout = WorkshopAssets.LAYOUT;
    private final Screen parent;
    private final float[] hoverProgress = new float[layout.branches().length];
    private final long openedAt = Util.getMillis();
    private long lastFrame = openedAt;
    private int keyboardTarget = -1;

    public QuestWorkshopScreen() {
        this(null);
    }

    public QuestWorkshopScreen(Screen parent) {
        super(Component.translatable(TEXT));
        this.parent = parent;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        Viewport view = viewport(width, height);
        int selected = keyboardTarget >= 0 ? keyboardTarget : branchAt(view, mouseX, mouseY);
        long now = Util.getMillis();
        float step = Mth.clamp((now - lastFrame) / 155.0f, 0.0f, 0.35f);
        lastFrame = now;

        graphics.fill(0, 0, width, height, MATTE);
        view.push(graphics);
        drawScene(graphics);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        float flicker = lampDip(now - openedAt);
        if (flicker > 0.0f) {
            blit(graphics, layout.flicker(), flicker);
        }

        for (int i = 0; i < hoverProgress.length; i++) {
            float progress = hoverProgress[i] + (i == selected ? step : -step);
            hoverProgress[i] = Mth.clamp(progress, 0.0f, 1.0f);
            Branch branch = layout.branches()[i];
            float strength = ease(hoverProgress[i]);
            float phase = (now - openedAt) * Mth.TWO_PI / 2625.0f + i * 1.17f;
            float pulse = (Mth.sin(phase) + 1.0f) * 0.5f;
            if (strength < 1.0f) {
                blit(graphics, branch.glint(), (0.42f + 0.5f * pulse * pulse) * (1.0f - strength));
            }
            if (strength > 0.0f) {
                drawHighlighted(graphics, branch, strength);
            }
        }

        if (selected >= 0 && hoverProgress[selected] > 0.0f) {
            drawTooltip(graphics, layout.branches()[selected]);
        }
        graphics.pose().popPose();
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        keyboardTarget = -1;
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            int selected = branchAt(viewport(width, height), mouseX, mouseY);
            if (selected >= 0) {
                openBranch(selected);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_TAB || key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
            boolean backwards = key == GLFW.GLFW_KEY_LEFT || (key == GLFW.GLFW_KEY_TAB && hasShiftDown());
            int count = layout.branches().length;
            if (keyboardTarget < 0) {
                keyboardTarget = backwards ? count - 1 : 0;
            } else {
                keyboardTarget = Math.floorMod(keyboardTarget + (backwards ? -1 : 1), count);
            }
            return true;
        }
        if (keyboardTarget >= 0 && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER
                || key == GLFW.GLFW_KEY_SPACE)) {
            openBranch(keyboardTarget);
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private void openBranch(int index) {
        Branch branch = layout.branches()[index];
        Minecraft.getInstance().setScreen("create".equals(branch.id())
                ? new CreateQuestOverviewScreen(this) : new BranchScreen(this, branch));
    }

    private int branchAt(Viewport view, double mouseX, double mouseY) {
        double x = (mouseX - view.x()) / view.scale();
        double y = (mouseY - view.y()) / view.scale();
        for (int i = 0; i < layout.branches().length; i++) {
            Branch branch = layout.branches()[i];
            if (branch.contains(x, y)) {
                return i;
            }
        }
        return -1;
    }

    private static Viewport viewport(int width, int height) {
        float scale = Math.min(width / (float) SCENE_WIDTH, height / (float) SCENE_HEIGHT);
        return new Viewport((width - SCENE_WIDTH * scale) * 0.5f, (height - SCENE_HEIGHT * scale) * 0.5f, scale);
    }

    private static void drawScene(GuiGraphics graphics) {
        graphics.blit(SCENE, 0, 0, 0, 0, SCENE_WIDTH, SCENE_HEIGHT, SCENE_WIDTH, SCENE_HEIGHT);
    }

    private static void drawHighlighted(GuiGraphics graphics, Branch branch, float strength) {
        blit(graphics, branch.erased(), Math.min(strength * 4.0f, 1.0f));
        graphics.pose().pushPose();
        int x = branch.pivot()[0], y = branch.pivot()[1];
        float scale = 1.0f + HOVER_GROWTH * strength;
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1.0f);
        graphics.pose().translate(-x, -y, 0);
        blit(graphics, branch.hover(), 1.0f);
        graphics.pose().popPose();
    }

    private static void blit(GuiGraphics graphics, Region region, float opacity) {
        graphics.setColor(1.0f, 1.0f, 1.0f, opacity);
        graphics.blit(ATLAS, region.x(), region.y(), region.u(), region.v(), region.w(), region.h(), ATLAS_SIZE, ATLAS_SIZE);
        graphics.setColor(1.0f, 1.0f, 1.0f, 1.0f);
    }

    private void drawTooltip(GuiGraphics graphics, Branch branch) {
        Component action = Component.translatable(TEXT + ".open_branch");
        float titleScale = 3.0f;
        float actionScale = 2.0f;
        int boxWidth = Math.max(238, 44 + (int) Math.ceil(
                Math.max(font.width(branch.name()) * titleScale, font.width(action) * actionScale)));
        int center = Mth.clamp(branch.tip()[0], boxWidth / 2 + 22, SCENE_WIDTH - boxWidth / 2 - 22);
        int top = branch.tip()[1];
        int left = center - boxWidth / 2;
        int right = left + boxWidth;
        graphics.fill(left, top, right, top + 68, 0xFF000000 | branch.color());
        graphics.fill(left + 2, top + 2, right - 2, top + 66, TOOLTIP_BACKGROUND);
        graphics.pose().pushPose();
        graphics.pose().translate(center, top + 11, 0);
        graphics.pose().scale(titleScale, titleScale, 1.0f);
        graphics.drawCenteredString(font, branch.name(), 0, 0, 0xFF000000 | branch.color());
        graphics.pose().popPose();
        graphics.pose().pushPose();
        graphics.pose().translate(center, top + 43, 0);
        graphics.pose().scale(actionScale, actionScale, 1.0f);
        graphics.drawCenteredString(font, action, 0, 0, TOOLTIP_TEXT);
        graphics.pose().popPose();
    }

    private static float ease(float progress) {
        return progress * progress * (3.0f - 2.0f * progress);
    }

    private static float lampDip(long elapsed) {
        long cycle = elapsed / 17_000;
        long offset = (cycle * 2381) % 4100;
        long time = elapsed % 17_000 - offset;
        return softDip(time, 810, 250) + 0.4f * softDip(time, 1190, 160);
    }

    private static float softDip(long time, int center, int radius) {
        float distance = Math.abs(time - center) / (float) radius;
        return distance < 1.0f ? 0.5f + 0.5f * Mth.cos(distance * Mth.PI) : 0.0f;
    }

    private record Viewport(float x, float y, float scale) {
        void push(GuiGraphics graphics) {
            graphics.pose().pushPose();
            graphics.pose().translate(x, y, 0);
            graphics.pose().scale(scale, scale, 1.0f);
        }
    }

    private record Layout(Branch[] branches, Region flicker) {}

    private record Region(int x, int y, int w, int h, int u, int v) {
        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private record Branch(String id, String name, int color, int[] pivot, int[] tip, int[][] outline,
                          Region erased, Region hover, Region glint) {
        boolean contains(double x, double y) {
            if (!erased.contains(x, y)) {
                return false;
            }
            boolean inside = false;
            int[] previous = outline[outline.length - 1];
            for (int[] point : outline) {
                if ((point[1] > y) != (previous[1] > y)
                        && x < point[0] + (y - point[1]) * (previous[0] - point[0]) / (previous[1] - point[1])) {
                    inside = !inside;
                }
                previous = point;
            }
            return inside;
        }
    }

    private static final class WorkshopAssets {
        private static final Layout LAYOUT = readLayout();

        private static Layout readLayout() {
            String path = "/assets/" + NAMESPACE + "/quest_workshop/layout.json";
            try (InputStream stream = QuestWorkshopScreen.class.getResourceAsStream(path)) {
                if (stream == null) {
                    throw new IOException("Missing " + path);
                }
                return new Gson().fromJson(new InputStreamReader(stream, StandardCharsets.UTF_8), Layout.class);
            } catch (IOException error) {
                throw new UncheckedIOException("Unable to read the quest workshop layout", error);
            }
        }
    }

    private static final class BranchScreen extends Screen {
        private final QuestWorkshopScreen workshop;
        private final Branch branch;

        private BranchScreen(QuestWorkshopScreen workshop, Branch branch) {
            super(Component.literal(branch.name()));
            this.workshop = workshop;
            this.branch = branch;
        }

        @Override
        protected void init() {
            addRenderableWidget(Button.builder(Component.translatable(TEXT + ".back"), button -> onClose())
                    .bounds(width / 2 - 72, height / 2 + 40, 144, 20).build());
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            graphics.fill(0, 0, width, height, MATTE);
            viewport(width, height).push(graphics);
            drawScene(graphics);
            graphics.pose().popPose();
            graphics.fill(0, 0, width, height, 0xA60C0A0A);
            int panelWidth = Math.min(width - 20, 330);
            int left = (width - panelWidth) / 2;
            int top = height / 2 - 67;
            graphics.fill(left, top, left + panelWidth, top + 137, 0xFF000000 | branch.color());
            graphics.fill(left + 1, top + 1, left + panelWidth - 1, top + 136, 0xF51B1511);
            graphics.drawCenteredString(font, getTitle(), width / 2, top + 18, 0xFF000000 | branch.color());
            Component message = Component.translatable(TEXT + ".no_quests");
            var lines = font.split(message, panelWidth - 24);
            int y = top + 49;
            for (var line : lines) {
                graphics.drawCenteredString(font, line, width / 2, y, TOOLTIP_TEXT);
                y += font.lineHeight + 2;
            }
            super.render(graphics, mouseX, mouseY, partialTick);
        }

        @Override
        public void onClose() {
            Minecraft.getInstance().setScreen(workshop);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
