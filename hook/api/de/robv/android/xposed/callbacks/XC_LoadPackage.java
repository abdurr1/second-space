package de.robv.android.xposed.callbacks;

/** Compile-time stub only - LSPosed provides the real one at runtime. */
public final class XC_LoadPackage {

    private XC_LoadPackage() {
    }

    public static final class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
        public boolean isFirstApplication;
    }
}
