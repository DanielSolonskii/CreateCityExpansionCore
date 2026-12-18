package com.example.examplemod.client.screen;

import com.example.examplemod.client.CommunityFx;
import com.example.examplemod.knowledge.KnowledgeAccess;
import com.example.examplemod.knowledge.KnowledgeBaseClient;
import com.example.examplemod.knowledge.KnowledgeFileMeta;
import com.example.examplemod.knowledge.KnowledgeImages;
import com.example.examplemod.knowledge.KnowledgeMarkdown;
import com.example.examplemod.knowledge.KnowledgeStorage;
import net.createmod.ponder.foundation.ui.PonderUI;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.example.examplemod.client.screen.KnowledgeChrome.ACCENT;
import static com.example.examplemod.client.screen.KnowledgeChrome.EDGE;
import static com.example.examplemod.client.screen.KnowledgeChrome.GOLD;
import static com.example.examplemod.client.screen.KnowledgeChrome.HIGHLIGHT;
import static com.example.examplemod.client.screen.KnowledgeChrome.SURFACE;
import static com.example.examplemod.client.screen.KnowledgeChrome.TEXT;
import static com.example.examplemod.client.screen.KnowledgeChrome.stepped;
import static com.example.examplemod.client.screen.WorldMapChrome.fit;

/**
 * Экран базы знаний: список материалов слева, тело материала справа.
 *
 * <p>Файлы и содержимое читаются напрямую из локальной папки
 * {@code CCEC - knowledge base}; показываются только файлы, выданные игроку в
 * playerdata (пересечение каталога и синхронизированного списка доступа).
 * Папки показываются группами: по умолчанию свёрнуты, пустые для этого игрока
 * группы не рисуются вовсе. Ссылки: на {@code .md} открывают материал в том же
 * экране, {@code ponder:…} закрывают базу и открывают сцену как из Ponder;
 * картинка {@code ![](файл.png)} вставляется прямо в текст.
 *
 * <p>Экран read-only: правки возможны только через файлы на диске, интерфейс их
 * не редактирует.
 */
public final class KnowledgeBaseScreen extends Screen {
    private static final int ROW = 22;
    private static final int LINE = 11;
    private static final int PADDING = 10;
    private static final int MUTED = CommunityPalette.MUTED;
    private static final int RULE = CommunityPalette.EDGE;
    private static final int INSET = CommunityPalette.INSET;

    private final Screen parent;
    private final String initialPath;
    private final KnowledgeHomeScreen.Topic topic;
    private KnowledgeBaseLayout layout;
    private String selected;
    private KnowledgeMarkdown.Document document;
    private final Set<String> expanded = new HashSet<>();
    private int listScroll;
    private int listContentHeight;
    private int contentScroll;
    private int contentHeight;
    private int outlineScroll;
    private int activeHeading = -1;
    private String status;
    private long statusAt;
    private long opened, transition;
    private Scrollbar listBar, contentBar, outlineBar;
    private int drag;
    private double dragGrab;

    private static Component tr(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.knowledge." + key, args);
    }

    private final List<Hit> listHits = new ArrayList<>();
    private final List<LinkHit> contentHits = new ArrayList<>();
    private final List<HeadingAnchor> headings = new ArrayList<>();
    private final List<Hit> outlineHits = new ArrayList<>();

    private record HeadingAnchor(KnowledgeMarkdown.Heading heading, int scroll) {
    }

    private record Hit(KnowledgeBaseLayout.Rect rect, Runnable run) {
    }

    private record LinkHit(int x0, int x1, int yTop, int yBottom, KnowledgeMarkdown.Link link) {
        boolean contains(double x, double y) {
            return x >= x0 && x < x1 && y >= yTop && y < yBottom;
        }
    }

    private record Scrollbar(KnowledgeBaseLayout.Rect track, KnowledgeBaseLayout.Rect thumb, int maxScroll) {
    }

    KnowledgeBaseScreen(Screen parent, String initialPath, KnowledgeHomeScreen.Topic topic) {
        super(Component.translatable("gui.createcityexpansioncore.knowledge.title"));
        this.parent = parent;
        this.topic = topic;
        this.initialPath = initialPath;
    }

