package com.example.examplemod.client.screen;

/**
 * The single source of geometry for the World Map chrome.
 *
 * <p>Every rectangle the player can see or click is produced here, so rendering, hit-testing, hover
 * and tooltips can never disagree about where a control is â€” the previous layout computed some
 * coordinates inline in {@code render()} and separately in {@code mouseClicked()}, which is exactly
 * how a toolbar ends up with dead corners.
 *
 * <p>Pure integers on purpose: the headless layout check drives these functions at the responsive
 * widths the design has to survive (320/426/640/854/1280) without a Minecraft client. Measured label
 * widths are passed in because measuring glyphs needs a font; the geometry around them does not.
 *
 * <p><b>Controls are sized per item</b>, not to the widest label. A row of four equal tabs wastes the
 * difference between "Ð“Ð¾Ñ€Ð¾Ð´Ð°" and "Ð–ÐµÐ»ÐµÐ·Ð½Ñ‹Ðµ Ð´Ð¾Ñ€Ð¾Ð³Ð¸", and that wasted space is exactly what the global
 * toolbar needs in order to stay labelled instead of collapsing to icons.
 *
 * <p><b>Responsive ladder.</b> There is not room for labelled tabs and a labelled toolbar below
     * roughly 560 px; secondary utilities use compact icons before mode labels are sacrificed:
 * <ol>
 *   <li>Politics keeps its label on compact screens so the front is easy to find;</li>
 *   <li>the global toolbar is labelled only when the labelled toolbar fits beside the tabs that are
 *       actually shown; otherwise it keeps its glyphs and its tooltips;</li>
 *   <li>the gap between global actions shrinks before anything is dropped, because a toolbar that
 *       runs off the edge is worse than a slightly tighter one;</li>
 *   <li>if even the icon-only toolbar does not fit beside the tabs, it drops to a second row â€” it
 *       never overlaps them.</li>
 * </ol>
 */
final class WorldMapUiLayout {
    private WorldMapUiLayout() {}

    /** One spacing scale for the whole screen: micro / normal / section / large. */
    static final int MICRO = 4;
    static final int NORMAL = 8;
    static final int SECTION = 12;
    static final int LARGE = 16;

    static final int TAB_HEIGHT = 32;
    static final int BUTTON_HEIGHT = 26;
    static final int POPOVER_ROW = 20;
    static final int POPOVER_HEADER = 25;
    static final int EDGE = NORMAL;

    /** Icon slot plus the padding a labelled control needs around its text. */
    private static final int ICON = 16;
    private static final int LABEL_GAP = MICRO;
    private static final int LABEL_PADDING = 8;

    /** Global actions, in reading order: navigation, view, help, close. */
    static final int GLOBAL_BACK = 0;
    static final int GLOBAL_FORWARD = 1;
    static final int GLOBAL_CENTER_CITY = 2;
    static final int GLOBAL_SEARCH = 3;
    static final int GLOBAL_LAYERS = 4;
    static final int GLOBAL_PROBLEMS = 5;
    static final int GLOBAL_HELP = 6;
    static final int GLOBAL_CLOSE = 7;
    static final int GLOBAL_ACTIONS = 8;

    static final int MODE_CITIES = 0;
    static final int MODE_ENERGY = 1;
    static final int MODE_POLITICS = 3;
    static final int MODE_COUNT = 4;

    record Rect(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        boolean contains(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }
        boolean overlaps(Rect other) {
            return x < other.right() && other.x < right() && y < other.bottom() && other.y < bottom();
        }
    }

    record Workspace(Rect map, Rect inspector, Rect legend) {}

    static boolean compactWorkspaceTools(int width, int height, int[] labels) {
        int required = 0;
        for (int label : labels) required += label + SECTION;
        return height < 320 || required + Math.max(0, labels.length - 1) * MICRO > width - EDGE * 2;
    }

    static java.util.List<Rect> workspaceTools(int width, int height, int headerBottom, int[] labels) {
        int available = Math.max(1, width - EDGE * 2);
        boolean compact = compactWorkspaceTools(width, height, labels);
        var result = new java.util.ArrayList<Rect>(labels.length);
        int x = EDGE, y = headerBottom + NORMAL;
        for (int label : labels) {
            int w = Math.min(available, compact ? BUTTON_HEIGHT : label + SECTION);
            if (x > EDGE && x + w > EDGE + available) {
                x = EDGE;
                y += BUTTON_HEIGHT + MICRO;
            }
            result.add(new Rect(x,y,w,BUTTON_HEIGHT));
            x += w + MICRO;
        }
        return result;
    }

