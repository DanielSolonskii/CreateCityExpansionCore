package com.example.examplemod.client.map;

import com.example.examplemod.geology.VeinFootprint;
import com.example.examplemod.item.MagneticAnalyzerItem;
import com.example.examplemod.network.GeologyWideScanPayload;
import com.example.examplemod.network.GeologyWideScanPayload.Contour;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Заливка залежей широкого спектра магнитного анализатора
 * на глобальной карте.
 *
 * <p>Класс живёт как пара «клиентское состояние + слой
 * отрисовки» по образцу {@code LogisticsMapOverlay}:
 * проекцию и навигацию предоставляет {@link CityMapPanel},
 * здесь только приём пейлоада и рисование заливок.
 *
 * <p>Заливка полупрозрачная и окрашена по ресурсу залежи:
 * уголь — чёрный, железо — бирюзовый, медь — оранжевый,
 * известняк — белый; прочие ресурсы получают нейтральный
 * слой инструмента. Карта заливает полигон залежи по маске сервера.
 *
 * <p>Снимок держится до следующего скана и до десяти минут
 * с момента получения: геология устаёт, и карта не должна
 * обещать активность устаревших границ. Пейлоад привязан
 * к измерению — снимки другого мира не рисуются.
 */
@EventBusSubscriber(modid = "createcityexpansioncore", value = Dist.CLIENT)
public final class GeologyWideScanOverlay {

    /**
     * Срок годности снимка: игрок получал контуры у себя,
     * а не по репозиторию, поэтому хранить их вечно нельзя.
     */
    private static final long SNAPSHOT_LIFETIME_MILLIS = 10 * 60 * 1000L;

    /** Сколько точек эллипса сэмплируется на один контур. */
    private static final int CONTOUR_POINTS = 64;

    /** Прозрачность заливки: читается и terrain, и соседние залежи. */
    private static final int FILL_ALPHA = 0x59000000;

    /** Базовые цвета ресурсов: старшие байты задаёт FILL_ALPHA. */
    private static final int COAL_RGB = 0x000000;
    private static final int IRON_RGB = 0x40E0D0;
    private static final int COPPER_RGB = 0xE89338;
    private static final int LIMESTONE_RGB = 0xFFFFFF;

    /** Белизна на светлой бумаге карты слепит — ей отдельный туман. */
    private static final int LIMESTONE_FILL = 0x40FFFFFF;

    /** Ресурс вне палитры (например, цинк) — нейтральный слой. */
    private static final int OTHER_FILL = 0x4AD1A85A;

    /**
     * Цвет заливки по ресурсу. Собирается из FILL_ALPHA и
     * базового RGB один раз на ресурс; проблема «знать ID
     * на клиенте» здесь не возникает — идёт уже пейлоад.
     */
    private static Map<String, Integer> resourceFills() {
        Map<String, Integer> fills = new HashMap<>();
        fills.put("coal", FILL_ALPHA | COAL_RGB);
        fills.put("iron", FILL_ALPHA | IRON_RGB);
        fills.put("copper", FILL_ALPHA | COPPER_RGB);
        fills.put("limestone", LIMESTONE_FILL);
        fills.put("gold", FILL_ALPHA | 0xFFD04D);
        fills.put("zinc", FILL_ALPHA | 0xA892F0);
        return Map.copyOf(fills);
    }

    private static final Map<String, Integer> FILLS_BY_RESOURCE = resourceFills();

    private static ResourceLocation snapshotDimension;
    private static List<Contour> contours = List.of();
    private static long receivedAt;
    private static BlockPos origin;
    private static Contour hovered;
    private static int total;
    private static List<ResourceLocation> resources=List.of();
    private static final Map<ResourceLocation,Integer> counts=new HashMap<>();

    private GeologyWideScanOverlay() {
    }

