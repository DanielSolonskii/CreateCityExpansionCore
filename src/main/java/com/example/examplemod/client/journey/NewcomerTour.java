package com.example.examplemod.client.journey;

import com.example.examplemod.journey.JourneyModel.ObjectiveKind;
import com.example.examplemod.journey.JourneyRouteDraft;
import java.util.List;
import java.util.function.Function;

/** Suggested stops only. The operator binds every destination to the actual city before publishing. */
public final class NewcomerTour {
    private NewcomerTour() {}

    public static JourneyRouteDraft template(Function<String, String> translate) {
        return new JourneyRouteDraft(translate.apply("template.title"), null, List.of(
                stop(translate, 1, ObjectiveKind.VISIT, 0),
                stop(translate, 2, ObjectiveKind.OPEN_PYLON, 3),
                stop(translate, 3, ObjectiveKind.VISIT, 5),
                stop(translate, 4, ObjectiveKind.VISIT, 4),
                stop(translate, 5, ObjectiveKind.VISIT, 6)), true);
    }

    private static JourneyRouteDraft.Step stop(Function<String, String> translate, int number,
                                                ObjectiveKind action, int icon) {
        String key = "template." + number;
        return new JourneyRouteDraft.Step(translate.apply(key + ".title"), translate.apply(key + ".hint"),
                action, null, 4, "", 1, List.of(), icon);
    }
}
