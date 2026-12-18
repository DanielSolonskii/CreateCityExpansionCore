package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityPlot;
import com.example.examplemod.city.CityPublicProfile;
import com.example.examplemod.city.EstatePublicProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class EstateAtlasCheck {
    public static void main(String[] args) {
        int layouts=0;
        int frontChecks=0;
        for (int w : new int[]{320,360,426,560,640,854,1280}) {
            for (int h : new int[]{180,209,210,239,240,249,250,360,720}) {
                var front=StateLandLayout.front(w,h);
                var canvas=StateLandLayout.at(w,h,true).map();
                if (front.aim().overlaps(front.center()) || front.aim().overlaps(front.hint())
                        || front.hint().height()<30 || front.aim().width()<109 || front.center().right()>=w
                        || canvas.overlaps(front.publicControl()) || front.aim().bottom()>=h
                        || front.center().overlaps(front.hint()) || front.publicControl().bottom()>=30)
                    throw new AssertionError("War front panel overlap at "+w+"x"+h);
                frontChecks++;
                for (boolean editor : new boolean[]{true,false}) {
                    var layout=StateLandLayout.at(w,h,editor);
                    if (layout.list().height()<19 || layout.map().width()<150 || layout.list().width()<140
                            || layout.list().overlaps(layout.map()) || layout.list().bottom()>=layout.actionsTop()
                            || layout.apply().right()>=w || layout.apply().bottom()>=h
                            || layout.apply().y()-layout.actionsTop()<(editor ? 76 : 32))
                        throw new AssertionError("State atlas overlap at "+w+"x"+h);
                    layouts++;
                }
            }
            for (int h : new int[]{58,84,147,148,280}) {
                var base=new WorldMapUiLayout.Rect(0,0,WorldMapUiLayout.contextPanelWidth(w),h);
                var buttons=StateLandLayout.entries(base);
                if (buttons.estates().overlaps(buttons.borders()) || buttons.borders().right()>base.width()
                        || buttons.borders().bottom()>=buttons.reserved() || h-buttons.reserved()<32)
                    throw new AssertionError("City sidebar overlaps state controls");
                layouts++;
            }
        }
        System.out.println("PASS: "+layouts+" state border editor and city atlas layouts");
        System.out.println("PASS: "+frontChecks+" war front inspector layouts");
        var here = Level.OVERWORLD.location();
        var other = Level.NETHER.location();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var anchor = new BlockPos(-1, 60, -49);
        var cell = CityPlot.at(here, anchor);
        var port = new EstatePublicProfile(UUID.randomUUID(), first, "Порт", here, anchor, 2,
                Set.of(cell, cell.offset(-1, 0), cell.offset(0, -1)));
        var foreign = new EstatePublicProfile(UUID.randomUUID(), second, "Порт", here, anchor.east(500), 1,
                Set.of(cell.offset(10, 0)));
        var local = new CityPublicProfile(first, "Бор", here, BlockPos.ZERO, 0, 4, 17, true, false,
                0, null, List.of(port));
        var remote = new CityPublicProfile(second, "Берег", other, BlockPos.ZERO, 0, 1, 5, false, false,
                0, null, List.of(foreign));
        var owners = List.of(remote, local);
        var mine = EstateAtlas.catalog(owners, owners, here, EstateAtlas.Scope.MINE, null);
        if (mine.size() != 2 || mine.getFirst().estate() != null || mine.getLast().estate() != port ||
                mine.stream().mapToInt(EstateAtlas.Row::plots).sum() != 20)
            throw new AssertionError("Own core and remote parcels count once for a non-admin resident");
        var all = EstateAtlas.catalog(owners, owners, here, EstateAtlas.Scope.ALL, null);
        if (all.size() != 2 || all.getFirst().estate() != port || all.getLast().estate() != foreign)
            throw new AssertionError("Public holdings are scoped by dimension independently of the pylon");
        var city = EstateAtlas.catalog(owners, owners, here, EstateAtlas.Scope.CITY, second);
        if (city.size() != 1 || city.getFirst().estate() != foreign)
            throw new AssertionError("Duplicate estate names do not affect city selection");
        if (!EstateAtlas.catalog(owners, owners, other, EstateAtlas.Scope.MINE, null).isEmpty()
                || !EstateAtlas.catalog(List.of(local), owners, here, EstateAtlas.Scope.CITY, second).isEmpty())
            throw new AssertionError("No stale foreign holdings after changing dimension or deleting a holding");
        System.out.println("PASS: public, own and city estate filters, duplicate names and separate dimensions");
    }
}
