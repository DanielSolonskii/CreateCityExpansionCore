package com.example.examplemod.network;

import java.util.UUID;

public record CityRelationSnapshot(UUID cityId, String cityName, Status status, boolean territoryAccess,
                                   boolean incomingTerritoryAccess, boolean stateAccess, boolean incomingStateAccess) {
    public CityRelationSnapshot(UUID id, String name, Status status, boolean outgoing, boolean incoming) {
        this(id, name, status, outgoing, incoming, false, false);
    }
    public CityRelationSnapshot(UUID cityId,String cityName,Status status){this(cityId,cityName,status,false,false);}
    public enum Status { NONE, TRUSTED, TRUSTS_US, PARTNER }
}