    static Workspace workspace(int width,int height,int toolsBottom,int mapHintHeight,boolean pinned,boolean legendExpanded) {
        int bottom = Math.max(1, statusStrip(width,height).y() - MICRO);
        int top = Math.clamp(toolsBottom + NORMAL,0,bottom - 1);
        int divider = contextPanelLeft(width);
        int mapTop = Math.min(bottom - 1,top + Math.max(0,mapHintHeight));
        var map = new Rect(EDGE,mapTop,Math.max(1,divider - EDGE - NORMAL),bottom - mapTop);

        int minimumLegend = COMPACT_LEGEND_HEADER + LEGEND_ROW;
        int reservedForCard = pinned ? CARD_HEADER + 96 : OVERVIEW_HEADER + SUMMARY_ROW_HEIGHT + 1;
        int legendSpace = bottom - top - NORMAL - reservedForCard;
        Rect legend = null;
        if (legendSpace >= minimumLegend) {
            int legendHeight = legendExpanded ? Math.min(legend(width,height).height(),legendSpace) : COMPACT_LEGEND_HEADER;
            legend = new Rect(divider,bottom - legendHeight,contextPanelWidth(width),legendHeight);
        }
        int cardBottom = legend == null ? bottom : legend.y() - NORMAL;
        var inspector = new Rect(divider,top,contextPanelWidth(width),cardBottom - top);
        return new Workspace(map,inspector,legend);
    }

    /** Hold the camera centre fixed. Map projection, occlusion and pointer input use one frame. */
    static Workspace withInspector(Workspace expanded, int width, double fraction) {
        if (fraction >= 1) return expanded;
        var map = expanded.map();
        int remaining = Math.max(0, width - EDGE - map.right());
        int shift = (int)Math.round(remaining * (1 - Math.clamp(fraction,0,1)));
        return new Workspace(new Rect(map.x(),map.y(),map.width()+shift,map.height()),
                moveRight(expanded.inspector(),shift), fraction <= 0 ? null : moveRight(expanded.legend(),shift));
    }

    private static Rect moveRight(Rect r, int shift) {
        return r==null ? null : new Rect(r.x()+shift,r.y(),r.width(),r.height());
    }

    static Rect visiblePart(Rect control, Rect clip) {
        int x = Math.max(control.x(),clip.x()), y = Math.max(control.y(),clip.y());
        return new Rect(x,y,Math.max(0,Math.min(control.right(),clip.right()) - x),
                Math.max(0,Math.min(control.bottom(),clip.bottom()) - y));
    }

    static Rect layerBody(Rect panel) {
        int y = Math.min(panel.bottom(),panel.y() + POPOVER_HEADER);
        return new Rect(panel.x(),y,panel.width(),panel.bottom() - y);
    }

    // ------------------------------------------------------------ responsive decisions

    /** Mode names have priority over secondary utility labels. */
    static boolean modeTabsLabelled(int screenWidth) { return screenWidth >= 560; }

    static boolean modeTabLabelled(int screenWidth, int index) {
        return modeTabsLabelled(screenWidth) || (index == MODE_POLITICS && screenWidth >= 320);
    }

    /** A compact control is its glyph and nothing else â€” no padding spent on an absent label. */
    static int compactWidth() { return BUTTON_HEIGHT; }

    static int labelledWidth(int labelWidth) {
        return ICON + LABEL_GAP + Math.max(0, labelWidth) + LABEL_PADDING;
    }

    // ------------------------------------------------------------ identity plate (top-left)

    static int titleWidth(int screenWidth) { return screenWidth < 560 ? 32 : screenWidth < 700 ? 114 : 122; }

    static Rect title(int screenWidth) {
        return new Rect(EDGE, EDGE, titleWidth(screenWidth), TAB_HEIGHT);
    }

    // ------------------------------------------------------------ mode tabs

    static int modeTabsX(int screenWidth) {
        return EDGE + titleWidth(screenWidth) + NORMAL;
    }

