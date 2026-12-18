package com.example.examplemod.client.wardrobe;

import com.example.examplemod.wardrobe.WardrobeStyle;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

public final class StyleAssetCheck {
    private static final String PATH = "/assets/createcityexpansioncore/";

    public static void run() throws Exception {
        try (var reader = open("wardrobe/styles.json")) {
            if (StyleLayer.read(reader).size() != 159) throw new AssertionError("Missing geometry");
        }
        for (String locale : new String[]{"ru_ru", "en_us"}) {
            try (var reader = open("lang/" + locale + ".json")) {
                var lang = JsonParser.parseReader(reader).getAsJsonObject();
                for (var item : WardrobeStyle.CATALOG) {
                    if (!lang.has("gui.createcityexpansioncore.wardrobe.style." + item.key()))
                        throw new AssertionError(locale + " " + item.key());
                }
            }
        }
        try (var input = StyleAssetCheck.class.getResourceAsStream(PATH + "textures/gui/wardrobe/styles.png")) {
            var atlas = ImageIO.read(input);
            for (int i = 0; i < WardrobeStyle.CATALOG.size(); i++) {
                int[] cell = atlas.getRGB(i%16*64, i/16*64, 64, 64, null, 0, 64);
                if (java.util.Arrays.stream(cell).noneMatch(c -> c >>> 24 != 0))
                    throw new AssertionError("Missing icon " + i);
            }
        }
    }

    private static InputStreamReader open(String path) {
        return new InputStreamReader(StyleAssetCheck.class.getResourceAsStream(PATH + path), StandardCharsets.UTF_8);
    }
}
