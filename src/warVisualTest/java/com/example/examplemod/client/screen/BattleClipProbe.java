package com.example.examplemod.client.screen;

import com.example.examplemod.city.WarView;
import com.example.examplemod.client.WarClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/** Read real rendered frames only. Preserve timing even if the renderer misses a sample. */
final class BattleClipProbe implements AutoCloseable {
    private static final int FPS=20, DURATION=7500;
    private final Path folder;
    private WarView expected;
    private final List<String> times=new ArrayList<>(List.of("frame,elapsed_ms,server_ms"));
    private final List<CompletableFuture<Void>> writes=new ArrayList<>();
    private final ExecutorService writer=new ThreadPoolExecutor(2,2,0L,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(4),Thread.ofPlatform().daemon().name("war-qa-png-",0).factory(),
            new ThreadPoolExecutor.CallerRunsPolicy());
    private long start=-1,firstServer,lastServer;
    private int next;
    private Throwable failure;
    private boolean complete;

    BattleClipProbe(Path root,WarView expected) throws IOException {
        this.folder=Files.createDirectories(root.resolve("clip"));
        this.expected=expected;
    }

    /** A local fixture plays the last second of an interrupted hold, then changes control. */
    WarView advance() {
        if (start<0) return expected;
        long now=WarClient.now();
        var battle=expected.mine();
        if (battle.target()!=null) {
            if (battle.defenders()>0 && Util.getMillis()-start>=3850)
                expected=PoliticsMapProbe.resumed(expected,now);
            else if (battle.defenders()==0 && now-expected.updated()>1000)
                expected=PoliticsMapProbe.captured(expected,now);
        }
        return expected;
    }

    void frame() {
        if (complete || failure!=null) return;
        try {
            var mc=Minecraft.getInstance();
            long clock=Util.getMillis();
            if (start<0) start=clock;
            long elapsed=clock-start;
            // Tolerate slightly early frames on a variable-refresh client.
            int slot=(int)((elapsed+12)*FPS/1000L);
            if (slot<next && elapsed<DURATION) return;
            if (!(mc.screen instanceof PolishedWorldMapScreen) || mc.getOverlay()!=null
                    || WarClient.view()!=expected || expected.mine()==null
                    || elapsed<3650 && (expected.mine().target()==null || expected.mine().defenders()==0))
                throw new AssertionError("Battle fixture lost during recording");
            int index=writes.size();
            long server=WarClient.now();
            if (index==0) firstServer=server;
            if (index>0 && server<=lastServer) throw new AssertionError("Battle clock is not advancing");
            lastServer=server;
            var image=Screenshot.takeScreenshot(mc.getMainRenderTarget());
            Path file=folder.resolve(String.format(Locale.ROOT,"frame-%04d.png",index));
            writes.add(CompletableFuture.runAsync(()->{
                try (image) { image.writeToFile(file); }
                catch (IOException e) { throw new UncheckedIOException(e); }
            },writer));
            times.add(index+","+elapsed+","+server);
            next=slot+1;
            complete=elapsed>=DURATION;
        } catch (Throwable problem) {
            failure=problem;
        }
    }

    boolean finished() throws IOException {
        if (failure!=null) throw new AssertionError("Battle recording failed",failure);
        if (!complete || writes.stream().anyMatch(f->!f.isDone())) return false;
        for (var write:writes) write.join();
        if (lastServer-firstServer<DURATION-20) throw new AssertionError("Battle clock stalled");
        if (expected.mine().target()!=null || !"CAPTURE".equals(expected.mine().log().getFirst().kind()))
            throw new AssertionError("Missing change in control");
        Files.write(folder.resolve("times.csv"),times);
        return true;
    }

    int count() { return writes.size(); }

    @Override public void close() { writer.shutdown(); }
}
