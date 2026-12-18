package com.example.examplemod.client.map;

import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryStack;

/** Invoked from the isolated QA client's title screen render, after shader registration. */
public final class TerrainPixelSmoke {
    private static final int LEFT=16, TOP=15, LENGTH=128;
    private static final int RED=0xffff0000, BLUE=0xff0000ff, GREEN=0xff00ff00;
    private static void require(boolean ok,String reason) { if (!ok) throw new AssertionError(reason); }

    private static int pixel(double x,double y) {
        var window=Minecraft.getInstance().getWindow();
        int sx=(int)Math.floor(x*window.getGuiScale());
        int sy=window.getHeight()-1-(int)Math.floor(y*window.getGuiScale());
        try (var stack=MemoryStack.stackPush()) {
            var p=stack.malloc(4);
            GL11.glReadPixels(sx,sy,1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,p);
            return (p.get(0)&255)<<16 | (p.get(1)&255)<<8 | (p.get(2)&255);
        }
    }
    private static int sample(double x) { return pixel(LEFT+x, TOP+64.5); }
    private static void paint(GuiGraphics g,TerrainAtlas.Slot slot,boolean smooth,boolean coarse) {
        g.fill(LEFT-2,TOP-2,LEFT+LENGTH+2,TOP+LENGTH+2,0xff15273b); g.flush();
        TerrainAtlas.begin();
        TerrainAtlas.queue(slot,LEFT,TOP,LEFT+LENGTH,TOP+LENGTH,0,0,32,smooth,coarse,1);
        TerrainAtlas.flush(g);
    }
    public static void run(GuiGraphics g) {
        checkPlayerFace(g);
        checkWarmTiles(g);
        int[] terrain=new int[1024], adjacent=new int[1024]; Arrays.fill(adjacent,GREEN);
        for (int i=0;i<terrain.length;i++) {
            int x=i%32;
            terrain[i]=x<8?RED:x<16?BLUE:x<24?0:x==26?0x80ff0000:RED;
        }
        TerrainAtlas.begin();
        var slot=TerrainAtlas.acquire(new Object()); var neighbour=TerrainAtlas.acquire(new Object());
        var a=new TerrainAtlas.Slot[9]; var b=new TerrainAtlas.Slot[9];
        TerrainAtlas.upload(slot,terrain,a); TerrainAtlas.upload(neighbour,adjacent,b);
        try {
            paint(g,slot,false,false);
            int sharp=sample(31.25), background=sample(80.25);
            require((sharp>>16)>240 && (sharp&255)<6,"nearest mode pixel="+Integer.toHexString(sharp));
            require(background!=sharp,"unknown area painted as known");
            paint(g,slot,true,false);
            int smooth=sample(31.25), edge=sample(127.25);
            require(sample(30.75)==sharp, "smoothing blurred the interior of a magnified terrain sample");
            require((smooth>>16)>40 && (smooth&255)>30 && smooth!=sharp,"smooth mode not interpolated: "+Integer.toHexString(smooth));
            require(sample(64.25)==background && sample(95.75)==background,"smoothing disclosed an unknown texel");
            require((edge>>16)>240 && (edge&65535)<1030,"adjacent atlas cell leaked: "+Integer.toHexString(edge));
            require(sample(106.25)!=background,"measured partial terrain not drawn");
            paint(g,slot,true,true);
            require(sample(106.25)==background,"overview fallback exposed uncertain fine cell");
            require((sample(20.25)>>16)>240,"fully covered overview fallback lost");
            g.fill(LEFT,TOP,LEFT+LENGTH,TOP+LENGTH,0xff15273b); g.flush();
            TerrainAtlas.begin();
            double seam=LEFT+63.375;
            TerrainAtlas.queue(slot,LEFT,TOP,seam,TOP+LENGTH,0,0,4,true,false,1);
            TerrainAtlas.queue(slot,seam,TOP,LEFT+LENGTH,TOP+LENGTH,0,0,4,true,false,1);
            TerrainAtlas.flush(g);
            for (double x=seam-2;x<=seam+2;x+=.22) require((pixel(x,TOP+40.25)>>16)>240,"hole at fractional tile boundary");
            // Now the same slots represent actual map neighbours. A colour ramp crosses the
            // boundary continuously; an unrelated adjacent atlas slot above had no influence.
            a[5]=neighbour; b[3]=slot;
            TerrainAtlas.refreshGutters(slot,a); TerrainAtlas.refreshGutters(neighbour,b);
            g.fill(LEFT,TOP,LEFT+LENGTH,TOP+LENGTH,0xff15273b); g.flush();
            TerrainAtlas.begin();
            TerrainAtlas.queue(slot,LEFT,TOP,LEFT+64,TOP+LENGTH,16,0,16,true,false,1);
            TerrainAtlas.queue(neighbour,LEFT+64,TOP,LEFT+128,TOP+LENGTH,0,0,16,true,false,1);
            TerrainAtlas.flush(g);
            int mixedA=sample(63.5),mixedB=sample(64.5);
            require((mixedA>>16)>40 && (mixedA>>8&255)>30 && (mixedB>>16)>30 && (mixedB>>8&255)>40,
                    "world-border filter discontinuity "+Integer.toHexString(mixedA)+" / "+Integer.toHexString(mixedB));
            System.out.printf("TERRAIN_GL_PASS sharp=%06x smooth=%06x unknown=%06x edge=%06x%n",sharp,smooth,background,edge);
        } finally { slot.owner=null; neighbour.owner=null; }
    }

