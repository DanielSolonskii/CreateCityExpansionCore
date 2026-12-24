package com.example.examplemod.social;

import com.example.examplemod.community.CommunityActions;
import com.example.examplemod.network.WallRequestPayload.LinkKind;
import com.example.examplemod.projectboard.BoardLinkCheck;
import com.example.examplemod.projectboard.BoardMapIndex;
import com.example.examplemod.projects.Project;
import com.example.examplemod.projects.ProjectManager;
import com.example.examplemod.projects.ProjectZone;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import static com.example.examplemod.projects.Project.*;

/** Check the wall's public projection against the workspace permissions of a visitor. */
public final class WallLinkCheck {
    public static void main(String[] args) {
        run();
    }

    static void run() {
        var visitor = new ProjectManager.Actor(UUID.randomUUID(), null, false, id -> false, area -> false);
        var zone = new ProjectZone(ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                ProjectZone.Shape.POINT, 0, 0, 0, 0);
        for (Scope scope : Scope.values()) {
            boolean server = scope == Scope.SERVER;
            for (Status status : Status.values()) {
                boolean treasury = status == Status.PENDING_FUNDING;
                if (server && treasury) continue; // Only city treasury projects can await funding.
                boolean completed = status == Status.COMPLETED;
                Applicant executor = switch (status) {
                    case BUILDING, REWORK, REVIEW, COMPLETED -> Applicant.player(UUID.randomUUID());
                    default -> null;
                };
                var project = new Project(UUID.randomUUID(), UUID.randomUUID(), scope, server ? null : UUID.randomUUID(),
                        UUID.randomUUID(), "Park", "", Category.BUILDING, zone, List.of(new Stage("Plant trees", completed)),
                        server ? Funding.SERVER_ISSUANCE : treasury ? Funding.TREASURY : Funding.FREE, treasury ? 1 : 0,
                        status, executor == null ? List.of() : List.of(executor), executor, 0, completed, 0, "");
                boolean shared = WallLinks.shareable(project);
                if (shared != (server && status != Status.DRAFT) || shared != CommunityActions.visible(project, visitor)) {
                    throw new AssertionError("Unexpected wall visibility for " + scope + " " + status);
                }
            }
        }
        if (WallLinks.shareable(null) || !WallLinks.title(null, LinkKind.PROJECT, UUID.randomUUID()).isEmpty()) {
            throw new AssertionError("Missing wall targets must be hidden");
        }
        boards();
        System.out.println("PASS: public project links match workspace permissions across scopes and statuses");
    }

    private static void boards() {
        BoardLinkCheck.main(new String[0]);
        var page = new CompoundTag();
        var posts = new ListTag();
        var post = new CompoundTag();
        var board = new BoardMapIndex.PublicProject(UUID.randomUUID(), "Park", "minecraft:overworld", 712L);
        post.putString("LinkKind", LinkKind.BOARD.name());
        post.putUUID("LinkId", board.id());
        post.putString("LinkName", board.title());
        posts.add(post);
        page.put("Posts", posts);
        WallLinks.enrich(page, id -> board.id().equals(id) ? board : null);
        if (!board.dimension().equals(post.getString("Dimension")) || board.pos() != post.getLong("Pos")) {
            throw new AssertionError("Missing public map location");
        }
        WallLinks.enrich(page, id -> null);
        for (var field : List.of("LinkKind", "LinkId", "LinkName", "Dimension", "Pos")) {
            if (post.contains(field)) throw new AssertionError("Stale public board retained " + field);
        }
    }
}