    /** Открытие по клавише/тултипу: path — файл, который сразу открыть. */
    public static void open(Screen parent, String path) {
        if (!com.example.examplemod.knowledge.KnowledgeSyncClient.allowOpen()) return;
        Minecraft.getInstance().setScreen(path == null ? new KnowledgeHomeScreen(parent)
                : new KnowledgeBaseScreen(parent, path, null));
    }

    public static void open(Screen parent) {
        open(parent, null);
    }

    @Override
    protected void init() {
        layout = KnowledgeBaseLayout.calculate(width, height);
        KnowledgeBaseClient.ensureFolder();
        CommunityFx.load();
        if (opened == 0) {
            opened = transition = Util.getMillis();
            CommunityFx.sound("open");
        }
        if (selected == null && initialPath != null) {
            select(findByAnyName(initialPath));
        }
    }

    /** Появление окна: 7px сверху, как у остальных театров мода. */
    private float offset() {
        return 7 * (1 - CommunityFx.ease((Util.getMillis() - opened) / 180.0));
    }

    /** Поиск файла по любому написанию (точный путь либо короткое имя). */
    private KnowledgeFileMeta findByAnyName(String name) {
        KnowledgeFileMeta exact = KnowledgeBaseClient.metaOf(name);
        if (exact != null) return exact;
        for (KnowledgeFileMeta meta : KnowledgeBaseClient.allEntries()) {
            if (KnowledgeAccess.matches(meta.path(), name)) return meta;
        }
        return null;
    }

    /** Выбор файла и разбор документа; false, когда файл недоступен. */
    private boolean select(KnowledgeFileMeta meta) {
        if (meta == null || !KnowledgeBaseClient.hasAccess(meta)) return false;
        selected = meta.path();
        document = KnowledgeBaseClient.readDocument(meta);
        contentScroll = 0;
        outlineScroll = 0;
        activeHeading = -1;
        outlineHits.clear();
        String group = parentGroup(meta.path());
        while (!group.isEmpty()) {
            expanded.add(group);
            group = parentGroup(group);
        }
        return true;
    }

    private String parentGroup(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "" : path.substring(0, slash);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        double mx = layout.localX(mouseX);
        double my = layout.localY(mouseY) - offset();
        g.fill(0, 0, width, height, KnowledgeChrome.BACKDROP);
        // Контент рисуется в локальных координатах через pose-масштаб (как Community/Map).
        g.pose().pushPose();
        g.pose().translate(layout.x(), layout.y(), 0);
        g.pose().scale(layout.scale(), layout.scale(), 1);
        g.pose().translate(0, offset(), 0);
        KnowledgeChrome.frame(g, 0, 0, layout.width(), layout.height());
        listHits.clear();
        contentHits.clear();
        headings.clear();
        outlineHits.clear();

        // Шапка
        int titleX = KnowledgeChrome.headingMark(g, 16, 10, 24);
        float titleScale = 2f;
        int titleWidth = (int) ((layout.close().x() - titleX - PADDING) / titleScale);
        g.pose().pushPose();
        g.pose().translate(titleX, 14, 0);
        g.pose().scale(titleScale, titleScale, 1);
        g.drawString(font, fit(font, topic == null ? getTitle() : topic.label(), titleWidth), 0, 0, TEXT, false);
        g.pose().popPose();
        drawCloseButton(g, mx, my);

        // Левый список
        var list = layout.list();
        drawPane(g, list);
        var listClip = layout.screen(list, offset());
        g.flush();
        g.enableScissor(listClip.x(), listClip.y(), listClip.right(), listClip.bottom());
        try {
            listContentHeight = 0;
            renderList(g, mx, my);
        } finally {
            g.flush();
            g.disableScissor();
        }
        listScroll = Math.clamp(listScroll, 0, Math.max(0, listContentHeight - list.height()));
        listBar = scrollbar(list, listContentHeight, listScroll);
        drawScrollbar(g, mx, my, listBar, 1);

        // Правый просмотр
        var viewer = layout.viewer();
        drawPane(g, viewer);
        var viewerClip = layout.screen(viewer, offset());
        g.flush();
        g.enableScissor(viewerClip.x(), viewerClip.y(), viewerClip.right(), viewerClip.bottom());
        try {
            contentHeight = 0;
            renderViewer(g, mx, my);
        } finally {
            g.flush();
            g.disableScissor();
        }
        contentScroll = Math.clamp(contentScroll, 0, Math.max(0, contentHeight - viewer.height()));
        contentBar = scrollbar(viewer, contentHeight, contentScroll);
        drawScrollbar(g, mx, my, contentBar, 2);
        renderOutline(g, mx, my);

        drawDivider(g);
        renderFooter(g);
        g.flush();
        g.pose().popPose();
    }