    private static void checkPlayerFace(GuiGraphics graphics) {
        var mc = Minecraft.getInstance();
        var id = mc.player.getUUID();
        var dim = mc.level.dimension().location();
        var skin = new int[64 * 64];
        for (int y = 8; y < 16; y++) {
            Arrays.fill(skin, y * 64 + 8, y * 64 + 16, GREEN);
            Arrays.fill(skin, y * 64 + 44, y * 64 + 48, BLUE);
        }
        var panel = new CityMapPanel(net.minecraft.core.BlockPos.ZERO, dim, java.util.List.of());
        var friend = new com.example.examplemod.network.NearbyScenePayload.Friend(id, 64, 64);
        com.example.examplemod.client.LauncherSkins.receive(new com.example.examplemod.auth.LauncherSkinNetwork.Skin(id, false, skin));
        try {
            com.example.examplemod.client.NearbySceneClient.accept(new com.example.examplemod.network.NearbyScenePayload(
                    dim, true, java.util.List.of(friend), true, java.util.List.of()));
            int x = panel.worldToScreenX(64), y = panel.worldToScreenY(64);
            graphics.drawManaged(() -> com.example.examplemod.client.screen.MapSocialLayer.render(
                    graphics, panel, x - 24, y - 24, 48, 48, -1, -1));
            int face = pixel(x - 3, y), hat = pixel(x + 3, y);
            require(face == (GREEN & 0xffffff) && hat == (BLUE & 0xffffff),
                    String.format("atlas player face or hat hidden: %06x / %06x", face, hat));
            System.out.printf("MAP_FACE_GL_PASS face=%06x hat=%06x%n", face, hat);
        } finally {
            com.example.examplemod.client.NearbySceneClient.accept(new com.example.examplemod.network.NearbyScenePayload(
                    dim, false, java.util.List.of(), true, java.util.List.of()));
            com.example.examplemod.client.LauncherSkins.receive(new com.example.examplemod.auth.LauncherSkinNetwork.Skin(id, false, null));
        }
    }

    private static void sampleLayer(String name, GuiGraphics graphics, Runnable draw) {
        long[] samples=new long[60];
        for (int i=-10;i<samples.length;i++) {
            graphics.flush();
            GL11.glFinish();
            long start=System.nanoTime();
            draw.run();
            graphics.flush();
            GL11.glFinish();
            if (i>=0) samples[i]=System.nanoTime()-start;
        }
        Arrays.sort(samples);
        System.out.printf("MAP_LAYER %s medianMs=%.2f p95Ms=%.2f%n",name,samples[29]/1e6,samples[56]/1e6);
    }

