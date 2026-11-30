package de.robv.android.xposed;

/** Compile-time stub only - LSPosed provides the real one at runtime. */
public final class XposedHelpers {

    private XposedHelpers() {
    }

    public static Class<?> findClass(String className, ClassLoader loader) {
        throw new RuntimeException("stub");
    }

    public static Class<?> findClassIfExists(String className, ClassLoader loader) {
        throw new RuntimeException("stub");
    }

    public static Object getObjectField(Object obj, String fieldName) {
        throw new RuntimeException("stub");
    }

    public static Object callMethod(Object obj, String methodName, Object... args) {
        throw new RuntimeException("stub");
    }

    public static Object callStaticMethod(Class<?> clazz, String methodName, Object... args) {
        throw new RuntimeException("stub");
    }
}