    private void drawCloseButton(GuiGraphics g, double mx, double my) {
        var close = layout.close();
        if (close.contains(mx, my)) {
            stepped(g, close.x(), close.y(), close.width(), close.height(), 3, HIGHLIGHT);
        }
        int size = Math.min(close.width(), close.height());
        KnowledgeChrome.image(g, KnowledgeChrome.CLOSE, close.x() + (close.width() - size) / 2, close.y(), size, size);
        listHits.add(new Hit(close, () -> {
            if (parent != null) minecraft.setScreen(parent);
            else minecraft.setScreen(null);
        }));
    }

    private static void drawPane(GuiGraphics g, KnowledgeBaseLayout.Rect rect) {
        stepped(g, rect.x(), rect.y(), rect.width(), rect.height(), 5, RULE);
        stepped(g, rect.x() + 1, rect.y() + 1, rect.width() - 2, rect.height() - 2, 4, INSET);
    }

    private static void drawEntry(GuiGraphics g, KnowledgeBaseLayout.Rect rect, boolean hover, boolean active) {
        stepped(g, rect.x(), rect.y(), rect.width(), rect.height(), 3, active || hover ? ACCENT : RULE);
        stepped(g, rect.x() + 1, rect.y() + 1, rect.width() - 2, rect.height() - 2, 2,
                active || hover ? HIGHLIGHT : SURFACE);
        if (active) {
            g.fill(rect.x() + 2, rect.y() + 4, rect.x() + 4, rect.bottom() - 4, GOLD);
        }
    }

    // ======= Левый список =======

    /** Список: файлы корня + свёрнутые группы верхнего уровня; вложенность — рекурсивно. */
    private void renderList(GuiGraphics g, double mx, double my) {
        List<KnowledgeFileMeta> entries = KnowledgeBaseClient.visibleEntries();
        if (topic != null) entries = entries.stream().filter(meta -> topic == KnowledgeHomeScreen.Topic.forPath(meta.path())).toList();
        if (entries.isEmpty()) {
            int y = layout.list().y() + PADDING;
            for (var line : font.split(tr(topic == null ? "empty_list" : "empty_section"),
                    layout.list().width() - 16)) {
                g.drawString(font, line, layout.list().x() + 8, y, MUTED, false);
                y += LINE;
            }
            listContentHeight = y - layout.list().y();
            return;
        }
        int y = layout.list().y() + PADDING - listScroll;
        for (KnowledgeFileMeta meta : entries) {
            if (parentGroup(meta.path()).isEmpty()) y = fileRow(g, meta, 0, y, mx, my);
        }
        List<String> topDirs = new ArrayList<>();
        for (KnowledgeFileMeta meta : entries) {
            String rest = meta.path();
            int slash = rest.indexOf('/');
            if (slash <= 0) continue;
            String dir = rest.substring(0, slash);
            if (!topDirs.contains(dir)) topDirs.add(dir);
        }
        topDirs.sort(String.CASE_INSENSITIVE_ORDER);
        for (String dir : topDirs) {
            y = groupRow(g, dir, subtree(entries, dir), 0, y, mx, my);
        }
        listContentHeight = Math.max(0, y + listScroll - layout.list().y() + PADDING);
    }

