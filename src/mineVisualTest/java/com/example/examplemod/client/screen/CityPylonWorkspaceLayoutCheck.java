package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import net.minecraft.resources.ResourceLocation;

import java.util.Set;

public final class CityPylonWorkspaceLayoutCheck {
    private static int checks;
    private static void require(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        for (int width : new int[]{320, 427, 539, 540, 640, 854, 1024, 1920}) {
            for (int height : new int[]{180, 240, 360, 480, 720, 1080}) {
                var center = CityPylonWorkspaceLayout.calculate(width, height, false, true);
                require(center.sidebarWidth() == 0 && center.scale() > 0, "city center uses the whole panel");
                double centerRight = center.originX() + center.virtualWidth() * center.scale();
                double centerBottom = center.originY() + center.virtualHeight() * center.scale();
                require(centerRight <= center.x() + center.width() + 0.001
                        && centerBottom <= center.y() + center.height() + 0.001, "city center fits the content viewport");
                require(Math.abs(center.localX(centerRight) - center.virtualWidth()) < 0.001
                        && Math.abs(center.localY(centerBottom) - center.virtualHeight()) < 0.001,
                        "city center click positions match the scaled rendering");
                int centerFrameRight = center.frameX()+center.frameWidth();
                int closedInset = CityPylonNewspaper.trigger(center).right()-centerFrameRight;
                int openInset = CityPylonNewspaper.page(center,width).right()-centerFrameRight;
                for (int inset : new int[]{closedInset, (closedInset+openInset)/2, openInset}) {
                    var withPaper = CityPylonWorkspaceLayout.calculate(width,height,false,true,inset);
                    int frameRight = withPaper.frameX()+withPaper.frameWidth();
                    require(withPaper.frameX() >= 12 && frameRight + inset <= width - 12,
                            "newspaper rail fits beside the city center throughout its slide");
                    var trigger = CityPylonNewspaper.trigger(withPaper);
                    var paper = CityPylonNewspaper.page(withPaper,width);
                    var estates = withPaper.estateEntry();
                    var close = withPaper.closeRect();
                    require(estates.x() >= withPaper.frameX() && estates.right() + 4 < close.x()
                                    && estates.y() == close.y() && estates.bottom() < withPaper.y()
                                    && estates.right() < trigger.x() && estates.right() < paper.x(),
                            "estate entry stays clear of the newspaper, close button and overview");
                    require(estates.height() >= 22 && estates.width() >= 26
                                    && (inset != closedInset || estates.width() >= 90),
                            "office shortcut has a full label in the default view and a usable compact target");
                    require(estates.contains(estates.x() + estates.width() / 2, estates.y() + estates.height() / 2)
                                    && !estates.contains(close.x(), close.y()),
                            "estate hit target matches its header bounds");
                    int titleWidth = withPaper.overviewTitleWidth(estates);
                    int titleCenter = withPaper.frameX() + withPaper.frameWidth() / 2;
                    int nameEnd = withPaper.frameX() + 31 + withPaper.overviewCityWidth(estates, titleWidth);
                    require(titleWidth == 0 ? nameEnd < estates.x()
                                    : nameEnd < titleCenter - titleWidth / 2 && titleCenter + titleWidth / 2 < estates.x(),
                            "the city name and title cannot cover the office shortcut");
                    require(trigger.x() > frameRight && trigger.right() <= paper.x()
                                    && trigger.height() >= 2 * trigger.width(),
                            "the newspaper trigger is tall, narrow and outside the city frame");
                    require(paper.y() == withPaper.frameY() && paper.height() == withPaper.frameHeight(),
                            "the newspaper shares the city frame's top and bottom edges");
                    int pageWidth = withPaper.virtualWidth(), pageHeight = withPaper.virtualHeight();
                    var reference = CityPylonOverviewScreen.overviewTile(pageWidth,pageHeight,0,false);
                    var map = CityPylonOverviewScreen.overviewTile(pageWidth,pageHeight,2,true);
                    for (int col = 0; col < 3; col++) {
                        var top = CityPylonOverviewScreen.overviewTile(pageWidth,pageHeight,col,false);
                        var bottom = CityPylonOverviewScreen.overviewTile(pageWidth,pageHeight,col,true);
                        require(top.x() == bottom.x() && top.width() == reference.width()
                                        && bottom.width() == reference.width(),
                                "overview cards share equal-width columns");
                        require(top.bottom() < bottom.y() && top.right() <= pageWidth,
                                "overview cards have gutters and fit within the page");
                        if (col < 2) require(top.height() == reference.height()
                                        && bottom.height() == reference.height(),
                                "the four left overview cards share one height");
                        else require(top.height() < reference.height() && bottom.height() > reference.height()
                                        && bottom.bottom() == CityPylonOverviewScreen.overviewTile(pageWidth,pageHeight,0,true).bottom(),
                                "compact community gives the map extra height and a shared bottom edge");
                    }
                    double mapX = withPaper.originX() + ((map.x()+map.right())/2.0) * withPaper.scale();
                    double mapY = withPaper.originY() + ((map.y()+map.bottom())/2.0) * withPaper.scale();
                    require(map.contains(withPaper.localX(mapX),withPaper.localY(mapY)),
                            "scaled map center remains inside its rendered click area");
                    require(withPaper.contains(mapX,mapY) && mapX < frameRight,
                            "minimap stays inside the city content while the newspaper opens");
                }
                for (boolean root : new boolean[]{false, true}) {
                    var l = CityPylonWorkspaceLayout.calculate(width, height, root);
                    require(l.scale() > 0 && Float.isFinite(l.scale()), "valid scale");
                    require(l.x()+l.width() <= width-8 && l.y()+l.height() <= height-24, "viewport inside window");
                    require(l.navY(4)+l.navHeight() <= height-34, "map navigation does not overlap Back");
                    require(l.navHeight() >= 12, "navigation remains clickable");
                    double left = root ? 180 : 0, top = root ? 76 : 0;
                    double right = left+l.virtualWidth(), bottom = top+l.virtualHeight();
                    for(double x:new double[]{left, (left+right)/2, right}) {
                        double sx=l.originX()+x*l.scale();
                        require(Math.abs(l.localX(sx)-x)<0.001,"horizontal hit test matches rendered point");
                        require(sx >= l.x()-0.001 && sx <= l.x()+l.width()+0.001,"whole page fits horizontally");
                    }
                    for(double y:new double[]{top, (top+bottom)/2, bottom}) {
                        double sy=l.originY()+y*l.scale();
                        require(Math.abs(l.localY(sy)-y)<0.001,"vertical hit test matches rendered point");
                        require(sy >= l.y()-0.001 && sy <= l.y()+l.height()+0.001,"whole page fits vertically");
                    }
                    require(l.contains(l.x(),l.y()),"top-left accepts input");
                    require(!l.contains(l.x()-1,l.y()),"sidebar cannot click content");
                    require(!l.contains(l.x()+l.width(),l.y()),"right edge excludes input");
                    require(!l.contains(l.x(),l.y()+l.height()),"footer cannot click content");
                }
            }
        }
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        var base = new CityPlot(dimension, 0, 0);
        require(CityPylonOverviewScreen.countChunks(Set.of()) == 0, "no claims cover no chunks");
        require(CityPylonOverviewScreen.countChunks(Set.of(base, new CityPlot(dimension, 1, 0))) == 28,
                "adjacent plots share chunks at the boundary");
        require(CityPylonOverviewScreen.countChunks(Set.of(base, new CityPlot(dimension, -1, 0))) == 32,
                "negative plot coordinates use floor division");
        System.out.println("PASS: "+checks+" workspace viewport, navigation and input checks");
    }
}