    static int modeTabWidth(int screenWidth, int index, int labelWidth) {
        return modeTabLabelled(screenWidth, index) ? labelledWidth(labelWidth) + MICRO : TAB_HEIGHT;
    }

    static Rect modeTab(int screenWidth, int index, int[] labelWidths) {
        int width = modeTabWidth(screenWidth, index, labelWidths[index]);
        return new Rect(modeTabsX(screenWidth) + modeTabOffset(screenWidth, labelWidths, index),
                EDGE, width, TAB_HEIGHT);
    }

    /** Sum of the individual tab widths; each tab keeps only the space its own label needs. */
    static int modeTabsWidth(int screenWidth, int[] labelWidths) {
        int total = 0;
        for (int index = 0; index < MODE_COUNT; index++)
            total += modeTabWidth(screenWidth, index, labelWidths[index]) + (index == 0 ? 0 : MICRO);
        return total;
    }

    static Rect modeTabs(int screenWidth, int[] labelWidths) {
        return new Rect(modeTabsX(screenWidth), EDGE, modeTabsWidth(screenWidth, labelWidths), TAB_HEIGHT);
    }

    static int modeTabsRight(int screenWidth, int[] labelWidths) {
        return modeTabs(screenWidth, labelWidths).right();
    }

    /** Prefix sum: where tab {@code index} starts. */
    private static int modeTabOffset(int screenWidth, int[] labelWidths, int index) {
        int offset = 0;
        for (int i = 0; i < index; i++) offset += modeTabWidth(screenWidth, i, labelWidths[i]) + MICRO;
        return offset;
    }

    // ------------------------------------------------------------ global toolbar (top-right)

    // Search and layers keep their labels at intermediate widths. Compacting the spacing
    // before wrapping makes room for terrain on a 1080p screen at GUI scale 3.
    private static int globalLabels(int screenWidth, int[] modes, int[] labels) {
        int spare = screenWidth - EDGE - modeTabsRight(screenWidth,modes) - NORMAL
                - utilityGroupExtra(screenWidth)*3 - NORMAL*(GLOBAL_ACTIONS-1) - compactWidth()*GLOBAL_ACTIONS;
        int all = 0;
        for (int i=0;i<GLOBAL_ACTIONS;i++) all += labelledWidth(labels[i])-compactWidth();
        if (all <= spare) return (1<<GLOBAL_ACTIONS)-1;
        int search = labelledWidth(labels[GLOBAL_SEARCH])-compactWidth();
        if (spare < search) return 0;
        int mask = 1<<GLOBAL_SEARCH;
        if (spare >= search + labelledWidth(labels[GLOBAL_LAYERS])-compactWidth()) mask |= 1<<GLOBAL_LAYERS;
        return mask;
    }

    static boolean globalToolbarLabelled(int screenWidth, int[] modes, int[] labels) {
        return globalLabels(screenWidth,modes,labels) == (1<<GLOBAL_ACTIONS)-1;
    }

    static int globalButtonWidth(int screenWidth, int[] modes, int[] labels, int index) {
        return (globalLabels(screenWidth,modes,labels) & (1<<index)) != 0 ? labelledWidth(labels[index]) : compactWidth();
    }

    private static int globalItemsWidth(int screenWidth, int[] modes, int[] labels) {
        int mask=globalLabels(screenWidth,modes,labels);
        int total=utilityGroupExtra(screenWidth)*3;
        for (int i=0;i<GLOBAL_ACTIONS;i++)
            total += (mask & (1<<i)) != 0 ? labelledWidth(labels[i]) : compactWidth();
        return total;
    }

    static int globalToolbarWidth(int screenWidth, int[] modes, int[] labels) {
        return globalItemsWidth(screenWidth,modes,labels) + globalToolbarGap(screenWidth,modes,labels)*(GLOBAL_ACTIONS-1);
    }

    static int globalToolbarGap(int screenWidth, int[] modes, int[] labels) {
        int spare = screenWidth - EDGE - globalItemsWidth(screenWidth,modes,labels);
        int shared = spare - modeTabsRight(screenWidth,modes) - NORMAL;
        return Math.clamp((shared >= 3*(GLOBAL_ACTIONS-1) ? shared : spare-EDGE)/(GLOBAL_ACTIONS-1),0,NORMAL);
    }

