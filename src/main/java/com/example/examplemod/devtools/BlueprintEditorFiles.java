package com.example.examplemod.devtools;

import com.example.examplemod.multiblock.BlueprintCatalog.Tier;
import com.example.examplemod.multiblock.BlueprintCatalog.Structure;
import com.example.examplemod.multiblock.BlueprintCatalog.Plan;
import com.example.examplemod.climate.ClimateBlueprints;
import com.example.examplemod.defense.DefensePlans;
import com.example.examplemod.multiblock.MineBlueprints;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

public final class BlueprintEditorFiles {
    private static final Path SOURCE = Path.of("src/main/resources").resolve(MineBlueprints.RESOURCE_DIRECTORY);

    private BlueprintEditorFiles() {}

    public record Project(Path root, Map<Tier, String> sources, MineBlueprints.Layout layout,Map<Tier,String> sawSource,String agroSource,String fishSource,String coopSource,String barnSource,String quarrySource,Map<Tier,String> crystalSource,Map<Tier,String> climateSources,Map<Tier,String> defenseSources) {
        public Project {
            sources = Map.copyOf(sources);
            sawSource=Map.copyOf(sawSource);
            crystalSource = Map.copyOf(crystalSource);
            climateSources=Map.copyOf(climateSources);
            defenseSources=Map.copyOf(defenseSources);
        }
        public Map<Tier,Plan> climatePlans(){
            return climateSources.isEmpty()?null:ClimateBlueprints.parse(climateSources);
        }
    }

    public static String relativeFile(Structure structure,Tier tier){
        return switch(structure){
            case DEFENSE -> Path.of("src/main/resources").resolve(DefensePlans.file(tier)).toString();
            case CLIMATE -> Path.of("src/main/resources").resolve(ClimateBlueprints.file(tier)).toString();
            case CRYSTALLIZER -> Path.of("src/main/resources").resolve(com.example.examplemod.crystal.CrystalPlan.file(tier)).toString();
            case FISHERY -> Path.of("src/main/resources").resolve(com.example.examplemod.livestock.FishPlan.FILE).toString();
            case POULTRY -> Path.of("src/main/resources").resolve(com.example.examplemod.livestock.FishPlan.COOP_FILE).toString();
            case BARN -> Path.of("src/main/resources").resolve(com.example.examplemod.livestock.FishPlan.BARN_FILE).toString();
            case AGROLAB -> Path.of("src/main/resources").resolve(com.example.examplemod.agro.AgroPlan.FILE).toString();
            case QUARRY -> Path.of("src/main/resources").resolve(com.example.examplemod.quarry.QuarryPlan.FILE).toString();
            case SAWMILL -> Path.of("src/main/resources").resolve(com.example.examplemod.sawmill.SawmillPlan.file(tier)).toString();
            case MINE -> relativeFile(tier);
            default -> throw new IllegalArgumentException("Unsupported editable structure: "+structure);
        };
    }

    public static String relativeFile(Tier tier) {
        return SOURCE.resolve(MineBlueprints.fileName(tier)).toString();
    }