    /** Ряд файла; возвращает следующий y. */
    private int fileRow(GuiGraphics g, KnowledgeFileMeta meta, int depth, int y, double mx, double my) {
        var rect = row(y, depth);
        boolean hover = rect.contains(mx, my);
        boolean active = meta.path().equals(selected);
        drawEntry(g, rect, hover, active);
        int textX = rect.x() + 9;
        ItemStack icon = iconItem(meta);
        if (icon != null) {
            g.renderItem(icon, rect.x() + 5, rect.y() + 3);
            textX = rect.x() + 24;
        }
        g.drawString(font, fit(font, Component.literal(meta.displayTitle()), rect.right() - textX - 6),
                textX, rect.y() + (ROW - 9) / 2, active ? GOLD : TEXT, false);
        listHits.add(new Hit(rect, () -> {
            if (select(meta)) {
                status = "opened";
                statusAt = Util.getMillis();
                CommunityFx.sound("click");
            } else {
                status = "not_available";
                statusAt = Util.getMillis();
                CommunityFx.sound("error");
            }
        }));
        return y + ROW + 2;
    }

    /** Ряд группы (папки): свёрнута по умолчанию, раскрытие — файлы и вложенные группы. */
    private int groupRow(GuiGraphics g, String folder, List<KnowledgeFileMeta> subtree,
                         int depth, int y, double mx, double my) {
        if (subtree.isEmpty()) return y; // пустых для игрока групп не видно
        var rect = row(y, depth);
        boolean hover = rect.contains(mx, my);
        boolean open = expanded.contains(folder);
        drawEntry(g, rect, hover, false);
        int x = rect.x() + 9;
        g.drawString(font, open ? "▾" : "▸", x, rect.y() + (ROW - 9) / 2, GOLD, false);
        g.drawString(font, fit(font, Component.literal(folder.substring(folder.lastIndexOf('/') + 1)),
                rect.right() - (x + 14) - 6), x + 14, rect.y() + (ROW - 9) / 2, TEXT, false);
        listHits.add(new Hit(rect, () -> {
            if (open) expanded.remove(folder);
            else expanded.add(folder);
            CommunityFx.sound("click");
        }));
        if (!open) return y + ROW + 2;
        int cursor = y + ROW + 2;
        for (KnowledgeFileMeta meta : subtree) {
            if (parentGroup(meta.path()).equals(folder)) cursor = fileRow(g, meta, depth + 1, cursor, mx, my);
        }
        List<String> dirs = subDirectories(folder, subtree);
        for (String dir : dirs) cursor = groupRow(g, dir, subtree(subtree, dir), depth + 1, cursor, mx, my);
        return cursor + 2;
    }

    private List<KnowledgeFileMeta> subtree(List<KnowledgeFileMeta> source, String folder) {
        List<KnowledgeFileMeta> result = new ArrayList<>();
        String prefix = folder + "/";
        for (KnowledgeFileMeta meta : source) {
            if (meta.path().startsWith(prefix)) result.add(meta);
        }
        return result;
    }

    private List<String> subDirectories(String folder, List<KnowledgeFileMeta> subtree) {
        List<String> dirs = new ArrayList<>();
        String prefix = folder + "/";
        for (KnowledgeFileMeta meta : subtree) {
            String rest = meta.path().substring(prefix.length());
            int slash = rest.indexOf('/');
            if (slash <= 0) continue;
            String dir = folder + "/" + rest.substring(0, slash);
            if (!dirs.contains(dir)) dirs.add(dir);
        }
        dirs.sort(String.CASE_INSENSITIVE_ORDER);
        return dirs;
    }

    private KnowledgeBaseLayout.Rect row(int y, int depth) {
        var row = layout.row(y, ROW);
        int indent = Math.min(depth, 5) * 8;
        return new KnowledgeBaseLayout.Rect(row.x() + indent, y, row.width() - indent - 3, ROW);
    }

    /** Иконка предмета из поля icon; поля нет или id неизвестен — иконки нет. */
    private ItemStack iconItem(KnowledgeFileMeta meta) {
        String icon = meta.icon();
        if (icon == null || icon.isBlank()) return null;
        int colon = icon.indexOf(':');
        ResourceLocation id = colon >= 0
                ? ResourceLocation.fromNamespaceAndPath(icon.substring(0, colon).trim(), icon.substring(colon + 1).trim())
                : ResourceLocation.withDefaultNamespace(icon.trim());
        return BuiltInRegistries.ITEM.containsKey(id) ? new ItemStack(BuiltInRegistries.ITEM.get(id)) : null;
    }