    /**
     * Приём пейлоада широкого спектра. Вызывается из
     * клиентского хендлера через enqueueWork.
     */
    public static void accept(GeologyWideScanPayload payload) {
        snapshotDimension = payload.dimension();
        receivedAt = Util.getMillis();
        contours = payload.contours();
        origin=payload.origin();
        hovered=null;
        total=payload.foundTotal();
        counts.clear();
        for (var contour:contours) counts.merge(contour.resourceId(),1,Integer::sum);
        resources=counts.keySet().stream().sorted().toList();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        snapshotDimension = null;
        forgetGeometry();
        receivedAt = 0;
    }

    private static void forgetGeometry() {
        origin=null;
        hovered=null;
        total=0;
        resources=List.of();
        counts.clear();
        contours=List.of();
    }

    /** Keep only the fact that a scan expired. Search must not retain old coordinates. */
    private static boolean fresh(ResourceLocation dimension) {
        if (snapshotDimension==null) return false;
        if (Util.getMillis()-receivedAt>SNAPSHOT_LIFETIME_MILLIS) {
            if (origin!=null) forgetGeometry();
            return false;
        }
        return snapshotDimension.equals(dimension);
    }

    public static List<Contour> deposits(ResourceLocation dimension) {
        return fresh(dimension) ? contours : List.of();
    }

    public static BlockPos origin(ResourceLocation dimension) {
        return fresh(dimension) ? origin : null;
    }

    public static Contour hovered() {
        return fresh(snapshotDimension) ? hovered : null;
    }

    private static Component tr(String key,Object... values) {
        return Component.translatable("gui.createcityexpansioncore.atlas.scan."+key,values);
    }

    private static Component name(ResourceLocation resource) {
        return Component.translatableWithFallback("resource.createcityexpansioncore."+resource.getPath(),resource.getPath());
    }

    public static Component resourceLabel(ResourceLocation dimension, ResourceLocation resource) {
        return fresh(dimension) ? tr("count",name(resource),counts.getOrDefault(resource,0)) : name(resource);
    }

    private static Component distance(Component label,ResourceLocation dimension,ResourceLocation id,Contour only) {
        var player=Minecraft.getInstance().player;
        if (player==null || !player.level().dimension().location().equals(dimension)) return label;
        double nearest=Double.POSITIVE_INFINITY;
        for (var c:deposits(dimension)) {
            if (!id.equals(c.resourceId()) || only!=null && c!=only) continue;
            double dx=c.centerX()-player.getX(), dz=c.centerZ()-player.getZ();
            nearest=Math.min(nearest,dx*dx+dz*dz);
        }
        return Double.isFinite(nearest) ? tr("near",label,Math.round(Math.sqrt(nearest))) : label;
    }

    public static Component hint(ResourceLocation dimension, ResourceLocation id) {
        return tr("hint",distance(resourceLabel(dimension,id),dimension,id,null));
    }

    public static Component status(ResourceLocation dimension, Set<ResourceLocation> hidden) {
        if (snapshotDimension==null) return tr("none");
        if (!fresh(dimension)) return tr(origin==null?"expired":"other");
        long minutes=(Util.getMillis()-receivedAt)/60_000;
        Component age=minutes==0?tr("recent"):tr("age",minutes);
        if (contours.isEmpty()) return tr("empty",age);
        if (hidden.containsAll(resources)) return tr("hidden");
        if (hovered!=null && !hidden.contains(hovered.resourceId())) {
            var id=hovered.resourceId();
            return tr("hover",distance(name(id),dimension,id,hovered));
        }
        return tr("info",age,MagneticAnalyzerItem.WIDE_SCAN_RADIUS_BLOCKS,
                total>contours.size()?tr("fragment",contours.size(),total):contours.size());
    }

    /**
     * Слой карты. Вызывается из PolishedWorldMapScreen между
     * отрисовкой панели и версткой ограничений, с тем же
     * прямоугольником проёма, что и остальные слои карты.
     */
    public static List<ResourceLocation> resources(ResourceLocation dimension) {
        return fresh(dimension)?resources:List.of();
    }

    public static int resourceColor(ResourceLocation resource) {
        return fillOf(resource) | 0xFF000000;
    }

