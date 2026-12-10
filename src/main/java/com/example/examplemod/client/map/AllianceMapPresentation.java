package com.example.examplemod.client.map;
import com.example.examplemod.client.AllianceClient;
import net.minecraft.client.gui.GuiGraphics;
import java.util.UUID;
/** Badges and focus frames only: an alliance never implies ownership of connecting land. */
public final class AllianceMapPresentation {
    private static final int BADGE=6;
    private AllianceMapPresentation(){}
    public static void marker(GuiGraphics g,int x,int y,int radius,UUID city) {
        var alliance=AllianceClient.forCity(city);
        if(alliance==null)return;
        int color=0xFF000000|alliance.getInt("Color");
        int right=x+radius, top=y-radius;
        g.fill(right-BADGE,top,right,top+BADGE,0xFF152024);
        g.renderOutline(right-BADGE+1,top+1,BADGE-2,BADGE-2,color);
        if(AllianceClient.focusedCities.contains(city)) {
            g.renderOutline(x-radius-1,top-1,2*radius+2,2*radius+2,0xFF152024);
            g.renderOutline(x-radius,top,2*radius,2*radius,color);
        }
    }
}