    public static String sawFile(){return Path.of("src/main/resources").resolve(com.example.examplemod.sawmill.SawmillPlan.FILE).toString();}
    public static Project open(Path selected) throws Exception {
        Path root = RecipeWorkbenchFiles.root(selected);
        Map<Tier, String> sources = new EnumMap<>(Tier.class);
        Map<Tier, Map<BlockPos, BlockState>> tiers = new EnumMap<>(Tier.class);
        for (Tier tier : Tier.values()) {
            Path file = target(root, tier);
            String text = Files.readString(file);
            sources.put(tier, text);
            tiers.put(tier, MineBlueprints.decode(text));
        }
        var sawSource=new EnumMap<Tier,String>(Tier.class);
        for(var tier:java.util.List.of(Tier.I,Tier.II,Tier.III)){
            var saw=root.resolve(relativeFile(Structure.SAWMILL,tier));
            requireSafePath(root,saw);
            if(Files.isRegularFile(saw))sawSource.put(tier,Files.readString(saw));
        }
        var climate=new EnumMap<Tier,String>(Tier.class);
        for(var tier:ClimateBlueprints.TIERS){
            Path file=root.resolve(relativeFile(Structure.CLIMATE,tier));
            requireSafePath(root,file);
            if(Files.isRegularFile(file))climate.put(tier,Files.readString(file));
        }
        if(!climate.isEmpty() && climate.size()!=ClimateBlueprints.TIERS.size())
            throw new IOException("Отсутствуют файлы тиров климатической станции");
        var defense=new EnumMap<Tier,String>(Tier.class);
        for(var tier:DefensePlans.TIERS){
            Path file=root.resolve(relativeFile(Structure.DEFENSE,tier));
            requireSafePath(root,file);
            if(Files.isRegularFile(file))defense.put(tier,Files.readString(file));
        }
        if(!defense.isEmpty() && defense.size()!=DefensePlans.TIERS.size())throw new IOException("Отсутствуют тиры системы обороны");
        var fish=root.resolve(relativeFile(Structure.FISHERY,Tier.I));
        var coop=root.resolve(relativeFile(Structure.POULTRY,Tier.I));
        var barn=root.resolve(relativeFile(Structure.BARN,Tier.I));
        requireSafePath(root,fish);
        requireSafePath(root,coop);
        requireSafePath(root,barn);
        var agro=root.resolve(relativeFile(Structure.AGROLAB,Tier.I));
        requireSafePath(root,agro);
        var quarry=root.resolve(relativeFile(Structure.QUARRY,Tier.I));
        requireSafePath(root,quarry);
        var crystals = new EnumMap<Tier,String>(Tier.class);
        for (var tier : Tier.values()) {
            if (tier.level() > Structure.CRYSTALLIZER.maxTier().level()) break;
            var crystal = root.resolve(relativeFile(Structure.CRYSTALLIZER,tier));
            requireSafePath(root,crystal);
            if (Files.isRegularFile(crystal)) crystals.put(tier,Files.readString(crystal));
        }
        return new Project(root, sources, new MineBlueprints.Layout(tiers),sawSource,Files.isRegularFile(agro)?Files.readString(agro):null,Files.isRegularFile(fish)?Files.readString(fish):null,Files.isRegularFile(coop)?Files.readString(coop):null,Files.isRegularFile(barn)?Files.readString(barn):null,Files.isRegularFile(quarry)?Files.readString(quarry):null,crystals,climate,defense);
    }

