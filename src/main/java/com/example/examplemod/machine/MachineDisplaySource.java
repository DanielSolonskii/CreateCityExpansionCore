package com.example.examplemod.machine;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import java.util.List;
import java.util.Locale;

/** Future structures publish the same instruments without their own menus or tooltip renderers. */
public interface MachineDisplaySource extends IHaveGoggleInformation {
    enum Role implements StringRepresentable {
        CONTROLLER, ENERGY, OUTPUT;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }
    MachineTelemetry telemetry();
    Role displayRole();

    @Override
    default boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
        var t = telemetry();
        var screen=this instanceof MachineDisplayBlockEntity display?display:null;
        Object owner=screen==null?this:screen.boundController();
        var farm=owner instanceof com.example.examplemod.livestock.FishFarm f?f:null;
        var lab=owner instanceof com.example.examplemod.agro.Lab l?l:null;
        boolean input=displayRole()==Role.OUTPUT && (lab!=null || farm!=null && screen!=null && farm.inputScreen(screen.getBlockPos()));
        String prefix="gui.createcityexpansioncore.machine.";
        GoggleTooltip.add(tooltip, Component.translatable(prefix+(input?"input":displayRole().getSerializedName())).withStyle(ChatFormatting.GOLD),0);
        if (displayRole() == Role.CONTROLLER || !t.assembled()) {
            if(t.tier()>0)detail(tooltip,Component.translatable(prefix+"tier",t.tier()));
            if(!t.message().isBlank())detail(tooltip,Component.literal(t.message()));
            else detail(tooltip,stateLabel(t));
            if(farm!=null && t.assembled() && farm.awaitingPair())
                detail(tooltip,Component.translatable(prefix+"intake."+farm.intakeHint()));
            return true;
        }
        var production=t.production();
        if(farm!=null){
            detail(tooltip,Component.translatable(prefix+"population",farm.population(),farm.populationLimit()));
            if(farm.awaitingPair())detail(tooltip,Component.translatable(prefix+"intake."+farm.intakeHint()));
        }
        if (displayRole() == Role.ENERGY) {
            var p = t.power();
            detail(tooltip, Component.translatable("gui.createcityexpansioncore.machine.voltage", number(p.voltage()), number(p.minVoltage()), number(p.maxVoltage())));
            detail(tooltip, Component.translatable("gui.createcityexpansioncore.machine.current", number(p.current()), number(p.minCurrent()), number(p.maxCurrent())));
            detail(tooltip, Component.translatable("gui.createcityexpansioncore.machine.power", number(p.watts()/1000), number(p.nominalWatts()/1000)));
            detail(tooltip, Component.translatable("gui.createcityexpansioncore.machine.safe_power", number(p.minWatts()/1000), number(p.maxWatts()/1000)));
        } else if(input){
            int count=lab!=null?lab.supplies().limestone()+lab.supplies().compost():farm.feedCount();
            detail(tooltip,Component.translatable(prefix+"stored",count,com.example.examplemod.mine.GatewayInventory.CAPACITY));
            if(lab!=null)detail(tooltip,Component.translatable(prefix+"fluid",production.stored(),production.capacity()));
        } else if(t.state().toLowerCase(Locale.ROOT).startsWith("ward_")){
            detail(tooltip,Component.translatable(prefix+"remaining_minutes",production.stored()));
        } else {
            if(production.perMinute()>0)detail(tooltip,Component.translatable(prefix+"rate",number(production.perMinute())));
            if(!production.continuous() && production.cycleSeconds()>0)
                detail(tooltip,Component.translatable(prefix+"cycle",number(production.cycleSeconds()),number(production.progress()*100)));
            if(production.capacity()>0)
                detail(tooltip,Component.translatable(prefix+"stored",production.stored(),production.capacity()));
        }
        if((farm!=null || lab!=null) && !t.state().equals("RUNNING") && !t.message().isBlank())
            detail(tooltip,Component.literal(t.message()));
        else detail(tooltip,stateLabel(t));
        return true;
    }

    static net.minecraft.network.chat.MutableComponent stateLabel(MachineTelemetry t){
        String key="gui.createcityexpansioncore.machine.state."+t.state().toLowerCase(Locale.ROOT);
        return Component.translatableWithFallback(key,t.message().isBlank()?t.state().replace('_',' '):t.message());
    }

    private static void detail(List<Component> tooltip, net.minecraft.network.chat.MutableComponent line) {
        GoggleTooltip.add(tooltip, line.withStyle(ChatFormatting.GRAY), 1);
    }
    private static String number(double value) { return String.format(Locale.ROOT, "%.1f", value); }
}
