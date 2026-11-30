package de.robv.android.xposed;

/**
 * Compile-time stub only. NOT packaged into the APK: LSPosed injects the real
 * implementation into every hooked process, and that copy must win.
 */
public interface IXposedHookLoadPackage {
    void handleLoadPackage(de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam lpparam)
            throws Throwable;
}
