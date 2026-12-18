package it.fake256.xiaomi;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Modulo Xposed cosmetico per Redmi 15C 5G (HyperOS 2.0, OS2.0.201.0.VPOEUXM).
 * Mostra il DOPPIO dei valori reali in modo lineare:
 *   storage: totale 2x (128 -> 256 GB), disponibile 2x, occupato 2x, percentuali invariate
 *   RAM:     4 -> 8 GB (voce "RAM" in Info telefono)
 * Nessuna espansione reale: i valori reali restano quelli che sono.
 */
public class MainHook implements IXposedHookLoadPackage {
    private static final String TAG = "[FAKE256] ";
    private static final String PKG_SETTINGS = "com.android.settings";
    private static final String PKG_SECURITY = "com.miui.securitycenter";

    private static final long FAKE_TOTAL = 256_000_000_000L; // 2 x 128 GB (base 10)
    private static final long MULT = 2L;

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
            multiply("com.android.settings.device.MiuiAboutPhoneUtils", lpparam.classLoader,
                    "getAvailableMemorySize");
            // Impostazioni -> Info telefono -> voce "RAM" (4 -> 8 GB)
            hookRam(lpparam.classLoader);
            // Impostazioni -> Informazioni e specifiche dettagliate -> card "RAM"
            hookRamCard(lpparam.classLoader);
        }

        if (PKG_SECURITY.equals(pkg)) {
            // Sicurezza -> Spazio d'archiviazione (StorageActivity / StorageFragment.r0)
            // totale (la.a.a) = AppSystemDataManager.s(); disponibile = AppSystemDataManager.f()
            replaceLong("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader,
                    "s", FAKE_TOTAL);
            multiply("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader,
                    "f");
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

    private void multiply(String cls, ClassLoader cl, String method) {
        try {
            XposedHelpers.findAndHookMethod(cls, cl, method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object r = param.getResult();
                    if (r instanceof Long) {
                        long v = (Long) r;
                        if (v > 0) {
                            long nv = v * MULT;
                            param.setResult(nv);
                            XposedBridge.log(TAG + cls + "." + method + " " + v + " -> " + nv);
                        }
                    }
                }
            });
            XposedBridge.log(TAG + "hooked " + cls + "." + method + " x" + MULT);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook " + cls + "." + method + " FAILED: " + t);
        }
    }

    /**
     * Info telefono: MiuiDeviceInfoSettings$ReadDeviceInfoTask chiama
     * MiuiAboutPhoneUtils.getTotaolRam() e passa il risultato a handleTaskResult(cpu, ram).
     * Qui raddoppiamo solo il valore mostrato nella voce "RAM", senza alterare
     * getTotaolRam() (usato anche da isMIUILite/getPhoneConfigurationType).
     */
    private void hookRam(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("com.android.settings.device.MiuiDeviceInfoSettings", cl,
                    "handleTaskResult", String.class, String.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (param.args.length > 1 && param.args[1] instanceof String) {
                                String orig = (String) param.args[1];
                                String nv = doubleFirstNumber(orig);
                                if (nv != null && !nv.equals(orig)) {
                                    param.args[1] = nv;
                                    XposedBridge.log(TAG + "RAM " + orig + " -> " + nv);
                                }
                            }
                        }
                    });
            XposedBridge.log(TAG + "hooked MiuiDeviceInfoSettings.handleTaskResult (RAM x2)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook MiuiDeviceInfoSettings.handleTaskResult FAILED: " + t);
        }
    }

    /**
     * Informazioni e specifiche dettagliate (MiuiMyDeviceDetailSettings / DeviceBasicInfoPresenter):
     * la card RAM viene impostata con MiuiAboutPhoneUtils.getTotaolRam() dentro
     * setMemoryValueAndIndex(DeviceCardInfo). Dopo l'esecuzione raddoppiamo il valore della card.
     */
    private void hookRamCard(ClassLoader cl) {
        try {
            Class<?> cardCls = XposedHelpers.findClass("com.android.settings.device.DeviceCardInfo", cl);
            XposedHelpers.findAndHookMethod("com.android.settings.device.DeviceBasicInfoPresenter", cl,
                    "setMemoryValueAndIndex", cardCls, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object card = param.args[0];
                                Object v = XposedHelpers.callMethod(card, "getValue");
                                if (v instanceof String) {
                                    String nv = doubleFirstNumber((String) v);
                                    if (nv != null && !nv.equals(v)) {
                                        XposedHelpers.callMethod(card, "setValue", nv);
                                        XposedBridge.log(TAG + "RAM card " + v + " -> " + nv);
                                    }
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + "RAM card modify FAILED: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + "hooked DeviceBasicInfoPresenter.setMemoryValueAndIndex (RAM x2)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook DeviceBasicInfoPresenter.setMemoryValueAndIndex FAILED: " + t);
        }
    }

    /** Raddoppia il primo numero della stringa mantenendo separatore decimale e decimali. */
    private static String doubleFirstNumber(String s) {
        if (s == null) return null;
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9]+(?:[.,][0-9]+)?)").matcher(s);
            if (!m.find()) return s;
            String num = m.group(1);
            char sep = num.indexOf(',') >= 0 ? ',' : '.';
            String[] parts = num.split("[.,]");
            int decimals = parts.length > 1 ? parts[1].length() : 0;
            double v = Double.parseDouble(parts[0] + (parts.length > 1 ? "." + parts[1] : ""));
            double d = v * 2.0;
            String out = decimals > 0
                    ? String.format(java.util.Locale.US, "%." + decimals + "f", d)
                    : String.format(java.util.Locale.US, "%.0f", d);
            if (sep == ',') out = out.replace('.', ',');
            return s.substring(0, m.start(1)) + out + s.substring(m.end(1));
        } catch (Throwable t) {
            return s;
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
                                if (v > 0) param.setResult(v * MULT);
                            }
                        }
                    });
            XposedBridge.log(TAG + "hooked StorageStatsManager.getFreeBytes primary x" + MULT);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook StorageStatsManager.getFreeBytes FAILED: " + t);
        }
    }
}
