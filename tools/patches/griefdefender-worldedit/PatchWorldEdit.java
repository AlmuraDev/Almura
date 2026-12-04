import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

/**
 * GriefDefender 3.1.10-DEV (NeoForge, MC 26.3) was built against a WorldEdit whose NeoForge adapter had
 * static adaptPlayer(ServerPlayer) and adapt(ServerLevel) methods and a NeoForgePlayer class. WorldEdit
 * 7.4.x moved to a shared CoreMcAdapter with instance methods fromNativePlayer/fromNativeWorld, so every
 * player logout throws NoSuchMethodError from GDWorldEditProvider.revertVisuals and crashes the server.
 *
 * This rewrites the inner griefdefender-neoforge.jarinjar:
 *   NeoForgeAdapter.adaptPlayer(p) -> NeoForgeAdapter.get().fromNativePlayer(p)
 *   NeoForgeAdapter.adapt(level)   -> NeoForgeAdapter.get().fromNativeWorld(level)
 *   NeoForgePlayer                 -> com.sk89q.worldedit.entity.Player (interface calls)
 *
 * Usage: java -cp asm.jar;asm-commons.jar PatchWorldEdit.java <in.jar> <out.jar>
 */
public final class PatchWorldEdit {

    private static final String INNER = "griefdefender-neoforge.jarinjar";
    private static final String ADAPTER = "com/sk89q/worldedit/neoforge/NeoForgeAdapter";
    private static final String OLD_PLAYER = "com/sk89q/worldedit/neoforge/NeoForgePlayer";
    private static final String PLAYER = "com/sk89q/worldedit/entity/Player";
    private static final String SERVER_PLAYER = "Lnet/minecraft/server/level/ServerPlayer;";
    private static final String SERVER_LEVEL = "Lnet/minecraft/server/level/ServerLevel;";
    private static final String WE_WORLD = "Lcom/sk89q/worldedit/world/World;";

    private static int rewrites;

    public static void main(final String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("Usage: PatchWorldEdit <in.jar> <out.jar>");
            System.exit(2);
        }
        final byte[] outer = Files.readAllBytes(Path.of(args[0]));
        final byte[] patched = rewriteZip(outer, (name, data) -> name.equals(INNER) ? rewriteZip(data, PatchWorldEdit::patchEntry) : data);
        if (rewrites == 0) {
            System.err.println("Nothing to patch (already patched, or a different GriefDefender build).");
            System.exit(1);
        }
        Files.write(Path.of(args[1]), patched);
        System.out.println("Rewrote " + rewrites + " WorldEdit adapter calls; wrote " + args[1]);
    }

    private interface EntryFn {
        byte[] apply(String name, byte[] data) throws IOException;
    }

    private static byte[] rewriteZip(final byte[] zip, final EntryFn fn) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream(zip.length);
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip));
             ZipOutputStream out = new ZipOutputStream(bytes)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                final byte[] data = in.readAllBytes();
                final ZipEntry copy = new ZipEntry(entry.getName());
                copy.setTime(entry.getTime());
                out.putNextEntry(copy);
                out.write(entry.isDirectory() ? data : fn.apply(entry.getName(), data));
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] patchEntry(final String name, final byte[] data) {
        if (!name.endsWith(".class") || !contains(data, "com/sk89q/worldedit/neoforge/")) {
            return data;
        }
        final ClassReader reader = new ClassReader(data);
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        final ClassVisitor fixer = new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(final int access, final String mName, final String desc, final String sig, final String[] ex) {
                return new MethodVisitor(Opcodes.ASM9, super.visitMethod(access, mName, desc, sig, ex)) {
                    @Override
                    public void visitMethodInsn(final int op, final String owner, final String n, final String d, final boolean itf) {
                        if (op == Opcodes.INVOKESTATIC && owner.equals(ADAPTER)) {
                            final String target;
                            if (n.equals("adaptPlayer") && d.equals("(" + SERVER_PLAYER + ")L" + PLAYER + ";")) {
                                target = "fromNativePlayer";
                            } else if (n.equals("adapt") && d.equals("(" + SERVER_LEVEL + ")" + WE_WORLD)) {
                                target = "fromNativeWorld";
                            } else {
                                throw new IllegalStateException(name + ": unexpected " + owner + "." + n + d);
                            }
                            final String targetDesc = target.equals("fromNativePlayer")
                                    ? "(" + SERVER_PLAYER + ")L" + PLAYER + ";"
                                    : "(Lnet/minecraft/world/level/Level;)" + WE_WORLD;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, ADAPTER, "get", "()L" + ADAPTER + ";", false);
                            super.visitInsn(Opcodes.SWAP);
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, ADAPTER, target, targetDesc, false);
                            rewrites++;
                            return;
                        }
                        if (op == Opcodes.INVOKEVIRTUAL && owner.equals(PLAYER)) {
                            super.visitMethodInsn(Opcodes.INVOKEINTERFACE, owner, n, d, true);
                            return;
                        }
                        super.visitMethodInsn(op, owner, n, d, itf);
                    }
                };
            }
        };
        reader.accept(new ClassRemapper(fixer, new SimpleRemapper(Opcodes.ASM9, Map.of(OLD_PLAYER, PLAYER))), 0);
        final byte[] out = writer.toByteArray();
        if (contains(out, "com/sk89q/worldedit/neoforge/NeoForgePlayer") || contains(out, "adaptPlayer")) {
            throw new IllegalStateException(name + ": old WorldEdit references remain after patching");
        }
        System.out.println("Patched " + name);
        return out;
    }

    private static boolean contains(final byte[] data, final String text) {
        final byte[] needle = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        outer:
        for (int i = 0; i <= data.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