    /** True when even the icon-only toolbar cannot share the tab row, so it drops below it. */
    static boolean globalToolbarSecondRow(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths) {
        return modeTabsRight(screenWidth, modeLabelWidths) + NORMAL
                + globalToolbarWidth(screenWidth, modeLabelWidths, globalLabelWidths) > screenWidth - EDGE;
    }

    static int globalToolbarY(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths) {
        return globalToolbarSecondRow(screenWidth, modeLabelWidths, globalLabelWidths) ? TAB_HEIGHT + EDGE + MICRO : EDGE;
    }

    static Rect globalButton(int screenWidth, int index, int[] modeLabelWidths, int[] globalLabelWidths) {
        int width = globalButtonWidth(screenWidth, modeLabelWidths, globalLabelWidths, index);
        int gap = globalToolbarGap(screenWidth, modeLabelWidths, globalLabelWidths);
        int offset = 0;
        for (int i = 0; i < index; i++) {
            offset += globalButtonWidth(screenWidth, modeLabelWidths, globalLabelWidths, i) + gap;
        }
        offset += utilityGroupExtra(screenWidth) * ((index >= 2 ? 1 : 0) + (index >= 5 ? 1 : 0) + (index >= 7 ? 1 : 0));
        int total = globalToolbarWidth(screenWidth, modeLabelWidths, globalLabelWidths);
        return new Rect(Math.max(EDGE, screenWidth - total - EDGE) + offset,
                globalToolbarY(screenWidth, modeLabelWidths, globalLabelWidths), width, BUTTON_HEIGHT);
    }

    static Rect globalToolbar(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths) {
        int width = globalToolbarWidth(screenWidth, modeLabelWidths, globalLabelWidths);
        return new Rect(Math.max(EDGE, screenWidth - width - EDGE),
                globalToolbarY(screenWidth, modeLabelWidths, globalLabelWidths), width, BUTTON_HEIGHT);
    }

