package com.example.examplemod.client.screen;

import com.example.examplemod.city.CityGazette;
import com.example.examplemod.network.NewsNetwork.Issue;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

public final class ReleaseNewsCheck {
    public static void main(String[] args) throws Exception {
        var article = new CityGazette.Article(7,new CityGazette.Story(CityGazette.Kind.NEWCOMER,"Alex","",123),null);
        var fresh = new Issue(6,List.of(article));
        if (!ReleaseNewsClient.shouldOpen(fresh,false,false) || ReleaseNewsClient.shouldOpen(fresh,true,false)
                || ReleaseNewsClient.shouldOpen(fresh,false,true)
                || ReleaseNewsClient.shouldOpen(new Issue(7,List.of(article)),false,false)
                || ReleaseNewsClient.shouldOpen(new Issue(0,List.of()),false,false))
            throw new AssertionError("Show community news only on login with unread items");
        var bundled = ReleaseNews.load();
        var draft = new ReleaseNews("", bundled.title(), bundled.sections());
        var first = new ReleaseNews("first", bundled.title(), bundled.sections());
        var next = new ReleaseNews("next", bundled.title(), bundled.sections());
        var root = Files.createTempDirectory("ccec-news");
        var player = UUID.randomUUID();
        try {
            if (draft.unread(root, player, false)) throw new AssertionError("Draft displayed");
            if (first.unread(root, player, true)) throw new AssertionError("Singleplayer popup");
            if (!first.unread(root, player, false)) throw new AssertionError("First login");
            first.acknowledge(root, player);
            var edited = new ReleaseNews("first", new ReleaseNews.Text("Правка", "Edit"), bundled.sections());
            if (edited.unread(root, player, false)) throw new AssertionError("Repeated issue after a text edit");
            if (!first.unread(root, UUID.randomUUID(), false)) throw new AssertionError("Shared receipt");
            if (!next.unread(root, player, false)) throw new AssertionError("New issue suppressed");
            next.acknowledge(root, player);
            if (first.unread(root, player, false)) throw new AssertionError("Repeated issue after rollback");
            try {
                new ReleaseNews("../outside", bundled.title(), bundled.sections());
                throw new AssertionError("Invalid id accepted");
            } catch (IllegalArgumentException expected) {}
        } finally {
            var folder = root.resolve("config/ccec-news");
            Files.deleteIfExists(folder.resolve(player + "-first.seen"));
            Files.deleteIfExists(folder.resolve(player + "-next.seen"));
            Files.deleteIfExists(folder);
            Files.deleteIfExists(root.resolve("config"));
            Files.delete(root);
        }
        System.out.println("PASS: release news, opt-in and per-player receipts");
    }
}