    // ======= Правый просмотр =======

    /** Просмотр выбранного документа: заголовок, блоки, ссылки, картинки. */
    private void renderViewer(GuiGraphics g, double mx, double my) {
        var viewer = layout.viewer();
        if (selected == null || document == null) {
            int y = viewer.y() + PADDING + LINE;
            for (var line : font.split(Component.translatable("gui.createcityexpansioncore.knowledge.pick"),
                    viewer.width() - PADDING * 2)) {
                g.drawString(font, line, viewer.x() + PADDING, y, MUTED, false);
                y += LINE;
            }
            contentHeight = viewer.height();
            return;
        }
        int y = viewer.y() + PADDING - contentScroll;
        int width = viewer.width() - PADDING * 2;
        g.drawString(font, fit(font, Component.literal(document.meta().displayTitle()), width),
                viewer.x() + PADDING, y, GOLD, false);
        g.hLine(viewer.x() + PADDING, viewer.right() - PADDING, y + 12, RULE);
        y += 20;
        for (KnowledgeMarkdown.Block block : document.blocks()) {
            if (block instanceof KnowledgeMarkdown.Heading heading) {
                headings.add(new HeadingAnchor(heading, y + contentScroll - viewer.y() - PADDING));
            }
            y = renderBlock(g, block, viewer.x() + PADDING, y, width, mx, my);
        }
        contentHeight = Math.max(0, y + contentScroll - viewer.y());
    }

    private KnowledgeBaseLayout.Rect outlineRows() {
        var area = layout.outline();
        return new KnowledgeBaseLayout.Rect(area.x(), area.y() + 25, area.width(), area.height() - 25);
    }

    private void renderOutline(GuiGraphics g, double mx, double my) {
        var area = layout.outline();
        drawPane(g, area);
        g.drawString(font, tr("outline"), area.x() + 8, area.y() + 8, GOLD, false);
        g.hLine(area.x() + 8, area.right() - 8, area.y() + 20, RULE);

        var rows = outlineRows();
        int headingIndex = currentHeading();
        if (headingIndex != activeHeading) {
            activeHeading = headingIndex;
            if (activeHeading >= 0) {
                int rowTop = activeHeading * ROW;
                outlineScroll = Math.clamp(outlineScroll, rowTop + ROW - rows.height(), rowTop);
            }
        }
        outlineScroll = Math.clamp(outlineScroll, 0, Math.max(0, headings.size() * ROW - rows.height()));
        var clip = layout.screen(rows, offset());
        g.flush();
        g.enableScissor(clip.x(), clip.y(), clip.right(), clip.bottom());
        try {
            int y = rows.y() - outlineScroll;
            for (int index = 0; index < headings.size(); index++) {
                HeadingAnchor anchor = headings.get(index);
                if (y + ROW > rows.y() && y < rows.bottom()) {
                    int indent = (anchor.heading().level() - 1) * 6;
                    var rect = new KnowledgeBaseLayout.Rect(rows.x() + 4 + indent, y, rows.width() - 12 - indent, ROW - 2);
                    boolean hover = rows.contains(mx, my) && rect.contains(mx, my);
                    boolean active = index == activeHeading;
                    drawEntry(g, rect, hover, active);
                    g.drawString(font, fit(font, Component.literal(anchor.heading().text()), rect.width() - 10),
                            rect.x() + 7, rect.y() + 5, active || hover ? GOLD : TEXT, false);
                    outlineHits.add(new Hit(rect, () -> {
                        contentScroll = Math.clamp(anchor.scroll(), 0, Math.max(0, contentHeight - layout.viewer().height()));
                        CommunityFx.sound("click");
                    }));
                }
                y += ROW;
            }
        } finally {
            g.flush();
            g.disableScissor();
        }
        outlineBar = scrollbar(rows, headings.size() * ROW, outlineScroll);
        drawScrollbar(g, mx, my, outlineBar, 3);
    }

