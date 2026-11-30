import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.DexFile;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.MethodImplementation;
import org.jf.dexlib2.iface.MethodParameter;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.iface.reference.MethodReference;
import org.jf.dexlib2.iface.reference.Reference;

/**
 * Usage: Scan <name1,name2,...> <file.dex> [more.dex ...]
 *
 * Prints every definition ("DEF") and every call site ("CALL") of the given
 * method names, so the real lock-screen verification path can be read straight
 * out of an installed APK instead of guessed.
 */
public final class Scan {

    public static void main(String[] args) throws Exception {
        Set<String> names = new HashSet<String>(Arrays.asList(args[0].split(",")));
        for (int i = 1; i < args.length; i++) {
            DexFile dex = new DexBackedDexFile(Opcodes.getDefault(),
                    java.nio.file.Files.readAllBytes(new File(args[i]).toPath()));
            for (ClassDef c : dex.getClasses()) {
                for (Method m : c.getMethods()) {
                    if (names.contains(m.getName())) {
                        System.out.println("DEF  " + shortName(c.getType()) + "->" + m.getName()
                                + "(" + params(m) + ")" + m.getReturnType());
                    }
                    MethodImplementation impl = m.getImplementation();
                    if (impl == null) {
                        continue;
                    }
                    for (Instruction ins : impl.getInstructions()) {
                        if (!(ins instanceof ReferenceInstruction)) {
                            continue;
                        }
                        Reference ref = ((ReferenceInstruction) ins).getReference();
                        if (!(ref instanceof MethodReference)) {
                            continue;
                        }
                        MethodReference mr = (MethodReference) ref;
                        if (!names.contains(mr.getName())) {
                            continue;
                        }
                        System.out.println("CALL " + shortName(c.getType()) + "->" + m.getName()
                                + "  ==>  " + shortName(mr.getDefiningClass()) + "->" + mr.getName());
                    }
                }
            }
        }
    }

    private static String params(Method m) {
        List<String> parts = new ArrayList<String>();
        for (MethodParameter p : m.getParameters()) {
            parts.add(p.getType());
        }
        return String.join(",", parts);
    }

    private static String shortName(String type) {
        String t = type;
        if (t.startsWith("L") && t.endsWith(";")) {
            t = t.substring(1, t.length() - 1);
        }
        return t.replace('/', '.');
    }
}