    public static void render(
            GuiGraphics graphics,
            CityMapPanel map,
            ResourceLocation mapDimension,
            int left,
            int top,
            int width,
            int height,
            int mouseX,
            int mouseY,
            java.util.Set<ResourceLocation> hidden
    ) {
        hovered=null;
        if (!fresh(mapDimension) || width<=0 || height<=0) return;
        var view=limit(left,top,width,height);
        boolean inside=mouseX>=left && mouseX<left+width && mouseY>=top && mouseY<top+height;
        double x=map.screenToWorldX(mouseX+.5), z=map.screenToWorldZ(mouseY+.5);
        graphics.enableScissor(left,top,left+width,top+height);
        try {
            scanRange(graphics,map);
            for (Contour contour : contours) {
                if (hidden.contains(contour.resourceId())) continue;
                fillDeposit(graphics, map, contour, view);
                if (inside && contains(contour,x,z)) hovered=contour;
            }
            if (hovered!=null) highlight(graphics,map,hovered);
        } finally {
            graphics.disableScissor();
        }
    }

    static boolean contains(Contour contour,double x,double z) {
        if (contour.footprint()!=null) return contour.footprint().contains(x,z);
        if (contour.radiusX()<=0 || contour.radiusZ()<=0) return false;
        double dx=x-contour.centerX(), dz=z-contour.centerZ();
        double cos=Math.cos(contour.rotationRadians()), sin=Math.sin(contour.rotationRadians());
        double u=(dx*cos+dz*sin)/contour.radiusX(), v=(dz*cos-dx*sin)/contour.radiusZ();
        return u*u+v*v<=1;
    }

    private static void scanRange(GuiGraphics g,CityMapPanel map) {
        int cx=map.worldToScreenX(origin.getX()), cy=map.worldToScreenY(origin.getZ());
        int r=(int)Math.round(map.zoom()*MagneticAnalyzerItem.WIDE_SCAN_RADIUS_BLOCKS);
        int samples=Math.clamp(r,24,1024);
        for (int i=0;i<samples;i++) {
            double a=2*Math.PI*i/samples;
            int x=cx+(int)Math.round(r*Math.cos(a)), y=cy+(int)Math.round(r*Math.sin(a));
            if (x<map.viewportLeft() || x>=map.viewportRight() || y<map.viewportTop() || y>=map.viewportBottom()) continue;
            g.fill(x,y,x+2,y+2,0xbdeac581);
        }
        g.renderOutline(cx-4,cy-4,9,9,0xcdeac581);
        g.fill(cx-1,cy-1,cx+2,cy+2,0xffffedc5);
    }

    private static void highlight(GuiGraphics g,CityMapPanel map,Contour c) {
        var fp=c.footprint();
        if (fp!=null) {
            for (var e:fp.edges()) line(g,map,fp.originX()+e.x0(),fp.originZ()+e.z0(),
                    fp.originX()+e.x1(),fp.originZ()+e.z1());
        } else {
            double cos=Math.cos(c.rotationRadians()), sin=Math.sin(c.rotationRadians());
            double px=c.centerX()+c.radiusX()*cos, pz=c.centerZ()+c.radiusX()*sin;
            for (int i=1;i<=CONTOUR_POINTS;i++) {
                double angle=Math.PI*2*i/CONTOUR_POINTS;
                double u=c.radiusX()*Math.cos(angle),v=c.radiusZ()*Math.sin(angle);
                double x=c.centerX()+u*cos-v*sin, z=c.centerZ()+u*sin+v*cos;
                line(g,map,px,pz,x,z);
                px=x;
                pz=z;
            }
        }
        int x=map.worldToScreenX(c.centerX()),y=map.worldToScreenY(c.centerZ());
        g.fill(x-4,y,x+5,y+1,0xffffedc5);
        g.fill(x,y-4,x+1,y+5,0xffffedc5);
    }

