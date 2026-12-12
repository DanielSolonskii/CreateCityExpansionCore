package com.example.examplemod.client;

import com.example.examplemod.client.screen.PassengerTrainRouteScreen;
import com.example.examplemod.passenger.PassengerRouteNetwork;
import java.util.List;
import net.minecraft.network.Connection;
import net.neoforged.neoforge.network.PacketDistributor;

public final class PassengerRouteClient {
    private static List<PassengerTrainRouteScreen.Stop> stops(List<PassengerRouteNetwork.Platform> values) {
        return values.stream().map(p -> new PassengerTrainRouteScreen.Stop(p.id(),p.name())).toList();
    }
    public static void open(Connection connection, PassengerRouteNetwork.View view) {
        if (!CityPublicDirectory.currentConnection(connection)) return;
        PassengerTrainRouteScreen.open(view.session(),view.trainName(),view.name(),view.dwell(),stops(view.stops()),
                stops(view.choices()),view.active(),s -> PacketDistributor.sendToServer(new PassengerRouteNetwork.Submit(
                        view.session(),s.nonce(),s.name(),s.seconds(),s.stops(),s.start(),s.remove())));
    }
    public static void reply(Connection connection, PassengerRouteNetwork.Result reply) {
        if (CityPublicDirectory.currentConnection(connection))
            PassengerTrainRouteScreen.reply(reply.session(),reply.nonce(),reply.status());
    }
    public static void options(Connection connection,PassengerRouteNetwork.Options options) {
        if (CityPublicDirectory.currentConnection(connection))
            PassengerTrainRouteScreen.options(options.session(),stops(options.lines()),
                    (nonce,id)->PacketDistributor.sendToServer(new PassengerRouteNetwork.Join(options.session(),nonce,id)));
    }
    private PassengerRouteClient() {}
}
