package com.example.examplemod.client.screen;

import net.minecraft.network.chat.Component;
import com.example.examplemod.auth.AchievementNetwork.Awards;
import com.example.examplemod.auth.AchievementNetwork.Notice;
import com.example.examplemod.auth.AchievementNetwork.Shown;
import com.example.examplemod.auth.AchievementNotices;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import static com.example.examplemod.client.screen.SocialHubIcons.Icon.*;

/** Production icon routing and hit rectangles, independent of the window and GPU. */
public final class CommunityControlsCheck {
    private CommunityControlsCheck() {}

    private static void icon(String suffix,SocialHubIcons.Icon expected) {
        var label=Component.translatable("gui.createcityexpansioncore."+suffix);
        var actual=SocialHubIcons.buttonIcon(label);
        if (actual!=expected) throw new AssertionError(suffix+" got "+actual+" instead of "+expected);
    }

    private static void awardsPacket() {
        var request=UUID.randomUUID();
        var target=UUID.randomUUID();
        var buffer=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            for (var message:List.of(new Awards(request,target,true,List.of("alpha_player")),
                    new Awards(request,target,true,List.of()),new Awards(request,target,false,List.of()))) {
                Awards.CODEC.encode(buffer,message);
                if (!Awards.CODEC.decode(buffer).equals(message) || buffer.isReadable())
                    throw new AssertionError("Corrupt achievement response");
                buffer.clear();
            }
            buffer.writeUUID(request);
            buffer.writeUUID(target);
            buffer.writeBoolean(true);
            buffer.writeVarInt(65);
            try {
                Awards.CODEC.decode(buffer);
                throw new AssertionError("Oversized achievement response");
            } catch (IllegalArgumentException expected) { /* rejected before allocation */ }
        } finally { buffer.release(); }
    }

    private static void noticeReceipts() {
        var alice=UUID.randomUUID();
        var bob=UUID.randomUUID();
        var data=AchievementNotices.load(new CompoundTag(),RegistryAccess.EMPTY);
        var alpha=List.of("alpha_player");
        var first=data.offer(alice,List.of("alpha_player","alpha_player"));
        if (first.size()!=1 || !data.offer(alice,alpha).isEmpty()) throw new AssertionError("Duplicate login ticket");
        var ticket=first.keySet().iterator().next();
        if (data.acknowledge(bob,ticket) || data.acknowledge(alice,UUID.randomUUID()))
            throw new AssertionError("Foreign or invented receipt");
        data.disconnect(alice);
        var retry=data.offer(alice,alpha);
        if (retry.size()!=1 || data.acknowledge(alice,ticket)) throw new AssertionError("Disconnected before display");
        var valid=retry.keySet().iterator().next();
        if (!data.acknowledge(alice,valid) || data.acknowledge(alice,valid) || !data.offer(alice,alpha).isEmpty())
            throw new AssertionError("Repeated medal");
        if (data.offer(bob,alpha).size()!=1) throw new AssertionError("Other player lost a medal");
        var restored=AchievementNotices.load(data.save(new CompoundTag(),RegistryAccess.EMPTY),RegistryAccess.EMPTY);
        if (!restored.offer(alice,alpha).isEmpty() || restored.offer(bob,alpha).size()!=1)
            throw new AssertionError("Only confirmed displays survive restart");
        var later=restored.offer(alice,List.of("alpha_player","future_one","future_two"));
        if (!List.copyOf(later.values()).equals(List.of("future_one","future_two")))
            throw new AssertionError("New achievements must be independent of earlier medals");
        var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),RegistryAccess.EMPTY);
        try {
            var notice=new Notice(valid,"alpha_player");
            Notice.CODEC.encode(buf,notice);
            if (!Notice.CODEC.decode(buf).equals(notice) || buf.isReadable()) throw new AssertionError("Notice codec");
            var shown=new Shown(valid);
            Shown.CODEC.encode(buf,shown);
            if (!Shown.CODEC.decode(buf).equals(shown) || buf.isReadable()) throw new AssertionError("Receipt codec");
        } finally { buf.release(); }
    }

    private static void bankOverview() {
        var state = new CompoundTag();
        state.putLong("Wallet", 500);
        state.putLong("ProjectReserved", 200);
        var accounts = new net.minecraft.nbt.ListTag();
        state.put("Accounts", accounts);
        if (!BankOverview.read(state).savings().equals("0")) throw new AssertionError("Wallet or reserve counted twice");
        for (long balance : new long[]{Long.MAX_VALUE, 1}) {
            var account = new CompoundTag();
            account.putLong("Balance", balance);
            accounts.add(account);
        }
        UUID owner = UUID.randomUUID(), recent = UUID.randomUUID(), offline = UUID.randomUUID();
        var requests = new net.minecraft.nbt.ListTag();
        for (var id : List.of(recent, offline, recent)) {
            var request = new CompoundTag();
            request.putUUID("Peer", id);
            request.putString("Name", id.equals(offline) ? "Мария" : "OldName");
            request.putBoolean("Incoming", id.equals(recent));
            request.putString("State", requests.isEmpty() ? "PAID" : "OPEN");
            requests.add(request);
        }
        state.put("Requests", requests);
        var overview = BankOverview.read(state);
        if (!overview.savings().equals("9 223 372 036 854 775 808") || overview.incoming() != 1)
            throw new AssertionError("Savings overflow or wrong number of unpaid incoming requests");
        var renamed = new BankOverview.Contact(recent, "NewName");
        var online = List.of(new BankOverview.Contact(owner, "Me"), renamed);
        var contacts = overview.contacts(owner, online, "");
        if (contacts.size() != 2 || !contacts.getFirst().equals(renamed)
                || !overview.contacts(owner, online, " МАР ").getFirst().id().equals(offline)
                || !overview.contacts(owner, online, recent.toString()).equals(List.of(renamed)))
            throw new AssertionError("Contact order, name, UUID or self exclusion");
        if (!BankOverview.error(50, 50, 50, false).isEmpty()
                || !BankOverview.error(50, 50, 0, true).isEmpty()
                || !BankOverview.error(51, 50, 0, true).equals("maximum")
                || !BankOverview.error(50, 50, 49, false).equals("funds")
                || !BankOverview.error(0, 50, 49, false).equals("invalid"))
            throw new AssertionError("Transfer and request limits");
    }

    public static void run() {
        bankOverview();
        awardsPacket();
        noticeReceipts();
        var queue = new NotificationQueue<String>();
        queue.offer("chat", "one", 0);
        queue.advance(0, v -> true);
        if (queue.offer("chat", "two", 100) || queue.get(0).count() != 2) throw new AssertionError("coalescing");
        for (int i = 0; i < 20; i++) queue.offer(null, "bank" + i, 100);
        queue.advance(100, v -> true);
        if (queue.size() != 3 || !queue.get(0).value().equals("two")) throw new AssertionError("burst");
        queue.advance(4800, v -> true);
        if (queue.get(2).shown() != 4800 || queue.get(0).shown() != 100) throw new AssertionError("visible lifetime");
        queue.advance(4900, v -> false);
        if (queue.size() != 0) throw new AssertionError("quiet mode");
        for (var icon : List.of(TASKS, WALLET, FILTER, HISTORY, PROJECTS, SEARCH, SETTINGS, EDIT, SAVE,
                REFRESH, STATISTICS, CHAT_BACK, CHAT_MORE, CHAT_BLOCK, CHAT_SEND, NEXT, CHECK, ACTION,
                DIRECT, REPLY, WALL, TRASH, BOOKMARK, BOOKMARKED, FRIEND_REQUEST)) {
            var sprite = icon.glyphFor(true);
            int span = Math.max(sprite.width(), sprite.height());
            if (span < 12 || span > 14) throw new AssertionError("Unexpected community icon footprint " + icon);
        }
        for (var icon : List.of(PROJECTS, SEARCH, SETTINGS, EDIT, SAVE, REFRESH, STATISTICS,
                CHAT_BACK, CHAT_MORE, CHAT_BLOCK, CHAT_SEND, NEXT, CHECK, ACTION)) {
            if (icon.glyphFor(false) != null) throw new AssertionError("Replaced shared texture " + icon);
        }
        if (SocialHubIcons.navigationIcon(SocialHubScreen.Section.FINANCES) != WALLET
                || CHAT_BACK.glyphFor(true).width() != NEXT.glyphFor(true).width()
                || CHAT_BACK.glyphFor(true).height() != NEXT.glyphFor(true).height())
            throw new AssertionError("Community navigation icons");
        icon("bank.accounts",BANK);
        icon("bank.transfer",TRANSFER);
        icon("bank.requests",REQUEST);
        icon("bank.history",RECEIPT);
        icon("bank.create",ADD_ACCOUNT);
        icon("bank.refresh",REFRESH);
        icon("community.membership.transfer",OWNERSHIP);
        icon("community.membership.leave",LEAVE);
        icon("hub.city_relations",ACCESS);
        icon("alliance.create",ALLIANCE);
        icon("alliance.leave",LEAVE);
        icon("alliance.dissolve",DISSOLVE);
        for (int[] size:new int[][]{{320,180},{426,240},{640,360},{960,507},{1920,1080}}) {
            var hub=SocialHubLayout.calculate(size[0],size[1]);
            var page=CommunityV2Layout.calculate(size[0],size[1],hub);
            for (int count=0;count<=8;count++) {
                var layout=new BankSourceLayout(page.height(),count);
                var panel=layout.panel();
                if (panel.y()<0 || panel.bottom()>page.height() || layout.cancel().bottom()>panel.bottom())
                    throw new AssertionError("Source picker outside page");
                int bottom=panel.y()+24;
                for (int i=0;i<=count;i++) {
                    var r=layout.option(i);
                    if (r.y()<bottom || r.bottom()>=layout.cancel().y() || r.x()<panel.x() || r.right()>panel.right())
                        throw new AssertionError("Overlapping source choices");
                    var screen=page.screen(r);
                    if (!r.contains(page.localX(screen.x()+screen.width()/2d),page.localY(screen.y()+screen.height()/2d)))
                        throw new AssertionError("Source hit misses rendered row");
                    bottom=r.bottom();
                }
            }
            var profile=PlayerProfileLayout.calculate(size[0],size[1]);
            for (int i=0;i<4;i++) {
                var tab=profile.tab(i);
                if (tab.x()<profile.body().x() || tab.right()>profile.body().right()
                        || i>0 && tab.x()<=profile.tab(i-1).right() || tab.bottom()>=profile.body().y())
                    throw new AssertionError("Overlapping profile tab "+i);
            }
            if (profile.metric(0).y()<profile.body().y()+78 || profile.metric(2).bottom()>profile.body().y()+154)
                throw new AssertionError("Showcase cards collide with heading or project");
        }
        System.out.println("PASS: community icons, bank source picker and profile showcase");
    }
}
