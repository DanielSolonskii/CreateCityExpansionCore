package com.example.examplemod.cargo;

import java.util.function.BooleanSupplier;

/** A pre-transfer refusal belongs only to the synchronous insertion that observed it. */
public final class CargoInsertAttempt {
    private static final ThreadLocal<CargoInsertAttempt> CURRENT = new ThreadLocal<>();
    private boolean refused;

    public static boolean refusedBeforeTransfer(BooleanSupplier unpack) {
        var previous = CURRENT.get();
        var attempt = new CargoInsertAttempt();
        CURRENT.set(attempt);
        try {
            unpack.getAsBoolean();
            return attempt.refused;
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    static void checkpointRefused() {
        var attempt = CURRENT.get();
        if (attempt != null) attempt.refused = true;
    }
}
