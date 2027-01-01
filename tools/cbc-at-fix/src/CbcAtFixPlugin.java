package dev.recreated.cbcfix;

import dev.recreated.cbcfix.compat.CbcAtExplosions;
import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class CbcAtFixPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public List<String> getMixins() { return null; }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}

    @Override public boolean shouldApplyMixin(String target, String mixin) {
        // A later CCEC may already include one or both bridges.
        var core = LoadingModList.get().getModFileById("createcityexpansioncore");
        String file = mixin.substring(mixin.lastIndexOf('.') + 1) + ".class";
        return core == null || !java.nio.file.Files.exists(
                core.getFile().findResource("com/example/examplemod/mixin/" + file));
    }

    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        if (mixin.equals("dev.recreated.cbcfix.mixin.CbcAtExplosionMixin")) {
            CbcAtExplosions.adapt(node);
        }
    }

    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
