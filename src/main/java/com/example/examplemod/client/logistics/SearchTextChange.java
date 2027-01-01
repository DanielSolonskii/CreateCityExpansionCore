package com.example.examplemod.client.logistics;

import java.util.function.Consumer;

/** EditBox also calls its responder when restoring or moving the caret. */
final class SearchTextChange implements Consumer<String> {
    private String previous;
    private final Consumer<String> onChange;

    SearchTextChange(String initial, Consumer<String> onChange) {
        previous = initial;
        this.onChange = onChange;
    }

    @Override public void accept(String text) {
        if (previous.equals(text)) return;
        previous = text;
        onChange.accept(text);
    }
}
