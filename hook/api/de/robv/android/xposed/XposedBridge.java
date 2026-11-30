package de.robv.android.xposed;

import java.util.Collections;
import java.util.Set;

/** Compile-time stub only - LSPosed provides the real one at runtime. */
public final class XposedBridge {

    private XposedBridge() {
    }

    public static void log(String text) {
        throw new RuntimeException("stub");
    }

    public static void log(Throwable t) {
        throw new RuntimeException("stub");
    }

    public static Set<XC_MethodHook.Unhook> hookAllMethods(
            Class<?> hookClass, String methodName, XC_MethodHook callback) {
        return Collections.emptySet();
    }

    public static Set<XC_MethodHook.Unhook> hookAllConstructors(
            Class<?> hookClass, XC_MethodHook callback) {
        return Collections.emptySet();
    }
}