    private int currentHeading() {
        int maxScroll = Math.max(0, contentHeight - layout.viewer().height());
        // The last section may be too short for its heading to reach the top.
        if (maxScroll > 0 && contentScroll == maxScroll) return headings.size() - 1;
        for (int index = headings.size() - 1; index >= 0; index--) {
            if (headings.get(index).scroll() <= contentScroll) return index;
        }
        if (!headings.isEmpty() && headings.getFirst().scroll() + PADDING < layout.viewer().height() + contentScroll) {
            return 0;
        }
        return -1;
    }

    private int renderBlock(GuiGraphics g, KnowledgeMarkdown.Block block, int x, int y,
                            int width, double mx, double my) {
        if (block instanceof KnowledgeMarkdown.Heading heading) {
            g.drawString(font, fit(font, Component.literal(heading.text()), width), x, y, TEXT, false);
            if (heading.level() == 1) {
                g.hLine(x, x + width, y + LINE + 3, RULE);
                return y + LINE + 9;
            }
            return y + LINE + 5;
        }
        if (block instanceof KnowledgeMarkdown.Image image) {
            return renderImage(g, image, x, y, width);
        }
        var paragraph = (KnowledgeMarkdown.Paragraph) block;
        if (paragraph.bullet()) {
            g.drawString(font, "•", x + 2, y, MUTED, false);
            x += 12;
            width -= 12;
        }
        return drawWrapped(g, paragraph.segments(), x, width, y, mx, my) + LINE;
    }

    private int renderImage(GuiGraphics g, KnowledgeMarkdown.Image image, int x, int y, int availableWidth) {
        int[] size = new int[2];
        ResourceLocation texture = KnowledgeImages.request(resolveLocalFile(image.file()), size);
        if (texture == null || size[0] <= 0 || size[1] <= 0) {
            g.drawString(font, "[🖼 " + KnowledgeImages.name(image.file()) + "]", x, y, MUTED, false);
            return y + LINE + 6;
        }
        int drawW = Math.min(320, availableWidth);
        int drawH = Math.max(1, (int) Math.round(drawW * size[1] / (float) size[0]));
        stepped(g, x - 2, y - 2, drawW + 4, drawH + 4, 3, RULE);
        g.blit(texture, x, y, drawW, drawH, 0, 0, size[0], size[1], size[0], size[1]);
        return y + drawH + 12;
    }

    /** Перенос абзаца по ширине; inline-ссылки рисуются цветом и кликаются. */
    private int drawWrapped(GuiGraphics g, List<KnowledgeMarkdown.Segment> segments, int x0, int width, int y,
                            double mx, double my) {
        int right = x0 + width;
        int space = font.width(" ");
        int cursorX = x0;
        int cursorY = y;
        for (Word word : words(segments)) {
            int wordWidth = font.width(word.text());
            if (cursorX > x0 && cursorX + wordWidth > right) {
                cursorX = x0;
                cursorY += LINE;
            }
            boolean ponder = word.link() != null && word.link().type() == KnowledgeMarkdown.Link.Type.PONDER;
            g.drawString(font, word.text(), cursorX, cursorY, ponder ? ACCENT : word.link() != null ? GOLD : TEXT, false);
            if (word.link() != null) {
                contentHits.add(new LinkHit(cursorX, cursorX + wordWidth, cursorY, cursorY + LINE, word.link()));
            }
            cursorX += wordWidth + space;
        }
        return cursorY + LINE;
    }

    private record Word(String text, KnowledgeMarkdown.Link link) {
    }

    private List<Word> words(List<KnowledgeMarkdown.Segment> segments) {
        List<Word> result = new ArrayList<>();
        for (KnowledgeMarkdown.Segment segment : segments) {
            if (segment.text() == null || segment.text().isEmpty()) continue;
            for (String part : segment.text().split(" +")) {
                if (!part.isEmpty()) result.add(new Word(part, segment.link()));
            }
        }
        return result;
    }