    /** The invariant the old layout kept breaking: global actions never sit on top of the mode tabs. */
    static boolean globalToolbarOverlapsTabs(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths) {
        Rect tabs = modeTabs(screenWidth, modeLabelWidths);
        for (int index = 0; index < GLOBAL_ACTIONS; index++) {
            if (globalButton(screenWidth, index, modeLabelWidths, globalLabelWidths).overlaps(tabs)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------ context panel

    static int contextPanelWidth(int screenWidth) {
        if (screenWidth < 420) return Math.max(136, screenWidth * 2 / 5);
        return screenWidth < 560 ? Math.max(136, screenWidth * 2 / 5) : Math.clamp(screenWidth / 4, 208, 256);
    }

    /**
     * A docked right-hand column: it can never grow past the screen edge and never covers the mode
     * tabs. Its height is content-driven and clamped, so a long list runs out of panel rather than
     * off the screen.
     */
    static Rect contextPanel(int screenWidth, int screenHeight, int[] modeLabelWidths, int[] globalLabelWidths,
                             int panelHeight) {
        int width = contextPanelWidth(screenWidth);
        int x = Math.max(EDGE, screenWidth - width - EDGE);
        int y = headerBottom(screenWidth,modeLabelWidths,globalLabelWidths) + NORMAL;
        int available = Math.max(0, legend(screenWidth,screenHeight).y() - NORMAL - y);
        return new Rect(x, y, width, Math.min(Math.max(0, panelHeight), available));
    }

    /** The column the context panel occupies, so the map can be told to avoid it. */
    static int contextPanelLeft(int screenWidth) {
        return Math.max(EDGE, screenWidth - contextPanelWidth(screenWidth) - EDGE);
    }

    // ------------------------------------------------------------ popovers

    static int popoverWidth(int screenWidth, int contentWidth) {
        return Math.min(Math.max(contentWidth, 180), Math.max(160, screenWidth - EDGE * 2));
    }

    static int popoverY(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths) {
        return headerBottom(screenWidth,modeLabelWidths,globalLabelWidths) + MICRO;
    }
    static int headerBottom(int width,int[] modes,int[] utilities) {
        return Math.max(EDGE+TAB_HEIGHT,globalToolbarY(width,modes,utilities)+BUTTON_HEIGHT);
    }

    static Rect layersPopover(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths, int rows, int contentWidth) {
        return new Rect(Math.max(EDGE, screenWidth - popoverWidth(screenWidth, contentWidth) - EDGE),
                popoverY(screenWidth, modeLabelWidths, globalLabelWidths), popoverWidth(screenWidth, contentWidth),
                POPOVER_HEADER + rows * POPOVER_ROW);
    }

    static Rect layersRow(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths, int index, int contentWidth) {
        Rect panel = layersPopover(screenWidth, modeLabelWidths, globalLabelWidths, 99, contentWidth);
        return new Rect(panel.x() + MICRO, panel.y() + POPOVER_HEADER + index * POPOVER_ROW,
                panel.width() - NORMAL, POPOVER_ROW - MICRO);
    }

    static Rect searchPopover(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths, int rows, int contentWidth) {
        return new Rect(Math.max(EDGE, screenWidth - popoverWidth(screenWidth, contentWidth) - EDGE),
                popoverY(screenWidth, modeLabelWidths, globalLabelWidths), popoverWidth(screenWidth, contentWidth),
                68 + Math.max(1, rows) * 25 + 20);
    }

    static Rect searchRow(int screenWidth, int[] modeLabelWidths, int[] globalLabelWidths, int index, int contentWidth) {
        Rect panel = searchPopover(screenWidth, modeLabelWidths, globalLabelWidths, 99, contentWidth);
        return new Rect(panel.x() + MICRO, panel.y() + 68 + index * 25, panel.width() - NORMAL, 23);
    }

    // ------------------------------------------------------------ status strip (bottom)

    static Rect statusStrip(int screenWidth, int screenHeight) {
        return new Rect(EDGE, Math.max(EDGE, screenHeight - 23), Math.max(0, screenWidth - EDGE * 2), 18);
    }

    // ------------------------------------------------------------ modal surfaces

    /** Modals are centred and clamped so they never exceed the screen. */
    static Rect modal(int screenWidth, int screenHeight, int contentWidth, int contentHeight) {
        int width = Math.min(contentWidth, screenWidth - EDGE * 2);
        int height = Math.min(contentHeight, screenHeight - EDGE * 2);
        return new Rect((screenWidth - width) / 2, Math.max(EDGE, (screenHeight - height) / 2), width, height);
    }

    static Rect problemModal(int screenWidth, int screenHeight) {
        return modal(screenWidth, screenHeight, 360, 340);
    }

    static Rect guideModal(int screenWidth, int screenHeight) {
        return modal(screenWidth, screenHeight, 420, 260);
    }

    static Rect tutorialStrip(int screenWidth, int screenHeight, int textWidth) {
        int width = Math.min(screenWidth - EDGE * 2, textWidth + LABEL_PADDING * 2);
        return new Rect((screenWidth - width) / 2, Math.max(EDGE, screenHeight - 48), width, 18);
    }

    static final int CARD_PADDING=12, CARD_HEADER=44, STATUS_HEIGHT=22, FACT_GAP=8;
    static final int OVERVIEW_HEADER=28;
    static final int SUMMARY_ROW_HEIGHT=24, SUMMARY_ROW_PITCH=28;
    static final int ACTION_HEIGHT=24, ACTION_PITCH=30, LEGEND_ROW=18, LEGEND_HEADER=30;
    static final int COMPACT_LEGEND_HEADER=22;
    static int utilityGroupExtra(int width){return width>=320?MICRO:0;}
    static Rect legend(int width,int height) {
        int minimum=COMPACT_LEGEND_HEADER+LEGEND_ROW;
        int w=contextPanelWidth(width);
        int h=height<320 ? minimum : Math.min(LEGEND_HEADER+6*LEGEND_ROW,Math.max(minimum,height/3));
        // Leave at least one complete action visible in a short, two-row-header GUI.
        int contextTop=EDGE+TAB_HEIGHT+MICRO+BUTTON_HEIGHT+NORMAL;
        int maximum=statusStrip(width,height).y()-NORMAL*2-contextTop-CARD_HEADER-ACTION_HEIGHT-MICRO;
        h=Math.min(h,Math.max(minimum,maximum));
        return new Rect(contextPanelLeft(width),Math.max(EDGE,statusStrip(width,height).y()-NORMAL-h),w,h);
    }
    static int legendHeader(Rect panel) { return panel.height()<LEGEND_HEADER+LEGEND_ROW?COMPACT_LEGEND_HEADER:LEGEND_HEADER; }
    static Rect legendRow(Rect legend,int row,int scroll) {
        return new Rect(legend.x()+CARD_PADDING,legend.y()+legendHeader(legend)+row*LEGEND_ROW-scroll,
                legend.width()-2*CARD_PADDING,LEGEND_ROW);
    }
    static Rect cardScrollTrack(Rect panel) {
        return inspectorScrollTrack(panel,CARD_HEADER,CARD_PADDING);
    }
    static Rect inspectorScrollTrack(Rect panel,int header,int bottomInset) {
        int top=Math.min(panel.bottom(),panel.y()+header);
        return new Rect(panel.right()-5,top,2,Math.max(0,panel.bottom()-bottomInset-top));
    }
    static Rect cardBody(Rect panel) {
        int bottom=Math.max(panel.y(),panel.bottom()-1);
        int top=Math.min(bottom,panel.y()+CARD_HEADER-3);
        return new Rect(panel.x()+1,top,Math.max(0,panel.width()-2),bottom-top);
    }
    static Rect cardScrollThumb(Rect panel,int scroll,int maxScroll) {
        return scrollThumb(cardScrollTrack(panel),scroll,maxScroll);
    }
    static Rect scrollThumb(Rect track,int scroll,int maxScroll) {
        int h=Math.min(track.height(),Math.max(12,track.height()*track.height()/Math.max(1,track.height()+maxScroll)));
        return new Rect(track.x(),track.y()+(track.height()-h)*Math.max(0,Math.min(scroll,maxScroll))/Math.max(1,maxScroll),track.width(),h);
    }
    static Rect cardAction(Rect panel,int top,int index) {
        return new Rect(panel.x()+CARD_PADDING,top+index*ACTION_PITCH,panel.width()-2*CARD_PADDING,ACTION_HEIGHT);
    }
    static java.util.List<Rect> viewButtons(int width,int startY,int[] labels) {
        return viewButtons(width, Integer.MAX_VALUE, startY, labels);
    }
    static java.util.List<Rect> viewButtons(int width,int height,int startY,int[] labels) {
        var result=new java.util.ArrayList<Rect>();int x=EDGE,y=startY;
        for(int label:labels){int w=Math.min(width,viewButtonsCompact(width,height)?BUTTON_HEIGHT:label+SECTION);
            if(x>EDGE&&x+w>EDGE+width){x=EDGE;y+=BUTTON_HEIGHT+MICRO;}
            result.add(new Rect(x,y,w,BUTTON_HEIGHT));x+=w+MICRO;
        }return result;
    }
    static boolean viewButtonsCompact(int width) { return width < 240; }
    static boolean viewButtonsCompact(int width,int height) { return viewButtonsCompact(width) || height < 320; }

    static final int TOOLTIP_PADDING=6;
    static Rect tooltip(int width,int height,int mouseX,int mouseY,int textWidth,int textHeight) {
        int w=Math.min(Math.max(1,width-EDGE*2),textWidth+TOOLTIP_PADDING*2);
        int h=Math.min(Math.max(1,height-EDGE*2),textHeight+TOOLTIP_PADDING*2);
        int x=mouseX+SECTION+w<=width-EDGE ? mouseX+SECTION : mouseX-SECTION-w;
        int y=mouseY+SECTION+h<=height-EDGE ? mouseY+SECTION : mouseY-SECTION-h;
        x=Math.max(EDGE,Math.min(width-EDGE-w,x));
        y=Math.max(EDGE,Math.min(height-EDGE-h,y));
        return new Rect(x,y,w,h);
    }

    // ------------------------------------------------------------ responsive contract

    /** The widths the layout is checked against. */
    static final int[] RESPONSIVE_WIDTHS = { 320, 426, 640, 854, 1280 };

    static boolean withinScreen(int screenWidth, int screenHeight, Rect rect) {
        return rect.x() >= 0 && rect.y() >= 0
                && rect.right() <= screenWidth && rect.bottom() <= screenHeight;
    }
}
