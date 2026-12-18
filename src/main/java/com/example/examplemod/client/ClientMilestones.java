package com.example.examplemod.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.NVXGPUMemoryInfo;

import java.util.Locale;

/** Fixed launcher IPC markers. Only sent when the launcher has an authenticated diagnostics attempt. */
@EventBusSubscriber(modid="createcityexpansioncore", value=Dist.CLIENT)
public final class ClientMilestones {
    private static boolean resources, menu, world, connecting;
    private ClientMilestones() {}

    static boolean enabled() {
        return Boolean.getBoolean("ccec.telemetry.milestones") && !Boolean.getBoolean("ccec.telemetry.disabled");
    }

    private static void signal(String marker) {
        if (enabled()) System.out.println("RECREATED_DIAG_V1 " + marker);
    }

    @EventBusSubscriber(modid="createcityexpansioncore", value=Dist.CLIENT, bus=EventBusSubscriber.Bus.MOD)
    public static final class Loader {
        private Loader() {}
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) { signal("NEOFORGE"); }
        @SubscribeEvent public static void complete(FMLLoadCompleteEvent event) { signal("MODS_READY"); }
    }

    @SubscribeEvent
    public static void screen(ScreenEvent.Opening event) {
        if (enabled() && !connecting && event.getNewScreen() instanceof ConnectScreen) {
            connecting = true;
            signal("CONNECT");
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (world || !enabled()) return;
        var mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return;
        if (!resources) {
            resources = true;
            signal("RESOURCES");
        }
        if (!menu && mc.screen instanceof TitleScreen) {
            menu = true;
            signal("MAIN_MENU");
        }
        if (mc.player == null || mc.level == null || mc.getConnection() == null) return;
        world = true;
        signal("WORLD_READY");
        signal("RENDER_DISTANCE:" + Math.clamp(mc.options.renderDistance().get(), 2, 128));
        try {
            String vendor = GL11.glGetString(GL11.GL_VENDOR);
            if (vendor != null) {
                String name = vendor.toLowerCase(Locale.ROOT);
                String code = name.contains("nvidia") ? "GPU_NVIDIA" : name.contains("intel") ? "GPU_INTEL" :
                    name.contains("amd") || name.contains("ati technologies") ||
                    name.contains("advanced micro devices") ? "GPU_AMD" : "GPU_OTHER";
                signal(code);
                int family = GpuMetrics.family(code, GL11.glGetString(GL11.GL_RENDERER));
                if (family > 0) signal("GPU_FAMILY:" + family);
                if (GL.getCapabilities().GL_NVX_gpu_memory_info) {
                    int memory = GpuMetrics.dedicatedMemoryBucket(
                        GL11.glGetInteger(NVXGPUMemoryInfo.GL_GPU_MEMORY_INFO_DEDICATED_VIDMEM_NVX));
                    if (memory > 0) signal("VRAM_GB:" + memory);
                }
            }
        } catch (RuntimeException | LinkageError unavailable) { /* Unknown GPU. */ }
        try {
            boolean active = false;
            if (ModList.get().isLoaded("iris")) {
                Class<?> iris = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                Object api = iris.getMethod("getInstance").invoke(null);
                active = Boolean.TRUE.equals(iris.getMethod("isShaderPackInUse").invoke(api));
            }
            signal(active ? "SHADERS:1" : "SHADERS:0");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            // An unknown Iris API must not be reported as shaders disabled.
        }
    }
}
