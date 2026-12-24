package com.example.examplemod.client.logistics;

import com.example.examplemod.client.screen.DailyRewardsScreen;
import com.example.examplemod.cargo.center.MasterStoreWorld;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;

import java.nio.file.*;
import java.util.UUID;

/**
 * The default run buys, ships and collects a real stack. The optional storeFixture
 * variant tests rendering and rejection of an expired quote with canned replies.
 */
@EventBusSubscriber(modid="createcityexpansioncore", value=Dist.CLIENT)
public final class MasterStoreProbe {
    private static Path root;
    private static long deadline;
    private static int stage, ticks;
    private static MasterStoreScreen screen;
    private static long expected;
    private static final boolean FIXTURE = Boolean.getBoolean("ccec.qa.fixture");
    private static final String PRODUCT = "minecraft:white_concrete";
    private static final String ADDRESS = UUID.randomUUID().toString();

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    private static void note(String line) throws Exception {
        Files.writeString(root.resolve("store.txt"), line + System.lineSeparator(),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static void shot(String name) throws Exception {
        var mc = Minecraft.getInstance();
        try (var pixels = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            pixels.writeToFile(root.resolve("screenshots/" + name + ".png"));
        }
        note(name + " " + mc.getWindow().getGuiScaledWidth() + "x" + mc.getWindow().getGuiScaledHeight());
    }

    private static Object field(String name) throws Exception {
        var f = MasterStoreScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(screen);
    }

    private static CompoundTag catalog() throws Exception { return (CompoundTag)field("catalog"); }

    private static void click(String text) {
        var s = Minecraft.getInstance().screen;
        var controls = s.children().stream().filter(AbstractWidget.class::isInstance)
                .map(AbstractWidget.class::cast).filter(w -> w.visible && w.active).toList();
        var button = controls.stream().filter(w -> !(w instanceof EditBox)
                && w.getMessage().getString().startsWith(text)).findFirst()
                .orElseThrow(() -> new AssertionError("Missing " + text + " in "
                        + controls.stream().map(w -> w.getMessage().getString()).toList()));
        double x = button.getX() + button.getWidth() * .5, y = button.getY() + button.getHeight() * .5;
        require(s.mouseClicked(x, y, 0), "Cannot press " + text);
        s.mouseReleased(x, y, 0);
    }

    private static void answer(String action, CompoundTag snapshot) throws Exception {
        var request = (CompoundTag)field("pending");
        require(request != null && request.getString("Action").equals(action), "Missing " + action);
        snapshot.putUUID("Request", request.getUUID("Request"));
        snapshot.putString("Section","master_store");
        snapshot.putString("Result","ok");
        snapshot.putLong("Balance", 75_000);
        screen.accept(snapshot);
    }

    private static void address() throws Exception {
        var data = catalog().copy();
        var destinations = new ListTag();
        var row = new CompoundTag();
        row.putString("Value", ADDRESS);
        row.putString("Name","Восточный вокзал");
        row.putString("Owner","Медногорск");
        destinations.add(row);
        data.put("PickupPoints",destinations);
        data.putBoolean("Enabled",true);
        answer("STORE_VIEW", data);
    }

    private static void quote() throws Exception {
        var request = (CompoundTag)field("pending");
        var data = new CompoundTag();
        var items = request.getList("Cart",Tag.TAG_COMPOUND).copy();
        require(request.getBoolean("Pickup") && items.size() == 1, "Pickup quote expected");
        var item = items.getCompound(0);
        require(PRODUCT.equals(item.getString("Id")) && item.getInt("Quantity") == 64 && item.size() == 2, "Untrusted fields in request");
        item.putInt("Stock", 8);
        item.putInt("Import", 56);
        item.putLong("Price", 13);
        data.put("Rows",items);
        data.putLong("Goods",832);
        data.putLong("Tolls",4);
        data.putLong("Transport",31);
        data.putLong("Total",863);
        data.putInt("Trips",1);
        data.putLong("EtaSeconds",126);
        data.putString("TrainName","Северный экспресс");
        data.putUUID("Token", UUID.randomUUID());
        var time = MasterStoreScreen.class.getDeclaredField("sent");
        time.setAccessible(true);
        time.setLong(screen, Util.getMillis());
        answer("STORE_QUOTE", data);
    }

    private static void next() { stage++; ticks = 0; }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (System.getProperty("ccec.qa.store") == null || stage < 0) return;
        var mc = Minecraft.getInstance();
        try {
            if (root == null) {
                root = mc.gameDirectory.getCanonicalFile().toPath();
                require(root.equals(Path.of(System.getProperty("ccec.qa.store"))) && !Files.exists(root.resolve("saves/StoreQA")), "Use a fresh isolated game directory");
                Files.createDirectories(root.resolve("screenshots"));
                deadline = Util.getMillis() + 360_000;
            }
            if (MasterStoreWorld.failure != null) throw new AssertionError("Server failure",MasterStoreWorld.failure);
            if (Util.getMillis() > deadline) throw new AssertionError("Timeout at " + stage + " " + mc.screen);
            if (mc.screen instanceof DailyRewardsScreen rewards) { rewards.onClose(); return; }
            if (stage >= 3 && field("pending") != null) { ticks = 0; return; }
            if (mc.getOverlay() != null || ++ticks < 10) return;
            switch (stage) {
                case 0 -> {
                    if (!(mc.screen instanceof TitleScreen title)) return;
                    note("Creating isolated world");
                    mc.createWorldOpenFlows().createFreshLevel("StoreQA", MinecraftServer.DEMO_SETTINGS,
                            WorldOptions.DEMO_OPTIONS, WorldPresets::createNormalWorldDimensions, title);
                    next();
                }
                case 1 -> {
                    if (mc.player == null || mc.level == null || !mc.player.onGround() || ticks < 40) return;
                    if (mc.screen != null) { mc.setScreen(null); return; }
                    if (!FIXTURE && !MasterStoreWorld.ready) {
                        MasterStoreWorld.customer = mc.player.getUUID();
                        return;
                    }
                    KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_K));
                    next();
                }
                case 2 -> {
                    require(mc.screen instanceof LogisticsCenterScreen, "K did not open the freight desk " + mc.screen);
                    click("Моржеград");
                    screen = (MasterStoreScreen)mc.screen;
                    next();
                }
                case 3 -> {
                    require(catalog().getInt("Total") >= 500, "Catalog missing " + field("status"));
                    note("Live server returned " + catalog().getInt("Total") + " products");
                    shot("catalog");
                    click("Спрос");
                    stage = 44;
                    ticks = 0;
                }
                case 44 -> {
                    var offers = catalog().getList("Rows",10);
                    require(!offers.isEmpty(),"No contracts before first sale");
                    for (int i=0;i<offers.size();i++) {
                        var offer = offers.getCompound(i);
                        require(offer.hasUUID("Contract") && offer.getLong("Bid")>0,"Invalid contract listing");
                    }
                    note("Open contracts before any sale: " + offers.size());
                    shot("demand");
                    click("Спрос");
                    next();
                }
                case 45 -> {
                    ((EditBox)field("input")).setValue("белый бетон");
                    stage = 4;
                    ticks = 0;
                }
                case 4 -> {
                    shot("search");
                    click("Белый бетон");
                    next();
                }
                case 5 -> {
                    require(PRODUCT.equals(catalog().getString("Product")), "Wrong product " + catalog());
                    click("☆");
                    click("×64");
                    next();
                }
                case 6 -> {
                    shot("item");
                    click("В корзину");
                    next();
                }
                case 7 -> {
                    click("☆");
                    next();
                }
                case 8 -> {
                    require(catalog().getInt("Total") == 1, "Favorites filter");
                    click("Корзина");
                    next();
                }
                case 9 -> {
                    var cart = (MasterStoreCart)field("cart");
                    require(cart.count(PRODUCT) == 64 && cart.favorite(PRODUCT), "Cart mismatch");
                    shot("cart");
                    click("+");
                    require(cart.count(PRODUCT) == 65, "Increment");
                    click("−");
                    require(cart.count(PRODUCT) == 64, "Decrement");
                    click("Очистить");
                    require(cart.size() == 0, "Clear");
                    click("Вернуть");
                    stage = 40;
                    ticks = 0;
                }
                case 40 -> {
                    var cart = (MasterStoreCart)field("cart");
                    require(cart.count(PRODUCT)==64, "Undo clear");
                    for (String id : new String[]{"iron_ingot","copper_ingot","diamond","minecart","oak_log",
                            "coal","bucket","wheat","redstone","gold_ingot","glass"})
                        cart.set("minecraft:"+id,cart.size()*10,99999);
                    click("↻");
                    next();
                }
                case 41 -> {
                    var cart = (MasterStoreCart)field("cart");
                    require(cart.lines().stream().noneMatch(line -> line.price()==99999), "Off-page repricing");
                    shot("cart-full");
                    mc.options.guiScale().set(4);
                    mc.resizeDisplay();
                    next();
                }
                case 42 -> {
                    shot("cart-full-compact");
                    click("›");
                    require((int)field("offset")>0,"Cart paging");
                    mc.options.guiScale().set(2);
                    mc.resizeDisplay();
                    var cart = (MasterStoreCart)field("cart");
                    for (var line : cart.lines()) if (!PRODUCT.equals(line.id())) cart.remove(line.id());
                    click("↻");
                    next();
                }
                case 43 -> {
                    click("Заказы");
                    stage = 10;
                    ticks = 0;
                }
                case 10 -> {
                    require(((CompoundTag)field("orders")).getList("Rows", 10).isEmpty(), "Unexpected order");
                    note("Live K, shop, search, item, chart, favorites, quantity, cart, order list passed");
                    if (!FIXTURE) {
                        click("Корзина");
                        stage = 20;
                        ticks = 0;
                        return;
                    }
                    note("Checkout UI with fixture replies, no server transaction");
                    click("Корзина");
                    address();
                    click("Куда доставить");
                    address();
                    next();
                }
                case 11 -> {
                    shot("address");
                    click("ПВЗ");
                    address();
                    click("Рассчитать");
                    quote();
                    next();
                }
                case 12 -> {
                    shot("quote");
                    mc.options.guiScale().set(4);
                    mc.resizeDisplay();
                    next();
                }
                case 13 -> {
                    shot("quote-compact");
                    require(field("page").toString().equals("QUOTE"), "Quote lost");
                    click("Оплатить");
                    var req = (CompoundTag)field("pending");
                    require(req.getBoolean("Confirmed") && req.hasUUID("Token") && !req.contains("Price"), "Quote binding lost");
                    var rejected = new CompoundTag();
                    rejected.putUUID("Request",req.getUUID("Request"));
                    rejected.putString("Section","master_store");
                    rejected.putString("Result","delivery_quote_changed");
                    screen.accept(rejected);
                    require(field("page").toString().equals("CART"), "Stale quote not rejected");
                    next();
                }
                case 14 -> {
                    shot("cart-compact");
                    click("Каталог");
                    next();
                }
                case 15 -> {
                    shot("catalog-compact");
                    note("PASS");
                    stage = -1;
                    mc.stop();
                }
                case 20 -> {
                    click("Куда доставить");
                    next();
                }
                case 21 -> {
                    shot("address");
                    click("ПВЗ");
                    next();
                }
                case 22 -> {
                    click("Рассчитать");
                    next();
                }
                case 23 -> {
                    shot("quote");
                    var q = (CompoundTag)field("quote");
                    require(q!=null && q.hasUUID("Token") && q.getInt("Trips")==1, "Missing server quote " + field("status"));
                    expected = q.getLong("Total");
                    require(expected==q.getLong("Goods")+5 && q.getLong("Transport")==5, "Rail fare");
                    note("Real quote " + expected + " CR for 64 white concrete including 5 CR freight");
                    mc.options.guiScale().set(4);
                    mc.resizeDisplay();
                    next();
                }
                case 24 -> {
                    shot("quote-compact");
                    click("Оплатить");
                    next();
                }
                case 25 -> {
                    shot("paid");
                    require(field("page").toString().equals("ORDERS") && ((CompoundTag)field("orders"))
                            .getList("Rows",10).size()==1,"Payment failed " + field("status"));
                    mc.options.guiScale().set(2);
                    mc.resizeDisplay();
                    next();
                }
                case 26 -> {
                    if (!MasterStoreWorld.delivered) return;
                    require(MasterStoreWorld.paid==expected,"Payment mismatch " + MasterStoreWorld.paid);
                    note("Server confirmed physical delivery, one order, paid " + MasterStoreWorld.paid + " CR");
                    click("Заказы");
                    next();
                }
                case 27 -> {
                    shot("delivered");
                    var order = ((CompoundTag)field("orders")).getList("Rows",10).getCompound(0);
                    click("#" + order.getUUID("Id").toString().substring(0,8));
                    stage = 31;
                    ticks = 0;
                }
                case 31 -> {
                    require(field("page").toString().equals("ORDER"),"Order details missing");
                    shot("order-detail");
                    mc.setScreen(null);
                    stage = 28;
                    ticks = 0;
                }
                case 28 -> {
                    shot("station");
                    require(mc.player.getInventory().countItem(net.minecraft.world.item.Items.WHITE_CONCRETE)==0, "Early grant");
                    var pos = MasterStoreWorld.counter;
                    mc.gameMode.useItemOn(mc.player,net.minecraft.world.InteractionHand.MAIN_HAND,
                            new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos),
                                    net.minecraft.core.Direction.WEST,pos,false));
                    next();
                }
                case 29 -> {
                    if (!(mc.screen instanceof CargoPickupScreen) && ticks<60) return;
                    require(mc.screen instanceof CargoPickupScreen,"Pickup screen " + mc.screen);
                    var data = CargoPickupScreen.class.getDeclaredField("data");
                    data.setAccessible(true);
                    var row = ((CompoundTag)data.get(mc.screen)).getList("Rows",10).getCompound(0);
                    var order = (CompoundTag)field("order");
                    require(row.hasUUID("StoreOrder") && row.getUUID("StoreOrder").equals(order.getUUID("Id")),
                            "Pickup must carry the store order number");
                    var shipments = order.getList("Cart",10).getCompound(0).getList("Shipments",Tag.TAG_INT_ARRAY);
                    require(shipments.stream().map(NbtUtils::loadUUID).anyMatch(row.getUUID("Order")::equals),
                            "Order details must include the pickup shipment");
                    note("Verified store order " + row.getUUID("StoreOrder") + " and shipment " + row.getUUID("Order"));
                    shot("pickup");
                    mc.options.guiScale().set(4);
                    mc.resizeDisplay();
                    stage = 32;
                    ticks = 0;
                }
                case 32 -> {
                    shot("pickup-compact");
                    click("Забрать");
                    stage = 30;
                    ticks = 0;
                }
                case 30 -> {
                    if (!MasterStoreWorld.collected && ticks<80) return;
                    require(MasterStoreWorld.collected && mc.player.getInventory()
                            .countItem(net.minecraft.world.item.Items.WHITE_CONCRETE)==64,"Claim failed");
                    shot("collected");
                    note("Customer received 64 white concrete from the public pickup. Counter empty.");
                    note("PASS");
                    stage = -1;
                    mc.stop();
                }
            }
        } catch (Throwable t) {
            t.printStackTrace();
            try { note("Failure at " + stage + " " + t); } catch (Exception ignored) {}
            stage = -1;
            mc.stop();
        }
    }
}