    public static Project replace(Project project, Tier tier, BlueprintEditorWorld.Capture capture) throws Exception {
        Project disk = open(project.root());
        if (capture.structure() == Structure.CRYSTALLIZER) {
            if (!project.crystalSource().containsKey(tier) || !project.crystalSource().equals(disk.crystalSource()))
                throw new IOException("Файл Кристаллизатора отсутствует или изменён");
            var sources = new EnumMap<Tier,String>(Tier.class);
            sources.putAll(disk.crystalSource());
            String text = MineBlueprints.encode(capture.blocks());
            sources.put(tier,text);
            var revised = com.example.examplemod.crystal.CrystalPlan.parse(sources);
            write(disk.root(),disk.root().resolve(relativeFile(Structure.CRYSTALLIZER,tier)),disk.crystalSource().get(tier),text);
            com.example.examplemod.crystal.CrystalPlan.override(revised);
            return open(disk.root());
        }
        if(capture.structure()==Structure.FISHERY){
            if(tier!=Tier.I || project.fishSource()==null || !project.fishSource().equals(disk.fishSource()))
                throw new IOException("Файл рыбной фермы отсутствует или изменён");
            var revised=new com.example.examplemod.livestock.FishPlan(capture.blocks());
            String text=MineBlueprints.encode(capture.blocks());
            write(disk.root(),disk.root().resolve(relativeFile(Structure.FISHERY,tier)),disk.fishSource(),text);
            com.example.examplemod.livestock.FishPlan.override(revised);
            return open(disk.root());
        }
        if(capture.structure()==Structure.POULTRY){
            if(tier!=Tier.I || project.coopSource()==null || !project.coopSource().equals(disk.coopSource()))
                throw new IOException("Файл птицефермы отсутствует или изменён");
            var revised=new com.example.examplemod.livestock.FishPlan(capture.blocks());
            String text=MineBlueprints.encode(capture.blocks());
            write(disk.root(),disk.root().resolve(relativeFile(Structure.POULTRY,tier)),disk.coopSource(),text);
            com.example.examplemod.livestock.FishPlan.overrideCoop(revised);
            return open(disk.root());
        }
        if(capture.structure()==Structure.BARN){
            if(tier!=Tier.I || project.barnSource()==null || !project.barnSource().equals(disk.barnSource()))
                throw new IOException("Файл скотного двора отсутствует или изменён");
            var revised=new com.example.examplemod.livestock.FishPlan(capture.blocks());
            String text=MineBlueprints.encode(capture.blocks());
            write(disk.root(),disk.root().resolve(relativeFile(Structure.BARN,tier)),disk.barnSource(),text);
            com.example.examplemod.livestock.FishPlan.overrideBarn(revised);
            return open(disk.root());
        }
        if(capture.structure()==Structure.AGROLAB){
            if(tier!=Tier.I || project.agroSource()==null || !project.agroSource().equals(disk.agroSource()))
                throw new IOException("Файл Агролаборатории отсутствует или изменён");
            var revised=new com.example.examplemod.agro.AgroPlan(capture.blocks());
            String text=MineBlueprints.encode(capture.blocks());
            write(disk.root(),disk.root().resolve(relativeFile(Structure.AGROLAB,tier)),disk.agroSource(),text);
            com.example.examplemod.agro.AgroPlan.override(revised);
            return open(disk.root());
        }
        if(capture.structure()==Structure.QUARRY){
            if(tier!=Tier.I || project.quarrySource()==null || !project.quarrySource().equals(disk.quarrySource()))
                throw new IOException("Файл карьера отсутствует или изменён");
            var revised=new com.example.examplemod.quarry.QuarryPlan(capture.blocks());
            String text=MineBlueprints.encode(capture.blocks());
            write(disk.root(),disk.root().resolve(relativeFile(Structure.QUARRY,tier)),disk.quarrySource(),text);
            com.example.examplemod.quarry.QuarryPlan.override(revised);
            return new Project(disk.root(),disk.sources(),disk.layout(),disk.sawSource(),disk.agroSource(),disk.fishSource(),disk.coopSource(),disk.barnSource(),text,disk.crystalSource(),disk.climateSources(),disk.defenseSources());
        }
        if(capture.structure()==Structure.DEFENSE){
            if(project.defenseSources().isEmpty() || !disk.defenseSources().equals(project.defenseSources()))
                throw new IOException("Чертежи батареи отсутствуют или изменились на диске");
            var sources=new EnumMap<Tier,String>(disk.defenseSources());
            String text=new DefensePlans(sources).additions(tier,capture.blocks());
            sources.put(tier,text);
            var revised=new DefensePlans(sources);
            write(disk.root(),disk.root().resolve(relativeFile(Structure.DEFENSE,tier)),disk.defenseSources().get(tier),text);
            DefensePlans.override(revised);
            return new Project(disk.root(),disk.sources(),disk.layout(),disk.sawSource(),disk.agroSource(),disk.fishSource(),disk.coopSource(),disk.barnSource(),disk.quarrySource(),disk.crystalSource(),disk.climateSources(),sources);
        }
        if(capture.structure()==Structure.CLIMATE){
            if(project.climateSources().isEmpty() || !disk.climateSources().equals(project.climateSources()))
                throw new IOException("Чертежи станции отсутствуют или изменились на диске");
            String text=ClimateBlueprints.additions(tier,capture.blocks(),disk.climatePlans());
            var sources=new EnumMap<Tier,String>(disk.climateSources());
            sources.put(tier,text);
            var plans=ClimateBlueprints.parse(sources);
            write(disk.root(),disk.root().resolve(relativeFile(Structure.CLIMATE,tier)),disk.climateSources().get(tier),text);
            ClimateBlueprints.override(plans);
            return new Project(disk.root(),disk.sources(),disk.layout(),disk.sawSource(),disk.agroSource(),disk.fishSource(),disk.coopSource(),disk.barnSource(),disk.quarrySource(),disk.crystalSource(),sources,disk.defenseSources());
        }
        if (!disk.sources().equals(project.sources())) {
            throw new IOException("Project blueprints changed on disk. Select the project folder again.");
        }
        boolean saw=capture.sawmill();
        if(saw && (!project.sawSource().containsKey(tier) || !project.sawSource().equals(disk.sawSource())))
            throw new IOException("The sawmill blueprint is missing or changed on disk.");
        var sawPlan=saw?com.example.examplemod.sawmill.SawmillPlan.from(capture.blocks(),tier):null;
        var updated=saw?disk.layout():BlueprintEditorWorld.merge(disk.layout(),tier,capture);
        var blocks=saw?capture.blocks():updated.blocks(tier);
        String text=MineBlueprints.encode(blocks);
        if(!MineBlueprints.decode(text).equals(blocks))throw new IOException("Blueprint round-trip failed");
        Path file=saw?disk.root().resolve(relativeFile(Structure.SAWMILL,tier)):target(project.root(),tier);
        String original=saw?disk.sawSource().get(tier):disk.sources().get(tier);
        write(project.root(),file,original,text);

        if(saw){
            com.example.examplemod.sawmill.SawmillPlan.override(sawPlan);
            var revised=new EnumMap<Tier,String>(disk.sawSource());
            revised.put(tier,text);
            return new Project(disk.root(),disk.sources(),disk.layout(),revised,disk.agroSource(),disk.fishSource(),disk.coopSource(),disk.barnSource(),disk.quarrySource(),disk.crystalSource(),disk.climateSources(),disk.defenseSources());
        }
        Map<Tier, String> sources = new EnumMap<>(disk.sources());
        sources.put(tier, text);
        MineBlueprints.setLocalOverride(updated);
        return new Project(project.root(), sources, updated,disk.sawSource(),disk.agroSource(),disk.fishSource(),disk.coopSource(),disk.barnSource(),disk.quarrySource(),disk.crystalSource(),disk.climateSources(),disk.defenseSources());
    }

    private static void write(Path root,Path file,String original,String text) throws IOException {
        Path backupDir = root.resolve("build/blueprint-editor-backups");
        requireSafePath(root, backupDir);
        Files.createDirectories(backupDir);
        Path backup = backupDir.resolve(UUID.randomUUID() + "-" + file.getFileName());
        Files.copy(file, backup);

        Path temp = Files.createTempFile(file.getParent(), ".mine-blueprint-", ".tmp");
        try {
            Files.writeString(temp, text);
            if (!Files.readString(file).equals(original)) {
                throw new IOException("The target changed before the write. Select the project folder again.");
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static Path target(Path root, Tier tier) throws IOException {
        Path file = root.resolve(relativeFile(tier));
        requireSafePath(root, file);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("This project is missing " + relativeFile(tier));
        }
        return file;
    }

    private static void requireSafePath(Path root, Path target) throws IOException {
        for (Path entry = target; !entry.equals(root); entry = entry.getParent()) {
            if (Files.isSymbolicLink(entry) || (Files.exists(entry, LinkOption.NOFOLLOW_LINKS)
                    && !entry.toRealPath().equals(entry))) {
                throw new IOException("Blueprint paths must stay inside the project: " + entry);
            }
        }
    }
}
