package com.example.examplemod.client.logistics;

/** Read-only hints. Never authorize operations using a client-side stage or translated label. */
final class CargoJourney {
    private CargoJourney() {}

    static int section(int section, String intent) {
        return switch (section) {
            case 4 -> 2;
            case 5 -> 3;
            case 6 -> "OFFERS".equals(intent) ? 3 : 0;
            case 7 -> 1;
            case 2, 3, 8, 10, 11 -> 4;
            case 13, 14 -> 5;
            default -> 0;
        };
    }

    static int details(String kind) {
        return switch (kind) {
            case "shipment", "order_review" -> 1;
            case "point", "station" -> 2;
            case "warehouse", "offer" -> 3;
            case "fleet", "train", "road", "line" -> 4;
            case "trade_contract" -> 5;
            default -> 0;
        };
    }

    static String check(String reason) {
        return switch (reason) {
            case "preparing" -> "prepare";
            case "stock", "source_unavailable", "rejected" -> "stock";
            case "await_box" -> "pack";
            case "train", "dispatch" -> "train";
            case "point", "route" -> "link";
            case "intake" -> "receive";
            case "denied", "ownership" -> "permissions";
            case "in_transit" -> "train_moving";
            case "cancelling" -> "cancel";
            case "parcel", "interrupted", "partial_unaccounted", "transfer_uncertain",
                    "order_missing", "receipts_unavailable", "checkpoint_failed", "payout_backup",
                    "legacy_receiver", "reconcile" -> "admin";
            default -> "";
        };
    }
}
