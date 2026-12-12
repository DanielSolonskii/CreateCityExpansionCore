package com.example.examplemod.sawmill;

/** A powered dome refreshes its lamps each tick. Losing the controller releases them automatically. */
public interface DomeLampSupply {
    void ccec$supplyUntil(long tick);
}
