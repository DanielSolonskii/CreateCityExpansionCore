package com.example.examplemod.network;

import com.example.examplemod.CreateCityExpansionCore;
import com.example.examplemod.city.CityPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Запрос занять участок 50×50, отправленный с карты City Pylon.
 *
 * <p><b>Это запрос, а не команда.</b> Клиент не присылает город и не
 * присылает результат: только позицию пилона, у которой он стоит,
 * измерение и координаты участка. Сервер сам находит город по пилону,
 * проверяет права, занятость и смежность, и отвечает результатом.
 * Модифицированный клиент не может ни занять чужой участок, ни
 * расширить территорию не через тот город, рядом с которым стоит.
 *
 * <p>Измерение передаётся явно, потому что карта показывает города
 * своего измерения, а пилон мог быть перенесён в другое измерение
 * раньше, чем игрок открыл это меню.
 */
public record ClaimCityPlotPayload(BlockPos pylonPos, ResourceLocation dimension,
        java.util.List<Long> plots,int owned,long price,boolean release) implements CustomPacketPayload {
    public ClaimCityPlotPayload { plots=java.util.List.copyOf(plots); }
    public static final Type<ClaimCityPlotPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            CreateCityExpansionCore.MODID,"purchase_city_plots"));
    public static final StreamCodec<RegistryFriendlyByteBuf,ClaimCityPlotPayload> STREAM_CODEC=StreamCodec.of((buf,p)->{
        BlockPos.STREAM_CODEC.encode(buf,p.pylonPos);
        ResourceLocation.STREAM_CODEC.encode(buf,p.dimension);
        buf.writeCollection(p.plots,(out,plot)->out.writeLong(plot));
        buf.writeVarInt(p.owned);buf.writeVarLong(p.price);buf.writeBoolean(p.release);
    },buf-> new ClaimCityPlotPayload(BlockPos.STREAM_CODEC.decode(buf),ResourceLocation.STREAM_CODEC.decode(buf),
            buf.readCollection(net.minecraft.network.FriendlyByteBuf.limitValue(java.util.ArrayList::new,100),
                    in->in.readLong()),buf.readVarInt(),buf.readVarLong(),buf.readBoolean()));
    public java.util.List<CityPlot> cityPlots() {
        return plots.stream().map(p->new CityPlot(dimension,(int)(p>>32),p.intValue())).toList();
    }
    @Override public Type<ClaimCityPlotPayload> type(){return TYPE;}
}
