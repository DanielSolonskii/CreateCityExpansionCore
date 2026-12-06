package com.example.examplemod.client.cutscene;

import com.example.examplemod.cutscene.CutsceneNetwork;
import com.example.examplemod.cutscene.CutsceneNetwork.CatalogEntry;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

public final class CutsceneCatalogClient {
    public interface Host {
        CutsceneCatalogClient cutsceneCatalog();
    }

    private static int sequence;
    private final boolean admin;
    private final Runnable rebuild;
    private List<CatalogEntry> entries = List.of();
    private int rows;
    private int page;
    private int pages;
    private int expected;
    private long deadline;
    private boolean replay;
    private String status = "";

    public CutsceneCatalogClient(boolean admin, Runnable rebuild) {
        this.admin = admin;
        this.rebuild = rebuild;
    }

    public static Component text(String key, Object... args) {
        return Component.translatable("gui.createcityexpansioncore.cutscene.catalog." + key, args);
    }

    public static boolean supported() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(CutsceneNetwork.CatalogRequest.TYPE);
    }

    public void resize(int availableRows) {
        int next = Math.clamp(availableRows, 1, CutsceneNetwork.CATALOG_MAX_ROWS);
        if (next != rows) {
            rows = next;
            if (!busy() || !replay) sendCatalog(page, "", false);
        }
    }

    public void refresh() {
        if (canRequest()) {
            sendCatalog(page, "", false);
            rebuild.run();
        }
    }

    public void leave() {
        rows = 0;
        page = 0;
        pages = 0;
        entries = List.of();
        deadline = 0;
        status = "";
    }

    public void move(int delta) {
        int next = page + delta;
        if (canRequest() && next >= 0 && next < pages) {
            sendCatalog(next, "", false);
            rebuild.run();
        }
    }

    public void mark(CatalogEntry entry) {
        if (admin && canRequest()) {
            sendCatalog(page, entry.id(), !entry.ready());
            rebuild.run();
        }
    }

    public void play(CatalogEntry entry) {
        var connection = Minecraft.getInstance().getConnection();
        if (!admin && entry.ready() && canRequest() && connection.hasChannel(CutsceneNetwork.ReplayRequest.TYPE)) {
            begin(true);
            PacketDistributor.sendToServer(new CutsceneNetwork.ReplayRequest(expected, entry.id()));
            rebuild.run();
        }
    }

    private boolean canRequest() {
        return supported() && !busy();
    }

    private void sendCatalog(int next, String id, boolean ready) {
        if (!supported()) return;
        begin(false);
        PacketDistributor.sendToServer(new CutsceneNetwork.CatalogRequest(expected, admin, next, rows, id, ready));
    }

    private void begin(boolean playing) {
        expected = ++sequence;
        deadline = Util.getMillis() + 10_000;
        replay = playing;
        status = "loading";
    }

    void accept(CutsceneNetwork.CatalogResult result) {
        if (!busy() || replay || result.requestId() != expected) return;
        if (!"wait".equals(result.status())) {
            page = result.page();
            pages = result.pages();
            entries = result.entries();
        }
        complete(result.status());
    }

    boolean expectsReplay(int id) {
        return busy() && replay && expected == id;
    }

    void complete(String result) {
        deadline = 0;
        status = result;
        rebuild.run();
    }

    public void tick() {
        if (busy() && Util.getMillis() >= deadline) complete("timeout");
    }

    public boolean busy() {
        return deadline != 0;
    }

    public int page() {
        return page;
    }

    public int pages() {
        return pages;
    }

    public List<CatalogEntry> entries() {
        return entries;
    }

    public Component status() {
        if (!supported()) return text("unsupported");
        if (!status.isEmpty()) return text(status);
        if (entries.isEmpty()) return text(admin ? "empty_admin" : "empty");
        return Component.empty();
    }
}