    private static void line(GuiGraphics g,CityMapPanel map,double x0,double z0,double x1,double z1) {
        int x=map.worldToScreenX(x0), y=map.worldToScreenY(z0);
        int endX=map.worldToScreenX(x1),endY=map.worldToScreenY(z1);
        if (Math.max(x,endX)<map.viewportLeft() || Math.min(x,endX)>=map.viewportRight()
                || Math.max(y,endY)<map.viewportTop() || Math.min(y,endY)>=map.viewportBottom()) return;
        int dx=endX-x,dy=endY-y,steps=Math.max(Math.abs(dx),Math.abs(dy));
        for (int i=0;i<steps;i++) {
            int px=x+dx*i/steps,py=y+dy*i/steps;
            g.fill(px,py,px+1,py+1,0xffffedc5);
        }
    }

    /** Проём карты, расширенный на толщину краевого шума. */
    private static View limit(int left, int top, int width, int height) {
        return new View(left - 4, top - 4, width + 8, height + 8);
    }

    private record View(int left, int top, int width, int height) {
        int right() {
            return left + width;
        }

        int bottom() {
            return top + height;
        }
    }

    private static int fillOf(ResourceLocation resource) {
        return FILLS_BY_RESOURCE.getOrDefault(
                resource.getPath(),
                OTHER_FILL
        );
    }

    private static void fillFootprint(GuiGraphics graphics, CityMapPanel map,
                                      VeinFootprint footprint, View view, int color) {
        int originX = footprint.originX();
        int originZ = footprint.originZ();
        int extent = VeinFootprint.SIDE * VeinFootprint.STEP;
        int top = Math.max(view.top(), map.worldToScreenY(originZ));
        int bottom = Math.min(view.bottom(), map.worldToScreenY(originZ + extent));
        if (top >= bottom || map.worldToScreenX(originX) >= view.right()
                || map.worldToScreenX(originX + extent) <= view.left()) {
            return;
        }

        // Pair crossings on each scanline so concave outlines and holes are preserved.
        List<List<Double>> rows = new ArrayList<>(Collections.nCopies(bottom - top, null));
        for (VeinFootprint.Edge edge : footprint.edges()) {
            int z0 = map.worldToScreenY(originZ + edge.z0());
            int z1 = map.worldToScreenY(originZ + edge.z1());
            if (z0 == z1) {
                continue;
            }
            int x0 = map.worldToScreenX(originX + edge.x0());
            int x1 = map.worldToScreenX(originX + edge.x1());
            double slope = (double) (x1 - x0) / (z1 - z0);
            int from = Math.max(top, Math.min(z0, z1));
            int to = Math.min(bottom, Math.max(z0, z1));
            for (int z = from; z < to; z++) {
                int row = z - top;
                List<Double> crossings = rows.get(row);
                if (crossings == null) {
                    crossings = new ArrayList<>();
                    rows.set(row, crossings);
                }
                crossings.add(x0 + (z + 0.5 - z0) * slope);
            }
        }
        for (int row = 0; row < rows.size(); row++) {
            List<Double> crossings = rows.get(row);
            if (crossings == null) {
                continue;
            }
            crossings.sort(Double::compare);
            for (int i = 1; i < crossings.size(); i += 2) {
                int left = Math.max(view.left(), (int) Math.ceil(crossings.get(i - 1) - 0.5));
                int right = Math.min(view.right(), (int) Math.ceil(crossings.get(i) - 0.5));
                if (left < right) {
                    graphics.fill(left, top + row, right, top + row + 1, color);
                }
            }
        }
    }

