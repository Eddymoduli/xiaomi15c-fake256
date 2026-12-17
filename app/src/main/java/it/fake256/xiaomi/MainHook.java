package it.fake256.xiaomi;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Modulo Xposed cosmetico per Redmi 15C 5G (HyperOS 2.0, OS2.0.201.0.VPOEUXM).
 * Mostra 256 GB al posto di 128 GB (solo UI, nessuna espansione reale dello storage).
 * L'usato reale resta invariato: aumenta solo il totale (+128 GB) e il disponibile (+128 GB).
 */
public class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "[FAKE256] ";
    private static final String PKG_SETTINGS = "com.android.settings";
    private static final String PKG_SECURITY = "com.miui.securitycenter";

    private static final long FAKE_TOTAL = 256_000_000_000L; // 256 GB base 10
    private static final long DELTA = 128_000_000_000L;      // 256 - 128

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        final String pkg = lpparam.packageName;
        if (!PKG_SETTINGS.equals(pkg) && !PKG_SECURITY.equals(pkg)) {
            return;
        }
        XposedBridge.log(TAG + "loaded in " + pkg + " process=" + lpparam.processName);

        if (PKG_SETTINGS.equals(pkg)) {
            // Impostazioni -> Info telefono -> card "Spazio di archiviazione" (MiuiMemoryCard)
            // totale = getTotalMemoryBytes(); disponibile = getAvailableMemorySize()
            // usato = totale - disponibile (calcolato da MiuiMemoryCard$MemoryInfoCallback)
            replaceLong("com.android.settings.device.MiuiAboutPhoneUtils", lpparam.classLoader,
                    "getTotalMemoryBytes", FAKE_TOTAL);
            addDelta("com.android.settings.device.MiuiAboutPhoneUtils", lpparam.classLoader,
                    "getAvailableMemorySize", DELTA);
        }

        if (PKG_SECURITY.equals(pkg)) {
            // Sicurezza -> Spazio d'archiviazione (StorageActivity / StorageFragment.r0)
            // totale (la.a.a) = AppSystemDataManager.s(); disponibile = AppSystemDataManager.f()
            replaceLong("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader,
                    "s", FAKE_TOTAL);
            addDelta("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader,
                    "f", DELTA);
        }

        // Framework (eseguito nel processo dell'app): copre gli altri punti che leggono il totale
        replaceLong("android.os.storage.StorageManager", lpparam.classLoader,
                "getPrimaryStorageSize", FAKE_TOTAL);
        hookStorageStats(lpparam.classLoader);
    }

    private void replaceLong(String cls, ClassLoader cl, String method, final long value) {
        try {
            XposedHelpers.findAndHookMethod(cls, cl, method, new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    return value;
                }
            });
            XposedBridge.log(TAG + "hooked " + cls + "." + method + " -> " + value);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook " + cls + "." + method + " FAILED: " + t);
        }
    }

    private void addDelta(String cls, ClassLoader cl, String method, final long delta) {
        try {
            XposedHelpers.findAndHookMethod(cls, cl, method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object r = param.getResult();
                    if (r instanceof Long) {
                        long v = (Long) r;
                        if (v > 0) {
                            long nv = v + delta;
                            param.setResult(nv);
                            XposedBridge.log(TAG + cls + "." + method + " " + v + " -> " + nv);
                        }
                    }
                }
            });
            XposedBridge.log(TAG + "hooked " + cls + "." + method + " +" + delta);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook " + cls + "." + method + " FAILED: " + t);
        }
    }

    private boolean isPrimary(String uuid) {
        if (uuid == null) return false;
        if ("private".equals(uuid)) return true;
        try {
            Class<?> sm = Class.forName("android.os.storage.StorageManager");
            Object def = XposedHelpers.getStaticObjectField(sm, "UUID_DEFAULT");
            return def != null && def.equals(uuid);
        } catch (Throwable t) {
            return false;
        }
    }

    private void hookStorageStats(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("android.app.usage.StorageStatsManager", cl,
                    "getTotalBytes", String.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object a = param.args[0];
                            if (a instanceof String && isPrimary((String) a)) {
                                param.setResult(FAKE_TOTAL);
                            }
                        }
                    });
            XposedBridge.log(TAG + "hooked StorageStatsManager.getTotalBytes primary -> " + FAKE_TOTAL);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook StorageStatsManager.getTotalBytes FAILED: " + t);
        }
        try {
            XposedHelpers.findAndHookMethod("android.app.usage.StorageStatsManager", cl,
                    "getFreeBytes", String.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object a = param.args[0];
                            Object r = param.getResult();
                            if (a instanceof String && isPrimary((String) a) && r instanceof Long) {
                                long v = (Long) r;
                                if (v > 0) param.setResult(v + DELTA);
                            }
                        }
                    });
            XposedBridge.log(TAG + "hooked StorageStatsManager.getFreeBytes primary +" + DELTA);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook StorageStatsManager.getFreeBytes FAILED: " + t);
        }
    }
}
