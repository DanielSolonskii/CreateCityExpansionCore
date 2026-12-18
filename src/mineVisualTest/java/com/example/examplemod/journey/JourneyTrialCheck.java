package com.example.examplemod.journey;

import com.example.examplemod.client.journey.JourneyTrial;
import com.example.examplemod.client.journey.JourneyGuide;
import com.example.examplemod.client.journey.NewcomerTour;
import com.example.examplemod.journey.JourneyModel.Marker;
import com.example.examplemod.journey.JourneyModel.ObjectiveKind;
import com.example.examplemod.journey.JourneyModel.Point;
import java.util.List;

final class JourneyTrialCheck {
    private static final String WORLD = "minecraft:overworld";

    static void run() {
        Point welcome = new Point(WORLD, 12, 64, 20);
        Point pylon = new Point(WORLD, 30, 64, 20);
        Point pickup = new Point(WORLD, 44, 64, 20);
        var draft = new JourneyRouteDraft("First steps", new Point(WORLD, 0, 64, 20), List.of(
                new JourneyRouteDraft.Step("Walk", "", ObjectiveKind.VISIT, welcome, 3, "", 1, List.of(), 0),
                new JourneyRouteDraft.Step("Open", "", ObjectiveKind.OPEN_PYLON, pylon, 4, "", 1, List.of(), 1),
                new JourneyRouteDraft.Step("Collect", "", ObjectiveKind.ITEM, pickup, 3, "minecraft:iron_ingot", 2, List.of(), 4)));

        var trial = new JourneyTrial(JourneyRouteDraft.parse(draft.write()), 0);
        require(!trial.interact(pylon) && trial.index() == 0, "later action cannot skip the first step");
        require(!trial.visit("minecraft:the_nether", 12.5, 64, 20.5), "same coordinates in a different dimension do not count");
        require(!trial.visit(WORLD, 12.5, 69, 20.5), "different floor does not count");
        require(trial.visit(WORLD, 12.5, 64, 20.5) && trial.index() == 1, "walking into the first goal advances the draft");
        require(!trial.visit(WORLD, 30.5, 64, 20.5), "visiting the pylon does not simulate opening it");
        require(!trial.interact(new Point(WORLD, 29, 64, 20)), "a neighboring block is not the bound target");
        require(trial.interact(pylon) && trial.index() == 2, "the exact target advances the interaction step");
        require(!trial.simulateItem(WORLD, 30.5, 64, 20.5), "the item preview requires reaching its destination");
        require(trial.simulateItem(WORLD, 44.5, 64, 20.5) && trial.current() == null, "the entire draft completes");
        require(!trial.simulateItem(WORLD, 44.5, 64, 20.5), "completion cannot be repeated");
        var repeat = new JourneyTrial(draft, 1);
        require(repeat.index() == 1 && repeat.current().point().equals(pylon), "a second test can begin at a selected step");
        require(trial.current() == null && draft.steps().size() == 3, "a new test does not mutate the old run or the draft");
        var tour = NewcomerTour.template(key -> key);
        require(tour.autoStart() && tour.steps().size() == 5, "guided template is ready to place");
        require(tour.steps().stream().allMatch(s -> s.point() == null && !s.description().isBlank()),
                "template supplies real hints and leaves coordinates to the author");
        require(tour.steps().get(1).type() == ObjectiveKind.OPEN_PYLON, "second stop teaches a block action");
        var reloaded = JourneyRouteDraft.parse(tour.write());
        require(reloaded.equals(tour), "unplaced template survives a draft round trip");
        try {
            reloaded.validate();
            throw new AssertionError("an unplaced tour must not publish");
        } catch (JourneyRouteDraft.Failure failure) {
            require(failure.step() == 1 && failure.code().equals("location"), "first missing stop is actionable");
        }

        Point corner = new Point(WORLD, 0, 64, 10);
        Point gate = new Point(WORLD, -16, 64, 10);
        var path = List.of(corner, gate);
        var cue = JourneyGuide.cue(path, WORLD, .5, 64, .5, 0);
        require(cue.meters() == 10 && cue.bearing() == 0 && cue.intermediate(),
                "distance and bearing both use the upcoming corner");
        require(cue.turn() == JourneyGuide.Turn.RIGHT, "right turn when facing south");
        require(JourneyGuide.cue(List.of(corner, welcome), WORLD, .5, 64, .5, 0).turn() == JourneyGuide.Turn.LEFT,
                "left turn when facing south");
        require(JourneyGuide.classify(JourneyGuide.cue(path, WORLD, .5, 64, .5, 540).bearing()) == JourneyGuide.Turn.BACK,
                "yaw wraps and a goal behind the player is explicit");
        require(JourneyGuide.cue(path, "minecraft:the_nether", .5, 64, .5, 0) == null,
                "other dimensions have no imaginary compass bearing");
        var sign = new Marker("guide", gate);
        sign.route.add(corner);
        require(JourneyGuide.advance(sign, 0, WORLD, .5, 64, .5) == 0, "approach the authored corner first");
        require(JourneyGuide.advance(sign, 0, WORLD, .5, 64, 9.5) == 1, "arrival at a turn advances guidance");
        require(JourneyGuide.advance(sign, 0, WORLD, -8, 64, 10) == 1, "rejoin mid-leg without backtracking");
        require(JourneyGuide.advance(sign, 0, WORLD, -8, 68, 10) == 0, "do not rejoin from another floor");
        require(JourneyGuide.advance(sign, 0, "minecraft:the_nether", .5, 64, 10.5) == 0, "dimension-safe turns");
        require(JourneyGuide.advance(sign, 1, WORLD, .5, 64, .5) == 1, "moving away does not undo a corner");
        require(JourneyGuide.advance(sign, 0, WORLD, -8, 64, 4) == 0, "stay on the route between parallel streets");
        require(JourneyGuide.cue(List.of(gate), WORLD, -15.5, 58, 10.5, 0).elevation() == 6,
                "show vertical separation when directly under the destination");
        System.out.println("PASS: 30 draft walkthrough, template and guidance checks");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