    /**
     * Путь картинки относительно папки текущего .md; если там файла нет, а ссылка
     * короткая — пробуем от корня базы (частая авторская привычка).
     */
    private Path resolveLocalFile(String relative) {
        KnowledgeFileMeta meta = KnowledgeBaseClient.metaOf(selected);
        return KnowledgeBaseClient.resolveLocalFile(meta, relative.trim());
    }

    // ======= Взаимодействие =======

    @Override
    public boolean mouseClicked(double screenX, double screenY, int button) {
        if (button != 0) return super.mouseClicked(screenX, screenY, button);
        double mx = layout.localX(screenX);
        double my = layout.localY(screenY) - offset();
        if (outlineRows().contains(mx, my)) {
            if (outlineBar != null && outlineBar.track().contains(mx, my)) {
                startDrag(3, outlineBar, outlineBar.thumb().contains(mx, my) ? my : my - outlineBar.thumb().height() / 2.0);
            } else {
                for (Hit hit : outlineHits) {
                    if (hit.rect().contains(mx, my)) {
                        hit.run().run();
                        break;
                    }
                }
            }
            return true;
        }
        if (listBar != null) {
            if (listBar.track().contains(mx, my)) {
                startDrag(1, listBar, listBar.thumb().contains(mx, my) ? my : my - listBar.thumb().height() / 2.0);
                return true;
            }
        }
        if (contentBar != null) {
            if (contentBar.track().contains(mx, my)) {
                startDrag(2, contentBar, contentBar.thumb().contains(mx, my) ? my : my - contentBar.thumb().height() / 2.0);
                return true;
            }
        }
        for (int i = contentHits.size() - 1; i >= 0; i--) {
            if (layout.viewer().contains(mx, my) && contentHits.get(i).contains(mx, my)) {
                openLink(contentHits.get(i).link());
                return true;
            }
        }
        for (int i = listHits.size() - 1; i >= 0; i--) {
            if ((layout.list().contains(mx, my) || layout.close().contains(mx, my)) && listHits.get(i).rect().contains(mx, my)) {
                listHits.get(i).run().run();
                return true;
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double screenX, double screenY, double dx, double dy) {
        double mx = layout.localX(screenX);
        double my = layout.localY(screenY) - offset();
        if (layout.outline().contains(mx, my)) {
            outlineScroll = Math.clamp(outlineScroll - (int) (dy * ROW * 2), 0,
                    Math.max(0, headings.size() * ROW - outlineRows().height()));
            return true;
        }
        var viewer = layout.viewer();
        if (viewer.contains(mx, my)) {
            contentScroll = Math.clamp(contentScroll - (int) (dy * LINE * 3), 0,
                    Math.max(0, contentHeight - viewer.height()));
            return true;
        }
        var list = layout.list();
        if (list.contains(mx, my)) {
            listScroll = Math.clamp(listScroll - (int) (dy * LINE * 3), 0,
                    Math.max(0, listContentHeight - list.height()));
            return true;
        }
        return super.mouseScrolled(screenX, screenY, dx, dy);
    }

    @Override
    public boolean mouseDragged(double screenX, double screenY, int button, double dragX, double dragY) {
        if (drag != 0) {
            var bar = switch (drag) {
                case 1 -> listBar;
                case 2 -> contentBar;
                default -> outlineBar;
            };
            if (bar == null) drag = 0;
            else dragTo(bar, layout.localY(screenY) - offset() - dragGrab);
            return true;
        }
        return super.mouseDragged(screenX, screenY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double screenX, double screenY, int button) {
        drag = 0;
        return super.mouseReleased(screenX, screenY, button);
    }

    /** Открытие ссылки: файл — внутри базы, ponder — закрывает базу и открывает сцену. */
    private void openLink(KnowledgeMarkdown.Link link) {
        if (link == null) return;
        if (link.type() == KnowledgeMarkdown.Link.Type.PONDER) {
            try {
                PonderUI ponder = PonderUI.of(ResourceLocation.parse(link.target()));
                minecraft.setScreen(ponder);
            } catch (Exception e) {
                status = "ponder_missing";
                statusAt = Util.getMillis();
                CommunityFx.sound("error");
            }
            return;
        }
        String target = link.target();
        String lower = target.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            status = "external_skipped";
            statusAt = Util.getMillis();
            CommunityFx.sound("error");
            return;
        }
        KnowledgeFileMeta resolved = resolveDocPath(target);
        if (resolved != null && select(resolved)) {
            CommunityFx.sound("click");
            return;
        }
        status = "not_available";
        statusAt = Util.getMillis();
        CommunityFx.sound("error");
    }

    /**
     * Разрешение ссылки на .md: сначала относительно папки текущего файла, затем
     * поиск по любому написанию имени по всей базе.
     */
    private KnowledgeFileMeta resolveDocPath(String target) {
        String cleaned = target.replace('\\', '/').trim();
        int hash = cleaned.indexOf('#');
        if (hash >= 0) cleaned = cleaned.substring(0, hash);
        if (cleaned.isEmpty()) return null;
        KnowledgeFileMeta meta = KnowledgeBaseClient.metaOf(selected);
        if (meta != null) {
            String folder = parentGroup(meta.path());
            String local = folder.isEmpty() ? cleaned : folder + "/" + cleaned;
            KnowledgeFileMeta direct = KnowledgeBaseClient.metaOf(local);
            if (direct != null && KnowledgeBaseClient.hasAccess(direct)) return direct;
        }
        for (KnowledgeFileMeta candidate : KnowledgeBaseClient.allEntries()) {
            if (KnowledgeAccess.matches(candidate.path(), cleaned)) return candidate;
        }
        return null;
    }

    // ======= Ползунки и разделитель =======

    /** Геометрия ползунка; null, когда содержимое влезает в область. */
    private Scrollbar scrollbar(KnowledgeBaseLayout.Rect area, int content, int scroll) {
        if (content <= area.height()) return null;
        int maxScroll = content - area.height();
        int trackY = area.y() + 3;
        int trackH = area.height() - 6;
        int thumbH = Math.max(18, trackH * area.height() / content);
        int thumbY = trackY + (trackH - thumbH) * Math.clamp(scroll, 0, maxScroll) / maxScroll;
        return new Scrollbar(
                new KnowledgeBaseLayout.Rect(area.right() - 5, trackY, 2, trackH),
                new KnowledgeBaseLayout.Rect(area.right() - 6, thumbY, 4, thumbH), maxScroll);
    }

    private void drawScrollbar(GuiGraphics g, double mx, double my, Scrollbar bar, int areaId) {
        if (bar == null) return;
        var track = bar.track();
        g.fill(track.x(), track.y(), track.right(), track.bottom(), RULE);
        var thumb = bar.thumb();
        boolean active = drag == areaId || thumb.contains(mx, my);
        g.fill(thumb.x(), thumb.y(), thumb.right(), thumb.bottom(), active ? GOLD : EDGE);
    }

    /** Тянутый ползунок: 1 — список, 2 — просмотр, 3 — оглавление. */
    private void startDrag(int areaId, Scrollbar bar, double my) {
        drag = areaId;
        dragGrab = Math.clamp(my - bar.thumb().y(), 0, bar.thumb().height());
        dragTo(bar, my - dragGrab);
    }

    private void dragTo(Scrollbar bar, double thumbTop) {
        int span = Math.max(1, bar.track().height() - bar.thumb().height());
        int target = Math.clamp((int) Math.round(thumbTop - bar.track().y()) * bar.maxScroll() / span, 0, bar.maxScroll());
        if (drag == 1) listScroll = target;
        else if (drag == 2) contentScroll = target;
        else if (drag == 3) outlineScroll = target;
    }

    private void drawDivider(GuiGraphics g) {
        var divider = layout.divider();
        g.fill(divider.x(), divider.y(), divider.x() + 1, divider.bottom(), RULE);
    }

    private void renderFooter(GuiGraphics g) {
        boolean showStatus = status != null && Util.getMillis() - statusAt < 6000;
        Component text = showStatus
                ? tr(status)
                : tr("footer_hint", KnowledgeBaseClient.visibleEntries().size());
        g.drawString(font, fit(font, text, layout.width() - 170), 25, layout.height() - 25, MUTED, false);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(topic == null ? null : parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
