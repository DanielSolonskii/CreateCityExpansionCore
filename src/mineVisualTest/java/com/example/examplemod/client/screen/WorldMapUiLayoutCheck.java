package com.example.examplemod.client.screen;

import com.example.examplemod.client.map.CityMapPanel;

/**
 * Headless layout contract for the World Map chrome.
 *
 * <p>The point of this check is that render bounds and click bounds cannot disagree: both come from
 * {@link WorldMapUiLayout}, so a control that is painted is by construction the control that is
 * clickable. Everything here is checked at the geometry level, across the responsive widths the
 * screen has to survive, without a client.
 */
public final class WorldMapUiLayoutCheck {
    private static int checks;

    private static void require(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static final int SCREEN_HEIGHT = 380;

    /** Realistic measured widths: a short mode name and the longest global one, per language. */
    private static int[] modeLabels() { return new int[] { 38, 58, 46, 52 }; }
    private static int[] globalLabels() { return new int[] { 40, 44, 52, 50, 64, 72, 30, 50 }; }

    public static void main(String[] args) {
        CommunityPaletteCheck.main(args);
        EstateAtlasCheck.main(args);
        AtlasInteractionCheck.run();
        checkControlMotion();
        checkWorkspace();
        require(CityMapClaimAccess.allowed(true,true,true,false,false,false),"root enables claim");
        require(CityMapClaimAccess.allowed(true,true,false,true,false,false),"workspace enables claim");
        require(CityMapClaimAccess.allowed(true,true,false,false,true,false),"own management atlas enables claim");
        require(!CityMapClaimAccess.allowed(true,true,false,false,true,true),"read-only atlas disables claim");
        require(!CityMapClaimAccess.allowed(true,true,false,false,false,false),"unrelated screen disables claim");
        require(!CityMapClaimAccess.allowed(true,false,false,true,false,false),"resident cannot claim");
        require(!CityMapClaimAccess.allowed(false,true,false,true,false,false),"unfounded city cannot claim");
        for (int width : new int[]{320, 426, 640, 960}) for (int height : new int[]{240, 360, 540}) {
            var founding = CityFoundingLayout.compute(width,height);
            for (var rect : new WorldMapUiLayout.Rect[]{founding.panel(),founding.map(),founding.name(),founding.back(),founding.submit()}) {
                require(WorldMapUiLayout.withinScreen(width,height,rect),"founding bounds stay on screen");
                require(rect.width()>0&&rect.height()>0,"founding has usable bounds");
            }
            require(!founding.map().overlaps(founding.name()),"map never covers the name field");
            require(!founding.back().overlaps(founding.submit()),"founding actions do not overlap");
            require(founding.map().bottom()+14<founding.panel().bottom()-51,"map caption clears footer");
            require(founding.name().bottom()+30<founding.panel().bottom()-51,"founding summary clears footer");
        }
        int[] modes = modeLabels();
        int[] globals = globalLabels();
        // RU and EN label budgets including a compact 1500x870 screen at GUI scale 3.
        for (int[] widths : new int[][]{modes, {32, 38, 44, 42}}) {
            for (int w : new int[]{470,500,600,640,705,750}) {
                require(!WorldMapUiLayout.globalToolbarSecondRow(w, widths, globals),
                        "the standard game header stays on one row at " + w);
            }
            for (int width = 320; width <= 1280; width++) {
                int right=WorldMapUiLayout.title(width).right();
                for (int i=0;i<WorldMapUiLayout.MODE_COUNT;i++) {
                    var tab = WorldMapUiLayout.modeTab(width,i,widths);
                    require(tab.x()>right && WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, tab),
                            "each tab has its own hit target at " + width);
                    if (i!=WorldMapUiLayout.MODE_ENERGY) {
                        int minimum=WorldMapUiLayout.modeTabsLabelled(width)
                                ? WorldMapUiLayout.labelledWidth(widths[i]) : widths[i]+10;
                        require(WorldMapUiLayout.modeTabLabelled(width,i) && tab.width()>=minimum,
                                "every available destination is named at " + width);
                    }
                    right=tab.right();
                }
                require(right == WorldMapUiLayout.modeTabsRight(width, widths)
                                && !WorldMapUiLayout.globalToolbarOverlapsTabs(width, widths, globals),
                        "the full tab strip remains clickable at " + width);
                var toolbar = WorldMapUiLayout.globalToolbar(width,widths,globals);
                require(toolbar.right()<=width-WorldMapUiLayout.EDGE,"utilities stay on screen at "+width);
                int x=toolbar.x();
                for(int i=0;i<WorldMapUiLayout.GLOBAL_ACTIONS;i++){
                    var r=WorldMapUiLayout.globalButton(width,i,widths,globals);
                    require(r.x()>=x && r.width()>=22 && r.right()<=toolbar.right(),"utility target at "+width);
                    x=r.right();
                }
            }
        }
        for (int width : new int[]{320, 427, 480, 640, 854, 960, 1280, 1920}) {
            for (int height : new int[]{240, 270, 300, 360, 480, 540, 768, 1080}) {
                int mapWidth = WorldMapUiLayout.contextPanelLeft(width) - WorldMapUiLayout.EDGE - WorldMapUiLayout.NORMAL;
                int top = WorldMapUiLayout.popoverY(width,modes,globals) + WorldMapUiLayout.NORMAL;
                var controls = WorldMapUiLayout.viewButtons(mapWidth,height,top,new int[]{90,100,96,84});
                require(controls.getLast().bottom() + WorldMapUiLayout.NORMAL
                                < WorldMapUiLayout.statusStrip(width,height).y() - 60,
                        "large GUI keeps usable map height below the navigation controls");
                for (var control : controls) require(WorldMapUiLayout.withinScreen(width,height,control),
                        "atlas navigation controls fit at each GUI size");
                if (height < 320) require(controls.getFirst().y() == controls.getLast().y(),
                        "short atlas windows use one compact navigation row");
                if (height < 320) {
                    var legend = WorldMapUiLayout.legend(width,height);
                    var context = WorldMapUiLayout.contextPanel(width,height,modes,globals,Integer.MAX_VALUE);
                    require(legend.height() == WorldMapUiLayout.COMPACT_LEGEND_HEADER + WorldMapUiLayout.LEGEND_ROW,
                            "short atlas windows show one scrollable legend row");
                    require(context.height() >= WorldMapUiLayout.CARD_HEADER + WorldMapUiLayout.ACTION_HEIGHT,
                            "the compact legend leaves space for a complete selected-object action");
                }
            }
        }

        // ------------------------------------------------- mode tabs never overlap each other
        for (int width : WorldMapUiLayout.RESPONSIVE_WIDTHS) {
            WorldMapUiLayout.Rect previous = null;
            for (int index = 0; index < WorldMapUiLayout.MODE_COUNT; index++) {
                WorldMapUiLayout.Rect tab = WorldMapUiLayout.modeTab(width, index, modes);
                require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, tab),
                        "mode tab " + index + " stays on screen at " + width);
                require(tab.contains(tab.x() + 1, tab.y() + 1),
                        "mode tab hitbox matches its render bounds at " + width);
                require(tab.height() == WorldMapUiLayout.TAB_HEIGHT,
                        "every mode tab shares one height at " + width);
                if (previous != null) {
                    require(!previous.overlaps(tab), "mode tabs do not overlap at " + width);
                    require(tab.x() >= previous.right(), "mode tabs are laid out in reading order at " + width);
                }
                previous = tab;
            }
            WorldMapUiLayout.Rect tabs = WorldMapUiLayout.modeTabs(width, modes);
            require(tabs.right() == previous.right(),
                    "the tabs plate ends exactly where the last tab ends at " + width);
            require(tabs.y() == WorldMapUiLayout.EDGE, "the mode tabs sit on the top edge at " + width);
        }

        // ------------------------------------------- global controls never overlap or collide
        for (int width : WorldMapUiLayout.RESPONSIVE_WIDTHS) {
            WorldMapUiLayout.Rect previous = null;
            for (int index = 0; index < WorldMapUiLayout.GLOBAL_ACTIONS; index++) {
                WorldMapUiLayout.Rect button = WorldMapUiLayout.globalButton(width, index, modes, globals);
                require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, button),
                        "global action " + index + " stays on screen at " + width);
                require(button.contains(button.x() + 1, button.y() + 1),
                        "global action hitbox matches its render bounds at " + width);
                require(button.height() == WorldMapUiLayout.BUTTON_HEIGHT,
                        "every global action shares one height at " + width);
                if (previous != null) {
                    require(!previous.overlaps(button), "global actions do not overlap at " + width);
                    require(button.x() >= previous.right(), "global actions keep a gap at " + width);
                }
                previous = button;
            }
            WorldMapUiLayout.Rect plate = WorldMapUiLayout.globalToolbar(width, modes, globals);
            require(plate.right() == previous.right(),
                    "the toolbar plate ends where its last button ends at " + width
                            + " (plate " + plate + " vs last " + previous + ")");
            require(!WorldMapUiLayout.globalToolbarOverlapsTabs(width, modes, globals),
                    "the global toolbar never covers the mode tabs at " + width);
            require(!WorldMapUiLayout.globalToolbarOverlapsTabs(width, modes, new int[8]),
                    "a zero-width label set still clears the mode tabs at " + width);
        }

        // ------------------------------- the toolbar drops to a second row instead of colliding
        require(WorldMapUiLayout.globalToolbarSecondRow(320, modes, globals),
                "320 px cannot fit the toolbar beside the tabs, so it stacks");
        require(WorldMapUiLayout.globalToolbarY(320, modes, globals) > WorldMapUiLayout.EDGE,
                "the stacked toolbar leaves the tab row alone at 320");
        require(WorldMapUiLayout.globalToolbarY(1280, modes, globals) == WorldMapUiLayout.EDGE,
                "a wide screen keeps the toolbar in the header");
        require(WorldMapUiLayout.globalToolbarY(1280, modes, globals)
                        == WorldMapUiLayout.modeTabs(1280, modes).y(),
                "toolbar and tabs share the header row on a wide screen");
        require(WorldMapUiLayout.globalToolbarGap(1280, modes, globals) == WorldMapUiLayout.NORMAL,
                "a wide screen keeps the full spacing step");
        // Below the design widths the gap is what gives way, and the row still has to fit.
        int[] tiny = { 240, 260 };
        for (int width : tiny) {
            int gap = WorldMapUiLayout.globalToolbarGap(width, modes, globals);
            require(gap < WorldMapUiLayout.NORMAL,
                    "the gap tightens at " + width + " instead of running off the edge");
            require(WorldMapUiLayout.globalToolbar(width, modes, globals).right() <= width,
                    "the toolbar still fits at " + width);
            for (int index = 0; index < WorldMapUiLayout.GLOBAL_ACTIONS; index++) {
                require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT,
                                WorldMapUiLayout.globalButton(width, index, modes, globals)),
                        "global action " + index + " stays on screen even at " + width);
            }
        }
        for (int width : WorldMapUiLayout.RESPONSIVE_WIDTHS) {
            require(WorldMapUiLayout.globalToolbarGap(width, modes, globals) >= 0,
                    "the gap never goes negative at " + width);
        }

        // ------------------------------------------------- labels, and the disabled Electricity tab
        require(WorldMapUiLayout.modeTabsLabelled(1280), "a wide screen labels its mode tabs");
        require(WorldMapUiLayout.modeTabsLabelled(854),
                "854 px prioritises readable mode names over utility labels");
        require(WorldMapUiLayout.globalToolbarLabelled(1280, modes, globals),
                "a wide screen labels the global toolbar");
        require(!WorldMapUiLayout.globalToolbarLabelled(854, modes, globals),
                "a labelled toolbar is refused when it would not fit");
        int cities = WorldMapUiLayout.MODE_CITIES;
        require(WorldMapUiLayout.modeTabWidth(1280, cities, 75) == WorldMapUiLayout.modeTabWidth(854, cities, 75),
                "mode names stay readable at normal GUI sizes");
        require(WorldMapUiLayout.modeTabWidth(1280, cities, 75) > 75,
                "a labelled mode tab actually reserves room for its label");
        require(WorldMapUiLayout.modeTabWidth(426, cities, 75) >= 75 + 10,
                "compact names keep padding on both sides");
        // Per-item sizing: a short label does not inherit the widest label's padding.
        require(WorldMapUiLayout.modeTabWidth(1280, cities, 38) < WorldMapUiLayout.modeTabWidth(1280, cities, 75),
                "a short mode name gets a narrower tab than a long one at 1280");
        require(WorldMapUiLayout.globalButtonWidth(1280, modes, globals, WorldMapUiLayout.GLOBAL_HELP)
                        < WorldMapUiLayout.globalButtonWidth(1280, modes, globals, WorldMapUiLayout.GLOBAL_PROBLEMS),
                "a short global action is narrower than a long one at 1280");
        require(WorldMapUiLayout.globalButtonWidth(854, modes, globals, 0) == WorldMapUiLayout.compactWidth(),
                "a compact global action falls back to its glyph instead of truncating the label");
        require(WorldMapUiLayout.MODE_COUNT == 4 && WorldMapUiLayout.MODE_POLITICS == 3,
                "Politics follows Cities, Energy and Geology");
        require(WorldMapUiLayout.MODE_ENERGY == 1,
                "the disabled mode keeps its slot instead of vanishing");
        require(WorldMapUiLayout.GLOBAL_ACTIONS == 8,
                "the toolbar holds exactly the global actions, no mode-specific extras");
        require(WorldMapUiLayout.GLOBAL_CLOSE == WorldMapUiLayout.GLOBAL_ACTIONS - 1,
                "Close is the last global action");

        // ------------------------------------------------------ context panel is never off-screen
        for (int width : WorldMapUiLayout.RESPONSIVE_WIDTHS) {
            WorldMapUiLayout.Rect panel = WorldMapUiLayout.contextPanel(width, SCREEN_HEIGHT, modes, globals, 4000);
            require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, panel),
                    "the context panel is clamped to the screen at " + width);
            require(panel.right() <= width - WorldMapUiLayout.EDGE,
                    "the context panel keeps its margin at " + width);
            require(panel.x() >= WorldMapUiLayout.contextPanelLeft(width) - 1,
                    "the panel column is the one the layout reports at " + width);
            require(!panel.overlaps(WorldMapUiLayout.modeTabs(width, modes)),
                    "the context panel never covers the mode tabs at " + width);
            require(!panel.overlaps(WorldMapUiLayout.globalToolbar(width, modes, globals)),
                    "the context panel never covers the global toolbar at " + width);
            require(panel.height() <= SCREEN_HEIGHT,
                    "an oversized panel is clamped instead of overflowing at " + width);
            require(WorldMapUiLayout.contextPanel(width, SCREEN_HEIGHT, modes, globals, 10).height() == 10,
                    "a short panel keeps its content height at " + width);
            require(WorldMapUiLayout.contextPanel(width, SCREEN_HEIGHT, modes, globals, 0).height() == 0,
                    "an absent panel collapses to nothing at " + width);
        }

        // ----------------------------------------------------- popovers stay under the toolbar
        for (int width : WorldMapUiLayout.RESPONSIVE_WIDTHS) {
            WorldMapUiLayout.Rect layers = WorldMapUiLayout.layersPopover(width, modes, globals, 8, 214);
            WorldMapUiLayout.Rect search = WorldMapUiLayout.searchPopover(width, modes, globals, 5, 228);
            require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, layers),
                    "the layers popover stays on screen at " + width);
            require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, search),
                    "the search popover stays on screen at " + width);
            require(layers.y() >= WorldMapUiLayout.popoverY(width, modes, globals),
                    "popovers hang below the toolbar at " + width);
            for (int row = 0; row < 8; row++) {
                WorldMapUiLayout.Rect bounds = WorldMapUiLayout.layersRow(width, modes, globals, row, 214);
                require(bounds.contains(bounds.x() + 1, bounds.y() + 1),
                        "a layer row hitbox matches its render bounds at " + width);
                require(bounds.bottom() <= layers.bottom(),
                        "a layer row stays inside the popover at " + width);
                require(!bounds.overlaps(WorldMapUiLayout.layersRow(width, modes, globals, row + 1, 214)),
                        "layer rows do not overlap each other at " + width);
            }
            for (int row = 0; row < 5; row++) {
                WorldMapUiLayout.Rect bounds = WorldMapUiLayout.searchRow(width, modes, globals, row, 228);
                require(bounds.contains(bounds.x() + 1, bounds.y() + 1),
                        "a search row hitbox matches its render bounds at " + width);
                require(bounds.bottom() <= search.bottom(),
                        "a search row stays inside the popover at " + width);
            }
        }

        // ---------------------------------------------------------------- modals are centred, clamped
        for (int width : WorldMapUiLayout.RESPONSIVE_WIDTHS) {
            WorldMapUiLayout.Rect problem = WorldMapUiLayout.problemModal(width, SCREEN_HEIGHT);
            WorldMapUiLayout.Rect guide = WorldMapUiLayout.guideModal(width, SCREEN_HEIGHT);
            require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, problem),
                    "the problem card fits at " + width);
            require(WorldMapUiLayout.withinScreen(width, SCREEN_HEIGHT, guide),
                    "the guide card fits at " + width);
            require(problem.x() + problem.width() / 2 == width / 2,
                    "the problem card is centred at " + width);
            require(problem.bottom() <= SCREEN_HEIGHT, "the problem card clears the status strip at " + width);
            require(problem.height() < SCREEN_HEIGHT,
                    "the problem card is a card, not a full-screen takeover at " + width);
        }

        // ------------------------------------------------- status strip and spacing scale discipline
        for (int width : WorldMapUiLayout.RESPONSIVE_WIDTHS) {
            WorldMapUiLayout.Rect strip = WorldMapUiLayout.statusStrip(width, SCREEN_HEIGHT);
            require(strip.bottom() <= SCREEN_HEIGHT, "the status strip stays on screen at " + width);
            require(strip.x() >= WorldMapUiLayout.EDGE, "the status strip keeps its margin at " + width);
            require(WorldMapUiLayout.statusStrip(width, 0).bottom() <= SCREEN_HEIGHT,
                    "the status strip survives a zero-height screen at " + width);
        }
        require(WorldMapUiLayout.MICRO < WorldMapUiLayout.NORMAL
                        && WorldMapUiLayout.NORMAL < WorldMapUiLayout.SECTION
                        && WorldMapUiLayout.SECTION < WorldMapUiLayout.LARGE,
                "the spacing scale is strictly increasing");
        require(WorldMapUiLayout.EDGE == WorldMapUiLayout.NORMAL, "the screen edge uses the normal step");

        System.out.println("PASS: " + checks + " City hub / World Map responsive layout checks");
    }

    private static void checkWorkspace() {
        int[] labels = {50,74,61,46,90,72,52,68,84,96};
        for (int width : new int[]{320,427,480,640,854,960,1280,1920}) for (int height : new int[]{240,270,360,540,768,1080}) {
            int header=WorldMapUiLayout.headerBottom(width,modeLabels(),globalLabels());
            var tools=WorldMapUiLayout.workspaceTools(width,height,header,labels);
            require(tools.size()==labels.length,"all optional tools keep a hit box");
            require(tools.getFirst().y()==tools.getLast().y(),"supported widths fit all tools on one ribbon");
            for (boolean pinned : new boolean[]{false,true}) for (boolean expanded : new boolean[]{false,true}) {
                var layout=WorldMapUiLayout.workspace(width,height,tools.getLast().bottom(),0,pinned,expanded);
                var map=layout.map();
                var card=layout.inspector();
                int previousRight=map.right();
                for (double fraction : new double[]{1,.75,.5,.25,0}) {
                    var animated=WorldMapUiLayout.withInspector(layout,width,fraction);
                    require(animated.map().right() >= previousRight && !animated.map().overlaps(animated.inspector()),
                            "the sliding inspector never covers interactive terrain");
                    require(animated.map().y()==map.y() && animated.map().height()==map.height(),
                            "vertical projection is stable while the inspector slides");
                    require(animated.legend()==null || !animated.map().overlaps(animated.legend()),
                            "the legend follows the inspector");
                    previousRight=animated.map().right();
                }
                require(previousRight==width-WorldMapUiLayout.EDGE,"full width ends at the map margin");
                require(WorldMapUiLayout.withinScreen(width,height,map) && WorldMapUiLayout.withinScreen(width,height,card),
                        "canvas and inspector fit within the workspace");
                require(!map.overlaps(card) && map.y()==card.y(),"canvas and inspector align beneath a shared ribbon");
                var status=WorldMapUiLayout.statusStrip(width,height);
                require(!map.overlaps(status) && !card.overlaps(status),"workspace leaves the status controls clear");
                for (var tool : tools) {
                    require(!tool.overlaps(map) && !tool.overlaps(card),"toolbar bounds never intersect the canvas or inspector");
                }
                if (layout.legend()!=null) {
                    require(expanded || layout.legend().height()==WorldMapUiLayout.COMPACT_LEGEND_HEADER,
                            "collapsed legend reserves only its header");
                    require(!layout.legend().overlaps(card) && !layout.legend().overlaps(map),
                            "legend owns a separate section of the dock");
                }
                if (pinned) {
                    var primary=WorldMapUiLayout.cardAction(card,card.y()+WorldMapUiLayout.CARD_HEADER,0);
                    require(WorldMapUiLayout.visiblePart(primary,WorldMapUiLayout.cardBody(card)).equals(primary),
                            "primary action is fully visible before scrolling");
                }
            }
        }
        var panel=new WorldMapUiLayout.Rect(200,40,110,100);
        var body=WorldMapUiLayout.layerBody(panel);
        var scrolled=new WorldMapUiLayout.Rect(205,body.y()-5,70,16);
        var visible=WorldMapUiLayout.visiblePart(scrolled,body);
        require(!visible.contains(206,body.y()-1) && visible.contains(206,body.y()),
                "clipped layer actions cannot consume the header's clicks or paint focus there");
        require(!visible.contains(visible.right(),visible.y()) && !visible.contains(visible.x(),visible.bottom()),
                "adjacent hit zones use exclusive right and bottom edges");
    }

    private static void checkControlMotion() {
        var control = new ControlMotion();
        long ms = 1_000_000L;
        control.update(0,false,false,false,false);
        control.update(10*ms,false,true,true,true);
        require(control.hovered==0 && control.pressed==0 && control.selected==0,
                "new control transitions start at the current appearance");
        control.update(80*ms,false,true,true,true);
        require(control.hovered>0 && control.hovered<1 && control.pressed==1 && control.selected>0 && control.selected<1,
                "press, hover and selection use independent elapsed times");
        double hoverBefore = control.hovered;
        double selectedBefore = control.selected;
        control.update(80*ms,false,false,false,false);
        require(control.hovered==hoverBefore && control.pressed==1 && control.selected==selectedBefore,
                "reversing an in-flight transition preserves its current value");
        control.update(240*ms,false,false,false,false);
        require(control.hovered==0 && control.pressed==0 && control.selected==0,
                "all release transitions end without a queued replay");
        control.update(241*ms,true,true,true,true);
        require(control.hovered==1 && control.pressed==1 && control.selected==1,
                "Reduced Motion applies interaction states immediately");
        control.update(242*ms,true,false,false,false);
        require(control.hovered==0 && control.pressed==0 && control.selected==0,
                "Reduced Motion clears interaction states immediately");
    }
}