    /**
     * Полупрозрачная заливка одной залежи: её эллипс в
     * повороте растеризуется построчно (scanline). Выпуклый
     * эллипс даёт на каждую строку один интервал по X, поэтому
     * спаны достаточно собрать из проекций граничных точек.
     */
    private static void fillDeposit(
            GuiGraphics graphics,
            CityMapPanel map,
            Contour contour,
            View view
    ) {
        if (contour.footprint() != null) {
            fillFootprint(graphics, map, contour.footprint(), view, fillOf(contour.resourceId()));
            return;
        }

        /*
         * Граничные точки в экранных координатах: угол 0 и
         * 2π совпадают, поэтому первый столбец переписывает
         * последний и кольцо замыкается само.
         */
        int[] xs = new int[CONTOUR_POINTS];
        int[] ys = new int[CONTOUR_POINTS];
        double cos = Math.cos(contour.rotationRadians());
        double sin = Math.sin(contour.rotationRadians());

        for (int index = 0; index < CONTOUR_POINTS; index++) {
            double angle = Math.PI * 2 * index / CONTOUR_POINTS;
            double localX = contour.radiusX() * Math.cos(angle);
            double localZ = contour.radiusZ() * Math.sin(angle);

            double worldX = contour.centerX() + localX * cos - localZ * sin;
            double worldZ = contour.centerZ() + localX * sin + localZ * cos;

            xs[index] = map.worldToScreenX(worldX);
            ys[index] = map.worldToScreenY(worldZ);
        }

        int color = fillOf(contour.resourceId());
        int minY = Math.max(view.top(), minY(ys));
        int maxY = Math.min(view.bottom() - 1, maxY(ys));
        if (minY > maxY) {
            return;
        }

        /*
         * Спан строки: минимальный и максимальный X среди точек
         * границы на этой строке и на рёбрах, проходящих через
         * неё. Контур замкнут — ведущего ребра не требуется.
         */
        int[] minX = new int[maxY - minY + 1];
        int[] maxX = new int[maxY - minY + 1];
        java.util.Arrays.fill(minX, Integer.MAX_VALUE);
        java.util.Arrays.fill(maxX, Integer.MIN_VALUE);

        for (int index = 0; index < CONTOUR_POINTS; index++) {
            int next = (index + 1) % CONTOUR_POINTS;
            addEdge(xs, ys, minX, maxX, minX.length, minY, xs[index], ys[index],
                    xs[next], ys[next]);
        }

        for (int row = 0; row < minX.length; row++) {
            if (minX[row] > maxX[row]) {
                continue;
            }
            /*
             * Строки уже обрезаны по вертикали проёма, спаны —
             * по горизонтали: заливка не должна вылезать на
             * рамку и колонку карты.
             */
            int fromX = Math.max(minX[row], view.left());
            int toX = Math.min(maxX[row], view.right() - 1);
            if (fromX > toX) {
                continue;
            }
            graphics.fill(
                    fromX,
                    minY + row,
                    toX + 1,
                    minY + row + 1,
                    color
            );
        }
    }

    private static int minY(int[] ys) {
        int result = ys[0];
        for (int y : ys) {
            result = Math.min(result, y);
        }
        return result;
    }

    private static int maxY(int[] ys) {
        int result = ys[0];
        for (int y : ys) {
            result = Math.max(result, y);
        }
        return result;
    }

    /**
     * Добавляет в спаны строк всех пиксели ребра между двумя
     * граничными точками. Растровая раскладка ребра идёт по
     * Брезенхэму — той же разметке, что и другие линии карты,
     * поэтому заливка согласована с линией ограничения.
     */
    private static void addEdge(
            int[] xs,
            int[] ys,
            int[] minX,
            int[] maxX,
            int rows,
            int minY,
            int x1,
            int y1,
            int x2,
            int y2
    ) {
        int dx = Math.abs(x2 - x1);
        int sx = x1 < x2 ? 1 : -1;
        int dy = -Math.abs(y2 - y1);
        int sy = y1 < y2 ? 1 : -1;
        int error = dx + dy;
        int x = x1;
        int y = y1;
        while (true) {
            int row = y - minY;
            if (row >= 0 && row < rows) {
                minX[row] = Math.min(minX[row], x);
                maxX[row] = Math.max(maxX[row], x);
            }
            if (x == x2 && y == y2) {
                break;
            }
            int doubled = error * 2;
            if (doubled >= dy) {
                error += dy;
                x += sx;
            }
            if (doubled <= dx) {
                error += dx;
                y += sy;
            }
        }
    }
}
