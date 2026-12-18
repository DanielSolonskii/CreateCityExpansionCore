package com.example.examplemod.client.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** UI clock starts when a slot becomes available. A burst cannot pin the first card forever. */
final class NotificationQueue<T> {
    static final int VISIBLE = 3, LIMIT = 12;
    static final long LIFE = 4800;
    record Card<T>(String key, T value, int count, long born, long shown, long pulse) {}
    private final List<Card<T>> cards = new ArrayList<>();

    boolean offer(String key, T value, long now) {
        if (key != null) {
            for (int i = 0; i < cards.size(); i++) {
                var old = cards.get(i);
                if (key.equals(old.key) && (old.shown < 0 || now - old.shown < LIFE - 250)) {
                    cards.set(i, new Card<>(key, value, old.count + 1, old.born, old.shown, now));
                    return false;
                }
            }
        }
        if (cards.size() == LIMIT) cards.remove(VISIBLE);
        cards.add(new Card<>(key, value, 1, now, -1, now));
        return true;
    }

    void advance(long now, Predicate<T> allowed) {
        cards.removeIf(c -> !allowed.test(c.value) || (c.shown < 0 ? now - c.born > 20000 : now - c.shown >= LIFE));
        for (int i = 0; i < size(); i++) {
            var c = cards.get(i);
            if (c.shown < 0) cards.set(i, new Card<>(c.key, c.value, c.count, c.born, now, now));
        }
    }

    int size() { return Math.min(VISIBLE, cards.size()); }
    Card<T> get(int index) { return cards.get(index); }
    void removeIf(Predicate<T> match) { cards.removeIf(c -> match.test(c.value)); }
    void clear() { cards.clear(); }
}
