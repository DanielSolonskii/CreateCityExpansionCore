package com.example.examplemod.personnel;

import com.google.gson.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

@EventBusSubscriber(modid=Personnel.ID)
public final class StaffCatalog {
    static final List<String> JOBS = List.of("Инженер","Ботаник","Горожанин","Животновод","Повар","Оружейник");
    static final List<String> PROFESSIONS = java.util.stream.Stream.concat(
            JOBS.stream(), java.util.stream.Stream.of(Merchant.JOB)).toList();
    static final int MAX_FILE = 8 * 1024 * 1024;
    static Map<String, byte[]> blobs = Map.of();
    static JsonObject manifest = new JsonObject();
    static boolean profession(String job) { return PROFESSIONS.contains(job); }
    private static final Map<String,List<String>> BUNDLED=Map.of(
            "Инженер",List.of("engi","plant_mechanic","line_electrician","engi_female","plant_mechanic_female","line_electrician_female"),
            "Ботаник",List.of("field_botanist","greenhouse_gardener","tree_nurser","field_botanist_female","greenhouse_gardener_female","tree_nurser_female"),
            "Горожанин",List.of("district_resident","town_coat","market_shopper","district_resident_female","town_coat_female","market_shopper_female"),
            "Животновод",List.of("stockman","shepherd","dairyman","stockman_female","shepherd_female","dairyman_female"),
            "Повар",List.of("canteen_cook","baker","preserver","canteen_cook_female","baker_female","preserver_female"),
            "Оружейник",List.of("arsenal_inspector","armory_smith","armor_fitter","arsenal_inspector_female","armory_smith_female","armor_fitter_female"),
            Merchant.JOB,List.of("district_resident","town_coat","market_shopper","merchant_district_resident_female","merchant_town_coat_female","merchant_market_shopper_female"));
    static String builtin(String job){return BUNDLED.getOrDefault(job,BUNDLED.get("Инженер")).getFirst();}
    static String currentModel(String id) {
        return switch (id) {
            case "builtin/engineer" -> "builtin/engi";
            case "builtin/engineer_field" -> "builtin/plant_mechanic";
            case "builtin/botanist" -> "builtin/field_botanist";
            case "builtin/botanist_field" -> "builtin/tree_nurser";
            case "builtin/citizen" -> "builtin/district_resident";
            case "builtin/citizen_field" -> "builtin/market_shopper";
            default -> id;
        };
    }
    static boolean isBundled(String file){return BUNDLED.values().stream().anyMatch(models->models.contains(file));}
    static String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    static Path root(MinecraftServer server) { return server.getWorldPath(LevelResource.ROOT).resolve("personnel-models").toAbsolutePath().normalize(); }
    static boolean allowed(String job, String name) {
        return profession(job) && manifest.has("jobs") && manifest.getAsJsonObject("jobs").getAsJsonObject(job).has(name);
    }
    private static JsonObject bundledCatalog() {
        JsonObject jobs = new JsonObject(), defaults = new JsonObject();
        for (String job : PROFESSIONS) {
            JsonObject models = new JsonObject();
            for (String file:BUNDLED.get(job)) models.addProperty("builtin/"+file,"builtin");
            jobs.add(job, models);
            defaults.addProperty(job, "builtin/" + builtin(job));
        }
        var catalog=new JsonObject();
        catalog.add("jobs",jobs);
        catalog.add("defaults",defaults);
        catalog.add("animations",new JsonObject());
        catalog.add("attachments",new JsonObject());
        return catalog;
    }
    static void reload(MinecraftServer server) throws IOException {
        Path root = root(server);
        var next=bundledCatalog();
        var jobs=next.getAsJsonObject("jobs");
        var defaults=next.getAsJsonObject("defaults");
        Map<String, byte[]> data = new LinkedHashMap<>();
        for (String job:PROFESSIONS) Files.createDirectories(root.resolve(job));
        long total = 0;
        {
            for (Path path : StaffPack.entries(root)) {
                Path relative = root.relativize(path);
                String name = relative.toString().replace('\\','/');
                if (name.length() > 160 || name.startsWith("builtin/") || Files.size(path) > MAX_FILE) throw new IOException("Недопустимый файл: " + name);
                boolean library=StaffAnimationLibrary.isLibrary(path);
                byte[] bytes = library?StaffAnimationLibrary.read(path):Files.isDirectory(path)?StaffPack.read(path):packageModel(root,path);
                if ((total += bytes.length) > 64L*1024*1024 || bytes.length > MAX_FILE || data.size() >= 256) throw new IOException("Превышен лимит каталога");
                String hash = digest(bytes);
                data.put(hash, bytes);
                if(Files.isDirectory(path) && StaffAttachment.folder(path)){
                    next.getAsJsonObject("attachments").addProperty(name,hash);continue;
                }
                if(library){
                    next.getAsJsonObject("animations").addProperty(name,hash);
                    continue;
                }
                String folder = relative.getName(0).toString();
                for (String job : PROFESSIONS) if (!profession(folder) || job.equals(folder)) jobs.getAsJsonObject(job).addProperty(name, hash);
            }
        }
        Path config = root.resolve("defaults.json");
        if (Files.exists(config)) {
            var custom = JsonParser.parseString(Files.readString(config)).getAsJsonObject();
            for (String job : PROFESSIONS) {
                if (!custom.has(job)) continue;
                String model = currentModel(custom.get(job).getAsString());
                if (jobs.getAsJsonObject(job).has(model)) defaults.addProperty(job, model);
            }
        }
        if (next.toString().getBytes(StandardCharsets.UTF_8).length > 48000) throw new IOException("Слишком большой список моделей");
        blobs = Map.copyOf(data);
        manifest = next;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) StaffNetwork.manifest(player);
    }
    static byte[] packageModel(Path root,Path file) throws IOException {
        var model=JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        if (!model.has("outliner") || !model.has("elements")) throw new IOException("Нет иерархии Blockbench: "+file.getFileName());
        long budget=Files.size(file);
        if (model.has("textures")) for (var entry:model.getAsJsonArray("textures")) {
            var texture=entry.getAsJsonObject();
            if (texture.has("source") && texture.get("source").getAsString().startsWith("data:image/png;base64,")) continue;
            Path image=null;
            for (String key:List.of("relative_path","name")) {
                if (!texture.has(key)) continue;
                Path relative=Path.of(texture.get(key).getAsString());
                if (relative.isAbsolute()) continue;
                Path candidate=file.getParent().resolve(relative).normalize();
                if (candidate.startsWith(root) && candidate.toString().toLowerCase(Locale.ROOT).endsWith(".png")
                        && Files.isRegularFile(candidate) && candidate.toRealPath().startsWith(root.toRealPath())) { image=candidate; break; }
            }
            if (image==null) throw new IOException("Не найдена PNG-текстура модели "+file.getFileName());
            budget+=4*((Files.size(image)+2)/3);
            if (budget>MAX_FILE) throw new IOException("Слишком большая текстура модели "+file.getFileName());
            texture.addProperty("source","data:image/png;base64,"+Base64.getEncoder().encodeToString(Files.readAllBytes(image)));
        }
        return model.toString().getBytes(StandardCharsets.UTF_8);
    }
    @SubscribeEvent public static void started(ServerStartedEvent event) {
        manifest=bundledCatalog();
        try { reload(event.getServer()); } catch (Exception e) {
            com.mojang.logging.LogUtils.getLogger().error("Personnel catalog could not be loaded",e);
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { blobs=Map.of(); manifest=new JsonObject(); }
    @SubscribeEvent public static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) StaffNetwork.manifest(sp);
    }
    @SubscribeEvent public static void commands(RegisterCommandsEvent event) {
        var command = Commands.literal("personnel");
        command.then(Commands.literal("terminal").executes(c->{
            var player=c.getSource().getPlayerOrException();
            if(!player.isCreative() && CityStaff.city(player.serverLevel(),player)==null){
                c.getSource().sendFailure(Component.literal("Для получения терминала вступите в город"));return 0;
            }
            var terminal=Personnel.TERMINAL.get().getDefaultInstance();
            if(player.getInventory().items.stream().anyMatch(stack->stack.is(terminal.getItem())) || player.getOffhandItem().is(terminal.getItem()))return 1;
            if(!player.getInventory().add(terminal)){
                c.getSource().sendFailure(Component.literal("Освободите место для терминала"));return 0;
            }
            return 1;
        }));
        command.then(Commands.literal("reload").requires(s -> s.hasPermission(2)).executes(c -> {
            try { reload(c.getSource().getServer()); c.getSource().sendSuccess(() -> Component.literal("Каталог персонала обновлён"), true); return 1; }
            catch (Exception e) { c.getSource().sendFailure(Component.literal(e.toString())); return 0; }
        }));
        var chooseDefault=Commands.literal("default").requires(s -> s.hasPermission(2));
        for (String job:PROFESSIONS) chooseDefault.then(Commands.literal(job).then(
            Commands.argument("model",StringArgumentType.greedyString()).executes(c -> {
                String model=StringArgumentType.getString(c,"model");
                if (!allowed(job,model)) { c.getSource().sendFailure(Component.literal("Модель недоступна для профессии")); return 0; }
                var server=c.getSource().getServer();
                var defaults=manifest.getAsJsonObject("defaults").deepCopy();
                defaults.addProperty(job, model);
                try {
                    Path temp=Files.createTempFile(root(server),"defaults-", ".tmp");
                    Files.writeString(temp, defaults.toString());
                    Files.move(temp,root(server).resolve("defaults.json"),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    reload(server); return 1;
                } catch (Exception e) { c.getSource().sendFailure(Component.literal(e.toString())); return 0; }
            })));
        command.then(chooseDefault);
        event.getDispatcher().register(Commands.literal("ccec").then(command));
    }
}
