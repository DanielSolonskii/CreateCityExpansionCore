import java.nio.file.Files;
import java.nio.file.Path;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

/** Reuse the three compiled fixes without sharing any Java packages with CCEC. */
public final class PackCbcFix {
    public static void main(String[] args) throws Exception {
        var relocate = new Remapper(org.objectweb.asm.Opcodes.ASM9) {
            @Override public String map(String name) {
                String prefix = "com/example/examplemod/";
                return name.startsWith(prefix) ? "dev/recreated/cbcfix/" + name.substring(prefix.length()) : name;
            }
        };
        for (String part : new String[]{"compat/CbcAtExplosions", "mixin/CbcBlockDamageMixin", "mixin/CbcAtExplosionMixin"}) {
            Path input = Path.of(args[0], "com/example/examplemod", part + ".class");
            ClassReader reader = new ClassReader(Files.readAllBytes(input));
            ClassWriter writer = new ClassWriter(0);
            reader.accept(new ClassRemapper(writer, relocate), 0);
            Path output = Path.of(args[1], relocate.map(reader.getClassName()) + ".class");
            Files.createDirectories(output.getParent());
            Files.write(output, writer.toByteArray());
        }
    }
}
