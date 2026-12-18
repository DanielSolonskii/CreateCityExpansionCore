package com.example.examplemod.client.screen;

import com.example.examplemod.social.ChatReactions;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class ChatEmojiCheck {
    private static void require(boolean valid, String reason) {
        if (!valid) throw new AssertionError(reason);
    }

    public static void run() {
        String root = "/assets/createcityexpansioncore/";
        try (var json = ChatEmojiCheck.class.getResourceAsStream(root+"font/chat_emoji.json");
             var png = ChatEmojiCheck.class.getResourceAsStream(root+"textures/font/chat_emoji.png")) {
            var font = JsonParser.parseReader(new InputStreamReader(json, StandardCharsets.UTF_8));
            var rows = font.getAsJsonObject().getAsJsonArray("providers").get(0).getAsJsonObject().getAsJsonArray("chars");
            var bitmap = ImageIO.read(png);
            require(rows.size() == 3 && bitmap.getHeight()==48 && bitmap.getWidth()==128, "24 emoji tiles");
            StringBuilder sheet = new StringBuilder();
            for (var row : rows) {
                String text = row.getAsString();
                require(text.codePointCount(0, text.length())==8, "eight emoji per row");
                sheet.append(text);
            }
            require(sheet.toString().startsWith(String.join("",ChatReactions.QUICK)), "reaction order");
            require(sheet.codePoints().distinct().count()==24 && sheet.codePoints().allMatch(ChatEmoji::hasGlyph),
                    "all picker symbols have bitmap glyphs");
        } catch (Exception error) {
            throw new AssertionError("emoji assets unavailable", error);
        }
        require(ChatEmoji.largeIcons("🔥❤️😂").equals(List.of("🔥","❤","😂")), "emoji-only presentation");
        require(ChatEmoji.largeIcons("🔥🔥🔥🔥").isEmpty() && ChatEmoji.largeIcons("Hi ❤").isEmpty(), "mixed text wraps normally");
        require(ChatEmoji.formatted("Привет 🔥! ❤").getString().equals("Привет 🔥! ❤"), "styled text preserves Unicode");
        for (int w : new int[]{240, 420, 700, 960}) {
            var social = SocialLayout.calculate(w, 260).messages();
            var alliance = AllianceLayout.calculate(w, 260).chat();
            var chat = new SocialLayout.Rect(alliance.x(), alliance.y(), alliance.width(), alliance.height());
            for (var body : List.of(social,chat)) {
                for (int x : new int[]{body.x(),body.right()-1}) {
                    for (int y : new int[]{body.y(),body.y()+32,body.bottom()-1}) {
                        var popup = ChatEmoji.reactionBounds(body,x,y);
                        require(body.contains(popup.x(),popup.y()) && body.contains(popup.right()-1,popup.bottom()-1)
                                && !popup.contains(x,y), "reaction strip fits and leaves the second click free");
                    }
                }
            }
        }
        var maximum = ChatReactions.QUICK.stream().map(icon -> new ChatReactions.Chip(icon,512,false)).toList();
        require(ChatEmoji.chipWidth(maximum)+12 <= AllianceLayout.calculate(320,180).chat().width()-36,
                "reaction counters fit compact chat");
    }
}