    private static void checkWarmTiles(GuiGraphics graphics) {
        var binding = MapViewBindings.find(com.example.examplemod.client.CityPublicDirectory.viewId());
        require(binding != null, "atlas has no confirmed terrain scope");
        var store = TerrainCache.store(binding);
        int columns = 20, rows = 16, origin = 400;
        var tiles = new TerrainTileTexture[columns * rows];
        var colors = new int[1024];
        Arrays.fill(colors, GREEN);
        var contours = new java.util.BitSet();
        var heights = new short[0];
        var neighbours = new TerrainTileTexture[9];
        long deadline = System.nanoTime() + 10_000_000_000L;
        try {
            TerrainAtlas.begin();
            var raw = new TerrainTileStore.Tile(colors, contours, true, 1, heights, 17, binding.worldId());
            for (int i = 0; i < tiles.length; i++) {
                int x = origin + i % columns, z = origin + i / columns;
                store.put(x, z, 0, raw);
                var tile = new TerrainTileTexture("warm-" + i);
                tiles[i] = tile;
                tile.useSource(17, colors);
                while (!tile.current(17)) {
                    require(System.nanoTime() < deadline, "timed out preparing warm tiles");
                    tile.build(colors, contours, 1, heights, 0, neighbours);
                    if (!tile.current(17)) java.util.concurrent.locks.LockSupport.parkNanos(100_000);
                }
                TerrainCache.keep(store, x, z, 0, tile);
            }
            for (int open = 0; open < 2; open++) {
                var panel = new CityMapPanel(binding.anchor(), binding.dimension(), java.util.List.of());
                panel.setDrawInternalControls(false);
                panel.restoreView(origin * 32 + columns * 16, origin * 32 + rows * 16, 1);
                panel.render(graphics, 0, 0, columns * 32, rows * 32, -1, -1);
                if (open == 1) {
                    var window = Minecraft.getInstance().getWindow();
                    var pins = new java.util.ArrayList<AtlasPreferences.Pin>();
                    for (int i=0;i<AtlasPreferences.MAX_PINS;i++)
                        pins.add(new AtlasPreferences.Pin(origin*32+80+i%8*48, origin*32+64+i/8*32));
                    panel.setPersonalPins(pins);
                    long[] samples = new long[60];
                    for (int i=-10;i<samples.length;i++) {
                        panel.restoreView(origin*32+columns*16+i*.25,origin*32+rows*16,1);
                        GL11.glFinish();
                        long start=System.nanoTime();
                        panel.render(graphics,0,0,columns*32,rows*32,-1,-1);
                        graphics.flush();
                        GL11.glFinish();
                        if(i>=0)samples[i]=System.nanoTime()-start;
                    }
                    var labels = new MapLabelLayout();
                    var font = Minecraft.getInstance().font;
                    var icons = AtlasPlaceIcon.values();
                    sampleLayer("terrain-320", graphics, () -> {
                        TerrainAtlas.begin();
                        for (int i=0;i<tiles.length;i++) {
                            int x=i%columns*32, y=i/columns*32;
                            tiles[i].draw(x,y,x+32,y+32,0,0,32,false,false,1);
                        }
                        TerrainAtlas.flush(graphics);
                    });
                    sampleLayer("icons-64", graphics, () -> {
                        for (int i=0;i<pins.size();i++)
                            icons[i%icons.length].badge(graphics,20+i%8*48,20+i/8*32,5,false,false);
                    });
                    sampleLayer("labels-64", graphics, () -> {
                        labels.begin(0,0,640,512);
                        for (int i=0;i<pins.size();i++) {
                            String name="Pin "+i;
                            labels.offer(name,name,-1,20+i%8*48,20+i/8*32,7,font.width(name),MapLabelLayout.Priority.NORMAL);
                        }
                        labels.paint((name,color,x,y)->graphics.drawString(font,name,x,y,color,true));
                    });
                    Arrays.sort(samples);
                    System.out.printf("MAP_PAN framebuffer=%dx%d guiScale=%.1f pins=%d medianMs=%.2f p95Ms=%.2f maxMs=%.2f%n",
                            window.getWidth(),window.getHeight(),window.getGuiScale(),pins.size(),
                            samples[29]/1e6,samples[56]/1e6,samples[59]/1e6);
                }
                for (int i = 0; i < tiles.length; i++) {
                    require(TerrainCache.take(store, origin + i % columns, origin + i / columns, 0) == null,
                            "first frame did not claim warm tile " + i);
                }
                panel.releaseTerrainTextures();
            }
            for (int i = 0; i < tiles.length; i++) {
                int x = origin + i % columns, z = origin + i / columns;
                TerrainCache.keep(store, x, z, 0, new TerrainTileTexture("unbuilt-" + i));
                var restored = TerrainCache.take(store, x, z, 0);
                require(restored == tiles[i] && restored.current(17), "lost uploaded tile on reopen at " + i);
            }
            System.out.println("TERRAIN_WARM_PASS 320/320 uploaded tiles reused");
        } finally {
            for (var tile : tiles) if (tile != null) tile.close();
        }
    }
}
