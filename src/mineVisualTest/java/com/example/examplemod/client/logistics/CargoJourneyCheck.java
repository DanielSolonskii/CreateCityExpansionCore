package com.example.examplemod.client.logistics;

/** The Help shortcut must first explain the object the player is looking at. */
public final class CargoJourneyCheck {
    public static void main(String[] args) {
        expect(CargoJourney.section(4, "") == CargoJourney.details("point"));
        expect(CargoJourney.section(5, "COUNTER") == CargoJourney.details("warehouse"));
        expect(CargoJourney.section(5, "PUBLISH") == CargoJourney.details("offer"));
        expect(CargoJourney.section(6, "") == 0 && CargoJourney.section(6, "OFFERS") == 3);
        expect(CargoJourney.section(7, "") == CargoJourney.details("shipment"));
        expect(CargoJourney.section(10, "") == CargoJourney.details("fleet"));
        expect(CargoJourney.section(13, "") == CargoJourney.details("trade_contract"));
        expect(CargoJourney.check("finished").isBlank());
        expect(CargoJourney.check("future_status").isBlank());
        expect(CargoJourney.check("stock").equals("stock"));
        expect(CargoJourney.check("await_box").equals("pack"));
        expect(CargoJourney.check("intake").equals("receive"));
        expect(CargoJourney.check("dispatch").equals("train"));
        expect(CargoJourney.check("route").equals("link"));
        expect(CargoJourney.check("transfer_uncertain").equals("admin"));
        expect(CargoJourney.check("interrupted").equals("admin"));
        System.out.println("PASS: 16 cargo guide links, diagnostics and unknown-state checks");
    }

    private static void expect(boolean value) {
        if (!value) throw new AssertionError("Wrong chapter or advice");
    }
}
