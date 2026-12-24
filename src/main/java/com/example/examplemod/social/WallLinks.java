package com.example.examplemod.social;

import com.example.examplemod.city.CityManager;
import com.example.examplemod.economy.EconomyManager;
import com.example.examplemod.network.WallRequestPayload.LinkKind;
import com.example.examplemod.projectboard.BoardMapIndex;
import com.example.examplemod.projects.Project;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.StringUtil;

/** Only references visible to every player may appear on the public wall. */
public final class WallLinks {
    private WallLinks() {}

    public static boolean shareable(Project project) {
        return project != null && project.scope() == Project.Scope.SERVER && project.status() != Project.Status.DRAFT;
    }

    /** Resolve at publication and again at display time. Never use a client-supplied title. */
    public static String title(MinecraftServer server, LinkKind kind, UUID id) {
        if (server == null || kind == null || id == null) return "";
        String title = switch (kind) {
            case NONE -> "";
            case PROJECT -> {
                var project = EconomyManager.get(server.overworld()).projects().get(id);
                yield shareable(project) ? project.title() : "";
            }
            case CITY -> {
                var city = CityManager.get(server.overworld()).getCity(id);
                yield city == null ? "" : city.getName();
            }
            case BOARD -> {
                var board = BoardMapIndex.publicProject(server, id);
                yield board == null ? "" : board.title();
            }
        };
        String label = StringUtil.filterText(title).strip();
        return label.length() <= 100 ? label : "";
    }

    /** Only the outgoing page receives map coordinates. Posts retain just the project UUID. */
    public static void enrich(MinecraftServer server, CompoundTag page) {
        enrich(page, id -> BoardMapIndex.publicProject(server, id));
    }

    static void enrich(CompoundTag page, Function<UUID, BoardMapIndex.PublicProject> resolve) {
        for (var raw : page.getList("Posts", Tag.TAG_COMPOUND)) {
            var post = (CompoundTag) raw;
            if (!LinkKind.BOARD.name().equals(post.getString("LinkKind"))) continue;
            var board = post.hasUUID("LinkId") ? resolve.apply(post.getUUID("LinkId")) : null;
            if (board == null) {
                post.remove("LinkKind");
                post.remove("LinkId");
                post.remove("LinkName");
                post.remove("Dimension");
                post.remove("Pos");
            } else {
                post.putString("Dimension", board.dimension());
                post.putLong("Pos", board.pos());
            }
        }
    }
}
