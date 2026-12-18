package com.example.examplemod.client.map;
import com.example.examplemod.client.AllianceClient;
import net.minecraft.client.gui.GuiGraphics;
import java.util.UUID;
/** State membership adds a shield to a city marker without claiming any intervening land. */
public final class AllianceMapPresentation {
    private static final String[] SHIELDS = {
        com.example.examplemod.city.CityIdentity.template(0),
        com.example.examplemod.city.CityIdentity.template(1),
        com.example.examplemod.city.CityIdentity.template(2)
    };
    private AllianceMapPresentation(){}
    public static void marker(GuiGraphics g,int x,int y,int radius,UUID city) {
        var alliance=AllianceClient.forCity(city);
        if(alliance==null)return;
        int color=0xFF000000|alliance.getInt("Color");
        int right=x+radius, top=y-radius;
        if(AllianceClient.focusedCities.contains(city)) {
            g.renderOutline(x-radius-1,top-1,2*radius+2,2*radius+2,MapPalette.PAPER_SUNK);
            g.renderOutline(x-radius,top,2*radius,2*radius,color);
        }
        if (!alliance.getBoolean("Founded")) return;
        // A shield sits over the corner, keeping the city's own colour visible in the centre.
        int size = radius >= 6 ? 12 : 8;
        int left = right - size/2, bottom = top + size/2;
        String shield = SHIELDS[Math.floorMod(alliance.getInt("Emblem"),SHIELDS.length)];
        g.fill(left,bottom-size,left+size,bottom,MapPalette.PAPER_SUNK);
        for (int dy=0;dy<size;dy++) {
            int v = (2*dy+1)*16/size;
            for (int dx=0;dx<size;dx++) {
                int u = (2*dx+1)*16/size;
                char ink = shield.charAt(v*32+u);
                if (ink!='0') g.fill(left+dx,bottom-size+dy,left+dx+1,bottom-size+dy+1,
                        com.example.examplemod.city.CityIdentity.colour(ink-'0',color));
            }
        }
        if (alliance.hasUUID("Capital") && city.equals(alliance.getUUID("Capital"))) {
            int crown = bottom - size;
            g.fill(right - 4, crown - 4, right + 5, crown + 1, MapPalette.PAPER_SUNK);
            g.fill(right - 3, crown - 1, right + 4, crown, MapPalette.SELECTED);
            for (int dx = -3; dx <= 3; dx += 3)
                g.fill(right + dx, crown - (dx == 0 ? 3 : 2), right + dx + 1, crown - 1, MapPalette.SELECTED);
        }
    }
}
