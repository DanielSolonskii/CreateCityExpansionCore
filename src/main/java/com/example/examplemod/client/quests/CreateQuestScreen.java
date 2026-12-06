package com.example.examplemod.client.quests;

import com.example.examplemod.quests.CreateQuestProgress;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public final class CreateQuestScreen extends Screen {
    private static final int WIDTH = 1600;
    private static final int HEIGHT = 900;
    static final int WHEEL_CENTER_X = 770;
    private static final int TEXT = 0xFFF0E9D7;
    private static final int MUTED = 0xFFB9C5BE;
    private static final int GOOD = 0xFFAFD594;
    private static final int WAIT = 0xFFE2B889;
    private static final int CARD_X = 1202;
    private static final int CARD_RIGHT = 1541;
    private static final int RAIL_X = WHEEL_CENTER_X;
    private static final int RAIL_Y = 515;
    private static final long BELT_PULSE_MS = 520;
    private static final long HUB_FLASH_MS = 420;
    private static final long CARD_REVEAL_MS = 190;
    private static final RailInput CASING_INPUT = new RailInput(485, "Корпус", CreateQuestProgress.BRASS_CASING, 0xFFF5D58B);
    private static final RailInput SPOUT_INPUT = new RailInput(1055, "Дозатор", CreateQuestProgress.SPOUT, 0xFFFFBD9C);
    private static final int[] ERA_X = {198, 279, 117, 198};
    private static final int[] ERA_Y = {307, 447, 447, 587};
    private static final List<List<EraLink>> ERA_LINKS = List.of(
            List.of(new EraLink(485, 700, 45, 2), new EraLink(1055, 700, 45, 1)),
            List.of(new EraLink(485, 307, 44, 0), new EraLink(485, 737, 46, 3)),
            List.of(new EraLink(1055, 307, 44, 0), new EraLink(1055, 737, 46, 3)),
            List.of(new EraLink(485, 307, 46, 2), new EraLink(1055, 307, 46, 1)));
    private static final Era[] ERAS = {
        new Era("andesite", 504, 0xFFE9C993, List.of(
                node(0, "Андезитовый сплав", "andesite_alloy"), node(2, "Источники вращения", "hand_crank", "water_wheel", "windmill_bearing"),
                node(4, "Вал", "shaft", "cogwheel", "belt_connector"),
                node(6, "Шлюзы, жёлобы и туннели", "andesite_funnel", "gearbox", "chute", "andesite_tunnel"),
                node(8, "Пресс и смешиватель", "mechanical_press", "mechanical_mixer", "encased_fan"),
                new Node(-1, "Горелка всполоха", 0, "blaze_burner"))),
        new Era("copper", 490, 0xFFFFBD9C, List.of(
                node(0, "Труба и помпа", "fluid_pipe", "mechanical_pump"), node(2, "Жидкостный бак", "fluid_tank"),
                node(4, "Паровой двигатель", "steam_engine"), node(5, "Катушка и осушитель", "hose_pulley", "item_drain"),
                new Node(6, "Дозатор", CreateQuestProgress.SPOUT, "spout"),
                new Node(-1, "Паровой котёл", 0, "fluid_tank", "blaze_burner"))),
        new Era("brass", 490, 0xFFF5D58B, List.of(
                node(0, "Латунный слиток", "brass_ingot"),
                node(2, "Управление", "content_observer", "stockpile_switch", "sequenced_gearshift"),
                node(3, "Латунная логистика", "brass_funnel", "brass_tunnel", "smart_chute"),
                new Node(4, "Латунный корпус", CreateQuestProgress.BRASS_CASING, "brass_casing"),
                node(6, "Активатор и сборщик", "deployer", "mechanical_crafter"),
                node(8, "Рука и регулятор", "mechanical_arm", "rotation_speed_controller"))),
        new Era("rail", 515, 0xFFBFD9E8, List.of(
                new Node(-1, "Железнодорожный корпус", 0, "railway_casing"),
                node(0, "Железнодорожный путь", "track"), node(2, "Контроллер поезда", "controls"),
                node(3, "Сборка поезда"), node(4, "ЖД-станция", "track_station", "track_signal"),
                node(6, "Прочный лист", "sturdy_sheet")))
    };
    private static Connection progressConnection;
    private static int latestFlags;
    private static int pendingRailPulses;
    private static boolean pendingHubFlash;
    private static long casingPulseAt;
    private static long spoutPulseAt;
    private static long hubFlashAt;

    private final Screen parent;
    private final long cardRevealAt;
    private int eraIndex;
    private int selected;

    public CreateQuestScreen(Screen parent) {
        this(parent, 0);
    }

    CreateQuestScreen(Screen parent, int era) {
        super(Component.literal("Квесты Create"));
        this.parent = parent;
        this.cardRevealAt = parent instanceof CreateQuestOverviewScreen ? Util.getMillis() : -1;
        selectEra(era);
    }

    static int wheelCenterY(int era) {
        return ERAS[era].y;
    }

    static ResourceLocation eraBackdrop(int era) {
        return ERAS[era].texture();
    }

    public static void acceptProgress(Connection connection, int flags) {
        var listener = Minecraft.getInstance().getConnection();
        if (listener != null && listener.getConnection() == connection) {
            int received = flags & CreateQuestProgress.RAIL_REQUIREMENTS;
            if (progressConnection == connection) {
                pendingRailPulses |= received & ~latestFlags;
                pendingHubFlash |= railOpen(received) && !railOpen(latestFlags);
            } else {
                pendingRailPulses = 0;
                pendingHubFlash = false;
                casingPulseAt = spoutPulseAt = hubFlashAt = 0;
            }
            progressConnection = connection;
            latestFlags = received;
        }
    }

    private static int progress() {
        var listener = Minecraft.getInstance().getConnection();
        return listener != null && listener.getConnection() == progressConnection ? latestFlags : 0;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        View view = view();
        Era era = ERAS[eraIndex];
        int flags = progress();
        g.fill(0, 0, width, height, 0xFF111616);
        g.pose().pushPose();
        g.pose().translate(view.x, view.y, 0);
        g.pose().scale(view.scale, view.scale, 1);
        g.blit(era.texture(), 0, 0, 0, 0, WIDTH, HEIGHT, WIDTH, HEIGHT);
        if (parent instanceof CreateQuestOverviewScreen) {
            g.fillGradient(35, 23, 171, 63, 0xFF313935, 0xFF27302B);
            text(g, "‹  Древо", 45, 36, TEXT, 2.0f);
        }

        if (!railOpen(flags)) {
            frame(g, 142, 619, 112, 28, 0xFF3B3028, 0xFF655445);
            centeredText(g, "Закрыто", 198, 626, WAIT, 1.65f);
        }

        Node active = era.nodes.get(selected);
        int hover = hitNode(era, view.localX(mouseX), view.localY(mouseY));
        for (int index = 0; index < era.nodes.size(); index++) {
            Node node = era.nodes.get(index);
            int x = node.x(), y = node.y(era);
            if (index == selected || index == hover) {
                highlightSocket(g, era, node, index == selected);
            }
            if (node.flag != 0 && (flags & node.flag) != 0) {
                frame(g, x + 19, y - 33, 22, 22, 0xFF2A3F30, GOOD);
                check(g, x + 30, y - 22, GOOD);
            }
        }

        if (eraIndex == 3) {
            renderRailInputs(g, flags);
        } else if (eraIndex == 1 || eraIndex == 2) {
            centeredText(g, railLabel(flags), eraIndex == 1 ? 485 : 1055, 806,
                    railOpen(flags) ? GOOD : WAIT, 1.65f);
        }
        for (EraLink link : ERA_LINKS.get(eraIndex)) {
            if (link.toAndesite()) {
                drawAndesiteLink(g, link, link.contains(view.localX(mouseX), view.localY(mouseY)));
            }
        }

        details(g, era, active, flags);
        if (cardRevealAt >= 0) {
            long age = Util.getMillis() - cardRevealAt;
            if (age < CARD_REVEAL_MS) revealCard(g, era.texture(), 1 - age / (float) CARD_REVEAL_MS);
        }
        g.pose().popPose();
    }

    @SuppressWarnings("deprecation")
    private void drawAndesiteLink(GuiGraphics g, EraLink link, boolean hovered) {
        int color = hovered ? TEXT : MUTED;
        CreateQuestOverviewScreen.gear(g, 0, link.x, link.y, link.radius, 0);
        g.drawManaged(() -> {
            disk(g, link.x, link.y, 22, 0xFF202B29);
            ring(g, link.x, link.y, 22, 2, color);
            if (hovered) ring(g, link.x, link.y, link.radius + 3, 2, color);
        });
        centeredText(g, "‹", link.x, link.y - 13, color, 3);
        centeredText(g, "Андезитовая эра", link.x, link.y + 49, color, 1.75f);
    }

    private static void revealCard(GuiGraphics g, ResourceLocation texture, float remaining) {
        int x = 1195, y = 117;
        g.pose().pushPose();
        g.pose().translate(0, 0, 350);
        RenderSystem.enableBlend();
        g.setColor(1, 1, 1, remaining * remaining);
        g.blit(texture, x, y, x, y, 363, 738, WIDTH, HEIGHT);
        g.setColor(1, 1, 1, 1);
        g.pose().popPose();
    }

    private void details(GuiGraphics g, Era era, Node node, int flags) {
        paragraph(g, node.title, CARD_X, 126, CARD_RIGHT - CARD_X, TEXT, 2.85f, true);
        divider(g, 198);
        int x = CARD_X;
        for (String icon : node.items) {
            frame(g, x, 219, 72, 72, 0xFF2A302B, 0xFF655E4B);
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("create", icon));
            if (item != net.minecraft.world.item.Items.AIR) {
                g.pose().pushPose();
                g.pose().translate(x + 12, 231, 0);
                g.pose().scale(3, 3, 1);
                g.renderItem(new ItemStack(item), 0, 0);
                g.pose().popPose();
            }
            x += 84;
        }

        boolean ready = node.flag != 0 && (flags & node.flag) != 0;
        if (node.flag == CreateQuestProgress.SPOUT) {
            int y = questAction(g, era.color, "Пропусти обсидиановый порошок под дозатором с лавой.");
            y = paragraph(g, "500 мБ лавы. Засчитывается первый шаг рецепта «Прочный лист».", y, MUTED);
            y = paragraph(g, "Старый дозатор без владельца можно привязать через Shift + ПКМ пустой рукой.", y + 9, MUTED);
            taskProgress(g, ready, y + 14);
            railDetails(g, flags, y + 60);
        } else if (node.flag == CreateQuestProgress.BRASS_CASING) {
            int y = questAction(g, era.color, "Примени латунный слиток к обтёсанной древесине.");
            y = paragraph(g, "Подойдёт и обтёсанное бревно. Зачёт после превращения блока в корпус.", y, MUTED);
            taskProgress(g, ready, y + 14);
            railDetails(g, flags, y + 60);
        } else if (eraIndex == 3 && node.slot == -1) {
            railDetails(g, flags, 316);
            paragraph(g, "Прочный лист связан с ЖД-корпусом, а корпус — со станцией.", 506, MUTED);
        } else {
            paragraph(g, eraIndex == 3 && !railOpen(flags)
                    ? "Предпросмотр закрытой эры. Сначала выполни оба условия перехода."
                    : "Квест на этапе подготовки.", 326, MUTED);
        }
    }

    private int questAction(GuiGraphics g, int accent, String action) {
        text(g, "Для зачёта", CARD_X, 316, accent, 2.0f);
        g.fill(CARD_X, 349, CARD_X + 3, 422, accent);
        int bottom = paragraph(g, action, CARD_X + 13, 348, CARD_RIGHT - CARD_X - 13, TEXT, 2.45f, true);
        return Math.max(422, bottom) + 12;
    }

    private void taskProgress(GuiGraphics g, boolean ready, int y) {
        text(g, ready ? "Выполнено · 1/1" : "В процессе · 0/1", CARD_X, y, ready ? GOOD : WAIT, 2.1f);
        g.fill(CARD_X, y + 26, CARD_RIGHT, y + 32, ready ? GOOD : 0xFF37403A);
    }

    private void railDetails(GuiGraphics g, int flags, int y) {
        divider(g, y);
        text(g, "Переход в ЖД-эру", CARD_X, y + 12, TEXT, 2.2f);
        readyRow(g, "Дозатор", (flags & CreateQuestProgress.SPOUT) != 0, y + 44);
        readyRow(g, "Латунный корпус", (flags & CreateQuestProgress.BRASS_CASING) != 0, y + 87);
        text(g, railLabel(flags), CARD_X, y + 139, railOpen(flags) ? GOOD : WAIT, 2.1f);
    }

    private void readyRow(GuiGraphics g, String name, boolean ready, int y) {
        int color = ready ? GOOD : WAIT;
        frame(g, CARD_X, y, CARD_RIGHT - CARD_X, 37, ready ? 0xFF2B3E31 : 0xFF343028, ready ? 0xFF647B53 : 0xFF705A46);
        text(g, name, CARD_X + 12, y + 10, TEXT, 2.0f);
        String state = ready ? "Готов" : "Ожидает";
        float scale = 1.9f;
        text(g, state, CARD_RIGHT - 12 - Math.round(font.width(state) * scale), y + 10, color, scale);
    }

    private static String railLabel(int flags) {
        return Integer.bitCount(flags) + " из 2 · " + (railOpen(flags) ? "Доступно" : "Закрыто");
    }

    private static boolean railOpen(int flags) {
        return flags == CreateQuestProgress.RAIL_REQUIREMENTS;
    }

    static boolean railAvailable() {
        return railOpen(progress());
    }

    private void divider(GuiGraphics g, int y) {
        g.fill(CARD_X, y, CARD_RIGHT, y + 1, 0xFF65756D);
    }

    private static void frame(GuiGraphics g, int x, int y, int w, int h, int fill, int border) {
        g.fill(x, y, x + w, y + h, fill);
        g.renderOutline(x, y, w, h, border);
    }

    private int paragraph(GuiGraphics g, String str, int y, int color) {
        return paragraph(g, str, CARD_X, y, CARD_RIGHT - CARD_X, color, 2.0f, false);
    }

    private int paragraph(GuiGraphics g, String str, int x, int y, int width, int color, float scale, boolean bold) {
        var content = Component.literal(str).withStyle(style -> style.withBold(bold));
        for (var line : font.split(content, (int) (width / scale))) {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, line, 0, 0, color, false);
            g.pose().popPose();
            y += Math.round(11 * scale);
        }
        return y;
    }

    private void centeredText(GuiGraphics g, String str, int x, int y, int color, float scale) {
        text(g, str, x - Math.round(font.width(str) * scale / 2), y, color, scale);
    }

    @SuppressWarnings("deprecation")
    private static void highlightSocket(GuiGraphics g, Era era, Node node, boolean selected) {
        int x = node.x();
        int y = node.y(era);
        int accent = tint(era.color, selected ? 255 : 170);
        g.drawManaged(() -> {
            if (node.slot < 0) {
                int radius = switch (era.id) {
                    case "andesite" -> 42;
                    case "rail" -> 47;
                    default -> 59;
                };
                ring(g, x, y, radius + 2, 4, tint(accent, selected ? 72 : 45));
                ring(g, x, y, radius, selected ? 2 : 1, accent);
                return;
            }

            boolean narrow = "brass".equals(era.id) && (node.slot == 2 || node.slot == 3 || node.slot == 8);
            int edgeX = narrow ? 21 : 24;
            int edgeY = narrow ? 27 : 29;
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().mulPose(Axis.ZP.rotation((float) node.angle()));
            socketRim(g, edgeX + 1, edgeY + 1, 4, tint(accent, selected ? 88 : 52));
            socketRim(g, edgeX, edgeY, selected ? 2 : 1, accent);
            g.pose().popPose();
        });
    }

    private static void socketRim(GuiGraphics g, int x, int y, int thickness, int color) {
        g.fill(-x + 5, -y, x - 5, -y + thickness, color);
        g.fill(-x + 5, y - thickness, x - 5, y, color);
        g.fill(-x, -y + 5, -x + thickness, y - 5, color);
        g.fill(x - thickness, -y + 5, x, y - 5, color);
        for (int sx : new int[]{-1, 1}) {
            for (int sy : new int[]{-1, 1}) {
                stroke(g, sx * (x - 5), sy * (y - 1), sx * (x - 1), sy * (y - 5), thickness, color);
            }
        }
    }

    private void renderRailInputs(GuiGraphics g, int flags) {
        long now = Util.getMillis();
        if ((pendingRailPulses & CASING_INPUT.flag) != 0) casingPulseAt = now;
        if ((pendingRailPulses & SPOUT_INPUT.flag) != 0) spoutPulseAt = now;
        pendingRailPulses = 0;
        if (pendingHubFlash) {
            hubFlashAt = Math.max(casingPulseAt, spoutPulseAt) + BELT_PULSE_MS;
            pendingHubFlash = false;
        }

        beltPulse(g, CASING_INPUT, casingPulseAt, now);
        beltPulse(g, SPOUT_INPUT, spoutPulseAt, now);
        readinessLamp(g, CASING_INPUT, (flags & CASING_INPUT.flag) != 0);
        readinessLamp(g, SPOUT_INPUT, (flags & SPOUT_INPUT.flag) != 0);
        long elapsed = now - hubFlashAt;
        if (hubFlashAt != 0 && elapsed >= 0 && elapsed < HUB_FLASH_MS) {
            hubFlash(g, elapsed / (float) HUB_FLASH_MS);
        }
    }

    @SuppressWarnings("deprecation")
    private static void hubFlash(GuiGraphics g, float fraction) {
        int alpha = Math.round(190 * (float) Math.sin(Math.PI * fraction));
        g.drawManaged(() -> {
            ring(g, RAIL_X, RAIL_Y, 48, 8, tint(GOOD, alpha / 3));
            ring(g, RAIL_X, RAIL_Y, 47, 3, tint(TEXT, alpha));
            ring(g, RAIL_X, RAIL_Y, 55 + Math.round(fraction * 13), 2, tint(GOOD, alpha));
        });
    }

    private static void beltPulse(GuiGraphics g, RailInput input, long start, long now) {
        long elapsed = now - start;
        if (start == 0 || elapsed < 0 || elapsed >= BELT_PULSE_MS) return;
        float fraction = elapsed / (float) BELT_PULSE_MS;
        float head = 0.12f + fraction * 0.64f;
        float tail = Math.max(0.12f, head - 0.16f);
        int alpha = Math.round(210 * Math.min(1, Math.min(fraction * 6, (1 - fraction) * 5)));
        stroke(g, input.x(tail), input.y(tail), input.x(head), input.y(head), 10, tint(input.color, alpha / 2));
        stroke(g, input.x(tail), input.y(tail), input.x(head), input.y(head), 3, tint(TEXT, alpha));
    }

    @SuppressWarnings("deprecation")
    private void readinessLamp(GuiGraphics g, RailInput input, boolean ready) {
        int x = Math.round(input.x(0.76f));
        int y = Math.round(input.y(0.76f));
        int side = Integer.signum(input.sourceX - RAIL_X);
        int labelX = x + side * 73;
        int width = Math.round(font.width(input.label) * 1.85f) + 20;
        int color = ready ? GOOD : input.color;
        g.drawManaged(() -> {
            frame(g, labelX - width / 2, y - 14, width, 28, 0xEF1D2728, tint(color, 115));
            if (ready) ring(g, x, y, 23, 6, tint(GOOD, 74));
            disk(g, x, y, 21, 0xFF141F21);
            ring(g, x, y, 20, 3, color);
            disk(g, x, y, 15, ready ? 0xFF507951 : 0xFF634939);
            disk(g, x - 3, y - 4, 8, ready ? 0xFF689A60 : 0xFF7E5C44);
            if (ready) check(g, x, y, 0xFFF2FFD6);
            else g.fill(x - 5, y - 1, x + 5, y + 1, color);
        });
        centeredText(g, input.label, labelX, y - 8, ready ? GOOD : TEXT, 1.85f);
    }

    private static void check(GuiGraphics g, int x, int y, int color) {
        stroke(g, x - 6, y, x - 2, y + 4, 3, color);
        stroke(g, x - 2, y + 4, x + 7, y - 5, 3, color);
    }

    private static void stroke(GuiGraphics g, float x1, float y1, float x2, float y2, int width, int color) {
        g.pose().pushPose();
        g.pose().translate(x1, y1, 0);
        g.pose().mulPose(Axis.ZP.rotation((float) Math.atan2(y2 - y1, x2 - x1)));
        g.fill(0, -width / 2, Math.round((float) Math.hypot(x2 - x1, y2 - y1)), (width + 1) / 2, color);
        g.pose().popPose();
    }

    private static void disk(GuiGraphics g, int x, int y, int radius, int color) {
        ring(g, x, y, radius, radius, color);
    }

    private static void ring(GuiGraphics g, int x, int y, int radius, int width, int color) {
        int inner = radius - width;
        for (int dy = -radius; dy < radius; dy++) {
            float row = dy + 0.5f;
            int edge = (int) Math.round(Math.sqrt(radius * radius - row * row));
            if (Math.abs(row) < inner) {
                int gap = (int) Math.round(Math.sqrt(inner * inner - row * row));
                g.fill(x - edge, y + dy, x - gap, y + dy + 1, color);
                g.fill(x + gap, y + dy, x + edge, y + dy + 1, color);
            } else {
                g.fill(x - edge, y + dy, x + edge, y + dy + 1, color);
            }
        }
    }

    private static int tint(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private void text(GuiGraphics g, String str, int x, int y, int color, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, str, 0, 0, color, false);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(mx, my, button);
        View v = view();
        double x = v.localX(mx), y = v.localY(my);
        if (x >= 22 && x <= 180 && y >= 20 && y <= 69) {
            onClose();
            return true;
        }
        for (int i = 0; i < ERAS.length; i++) {
            if (near(x, y, ERA_X[i], ERA_Y[i], 64)) {
                selectEra(i);
                return true;
            }
        }
        for (EraLink link : ERA_LINKS.get(eraIndex)) {
            if (link.contains(x, y)) {
                selectEra(link.target);
                return true;
            }
        }
        int hit = hitNode(ERAS[eraIndex], x, y);
        if (hit >= 0) {
            selected = hit;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
            selectEra(Math.floorMod(eraIndex + (key == GLFW.GLFW_KEY_RIGHT ? 1 : -1), ERAS.length));
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) {
            selected = Math.floorMod(selected + (hasShiftDown() ? -1 : 1), ERAS[eraIndex].nodes.size());
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    private void selectEra(int index) {
        eraIndex = index;
        selected = index == 1 || index == 2 ? 4 : 0;
        if (index == 2) selected = 3;
    }

    private static int hitNode(Era era, double x, double y) {
        for (int i = 0; i < era.nodes.size(); i++) {
            Node n = era.nodes.get(i);
            if (near(x, y, n.x(), n.y(era), n.slot < 0 ? 55 : 42)) return i;
        }
        return -1;
    }

    private static boolean near(double x, double y, int cx, int cy, int radius) {
        return Math.hypot(x - cx, y - cy) <= radius;
    }

    private View view() {
        float scale = Math.min(width / (float) WIDTH, height / (float) HEIGHT);
        return new View((width - WIDTH * scale) / 2, (height - HEIGHT * scale) / 2, scale);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static Node node(int slot, String title, String... items) {
        return new Node(slot, title, 0, items);
    }

    private record Era(String id, int y, int color, List<Node> nodes) {
        ResourceLocation texture() {
            return ResourceLocation.fromNamespaceAndPath("createcityexpansioncore", "textures/gui/create_quests/" + id + ".png");
        }
    }

    private record Node(int slot, String title, int flag, String... items) {
        private double angle() {
            return Math.toRadians(-90 + slot * 36);
        }

        int x() {
            return slot < 0 ? 770 : (int) Math.round(770 + 229 * Math.cos(angle()));
        }

        int y(Era era) {
            return slot < 0 ? era.y : (int) Math.round(era.y + 229 * Math.sin(angle()));
        }
    }

    private record View(float x, float y, float scale) {
        double localX(double value) { return (value - x) / scale; }
        double localY(double value) { return (value - y) / scale; }
    }

    private record EraLink(int x, int y, int radius, int target) {
        boolean toAndesite() {
            return target == 0;
        }

        boolean contains(double mx, double my) {
            return near(mx, my, x, y, radius)
                    || (toAndesite() && Math.abs(mx - x) <= 80 && my >= y + 44 && my <= y + 66);
        }
    }

    // These coordinates follow the upper strands of the two belts drawn into the rail backdrop.
    private record RailInput(int sourceX, String label, int flag, int color) {
        private float x(float fraction) {
            return sourceX + (RAIL_X - sourceX) * fraction
                    + Integer.signum(RAIL_X - sourceX) * (15 + 8 * fraction);
        }

        private float y(float fraction) {
            return 310 + (RAIL_Y - 310) * fraction - (20 + 12 * fraction);
        }
    }
}
