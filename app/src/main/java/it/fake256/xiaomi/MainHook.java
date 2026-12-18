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
    private static final String PKG_CLEANER = "com.miui.cleaner";

    private static final long FAKE_TOTAL = 256_000_000_000L; // 2 x 128 GB (base 10)
    private static final long MULT = 2L;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        final String pkg = lpparam.packageName;
        if (!PKG_SETTINGS.equals(pkg) && !PKG_SECURITY.equals(pkg) && !PKG_CLEANER.equals(pkg)) {
            return;
        }
        XposedBridge.log(TAG + "loaded in " + pkg + " process=" + lpparam.processName);

        if (PKG_CLEANER.equals(pkg)) {
            // Pulizia -> Applicazioni (si apre da "Sicurezza -> Spazio d'archiviazione -> App e dati"):
            // storage totale/disponibile x2 + dimensioni per-app x2 (StorageStats).
            replaceLong("android.os.storage.StorageManager", lpparam.classLoader,
                    "getPrimaryStorageSize", FAKE_TOTAL);
            hookStorageStats(lpparam.classLoader);
            hookStorageStatsApp(lpparam.classLoader);
            return;
        }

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
            // Dettaglio Sicurezza: StorageDataManager.V() calcola
            //   Sistema = s() + i() - p() - h() - q() - n()
            // con s() = totale (finto 256 GB) e p() = totale reale di /data.
            // Raddoppiando tutti gli altri termini il Sistema diventa 2x (8,99 -> 17,98 GB)
            // invece di assorbire la differenza tra 256 GB finti e /data reale (137 GB).
            multiply("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader, "i");
            multiply("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader, "p");
            multiply("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader, "h");
            multiply("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader, "q");
            multiply("com.miui.optimizecenter.storage.AppSystemDataManager", lpparam.classLoader, "n");
            // Categorie file (Immagini, Audio, Video, APK, Documenti): il ViewModel ja.i copia
            // il valore reale dal bean y9.l0 in la.a; lo raddoppiamo qui.
            // APP_DATA e' gia' 2x a monte (hook StorageStats), SYSTEM e' gia' 2x (vedi sopra).
            if (!hookStorageCategories(lpparam.classLoader)) {
                hookStorageCategoriesOld(lpparam.classLoader);
            }
            // "File di sistema" (OTHER) = usato - somma categorie: va ricalcolato con le voci 2x
            // prima del rendering (altrimenti resta 0 perche' 137 GB + voci reali > usato).
            if (!hookStorageOther(lpparam.classLoader)) {
                hookStorageOtherOld(lpparam.classLoader);
            }
            // App e dati per-app: StorageStats.getDataBytes()/getAppAccurateBytes() x2,
            // cosi' App e dati = 2 x 5,33 GB e la lista app e' coerente.
            hookStorageStatsApp(lpparam.classLoader);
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

    /**
     * Sicurezza 11.2.1 (OS2.0.201.0.VPOEUXM): il ViewModel ia.i.x(x9.k0) copia il valore
     * reale del bean StorageItemInfo (f14034c/f14035d) nella StorageInfo ka.a.
     * Dopo la copia raddoppiamo le categorie gestite da scansione file
     * (APP_DATA e SYSTEM sono gia' 2x a monte).
     */
    private boolean hookStorageCategories(ClassLoader cl) {
        try {
            Class<?> l0Cls = XposedHelpers.findClass("x9.k0", cl);
            XposedHelpers.findAndHookMethod("ia.i", cl, "x", l0Cls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object l0 = param.args[0];
                        if (l0 == null) return;
                        String name = (String) XposedHelpers.callMethod(l0, "name");
                        String setter;
                        if ("PICTURE".equals(name)) setter = "u";
                        else if ("AUDIO".equals(name)) setter = "A";
                        else if ("VIDEO".equals(name)) setter = "z";
                        else if ("APK".equals(name)) setter = "p";
                        else if ("DOC".equals(name)) setter = "s";
                        else return; // APP_DATA/SYSTEM gia' 2x; OTHER ricalcolato a parte
                        Object laA = XposedHelpers.getObjectField(param.thisObject, "a");
                        if (laA == null) return;
                        Object info = XposedHelpers.callMethod(l0, "b");
                        long size = XposedHelpers.getLongField(info, "c");
                        long work = XposedHelpers.getLongField(info, "d");
                        if (size <= 0) return;
                        invokeLong2(laA, setter, size * MULT, work * MULT);
                        XposedBridge.log(TAG + "storage detail " + name + " " + size + " -> " + (size * MULT));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "storage detail category FAILED: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + "hooked ia.i.x (storage file categories x" + MULT + ")");
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook ia.i.x FAILED: " + t);
            return false;
        }
    }

    /** SecurityCenter 10.9.5 stock (dopo factory reset): stessi hook con i nomi offuscati vecchi. */
    private void hookStorageCategoriesOld(ClassLoader cl) {
        try {
            Class<?> l0Cls = XposedHelpers.findClass("y9.l0", cl);
            XposedHelpers.findAndHookMethod("ja.i", cl, "x", l0Cls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object l0 = param.args[0];
                        if (l0 == null) return;
                        String name = (String) XposedHelpers.callMethod(l0, "name");
                        String setter;
                        if ("PICTURE".equals(name)) setter = "u";
                        else if ("AUDIO".equals(name)) setter = "A";
                        else if ("VIDEO".equals(name)) setter = "z";
                        else if ("APK".equals(name)) setter = "p";
                        else if ("DOC".equals(name)) setter = "s";
                        else return;
                        Object laA = XposedHelpers.getObjectField(param.thisObject, "a");
                        if (laA == null) return;
                        Object info = XposedHelpers.callMethod(l0, "a");
                        long size = XposedHelpers.getLongField(info, "c");
                        long work = XposedHelpers.getLongField(info, "d");
                        if (size <= 0) return;
                        invokeLong2(laA, setter, size * MULT, work * MULT);
                        XposedBridge.log(TAG + "storage detail(old) " + name + " " + size + " -> " + (size * MULT));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "storage detail(old) category FAILED: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + "hooked ja.i.x (old storage file categories x" + MULT + ")");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook ja.i.x (old) FAILED: " + t);
        }
    }

    /**
     * StorageViewGroup.l(ka.a) e' il punto in cui la StorageInfo viene passata al grafico
     * (StorageColumnView) e alla lista. Qui ricalcoliamo "File di sistema" (OTHER) come
     * usato - somma delle categorie (tutte gia' 2x): usato = s() - f() = 53,74 GB.
     */
    private boolean hookStorageOther(final ClassLoader cl) {
        try {
            Class<?> laACls = XposedHelpers.findClass("ka.a", cl);
            XposedHelpers.findAndHookMethod("com.miui.optimizecenter.widget.storage.StorageViewGroup", cl,
                    "l", laACls, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object laA = param.args[0];
                                if (laA == null) return;
                                Object ctx = XposedHelpers.callMethod(param.thisObject, "getContext");
                                Class<?> asdm = XposedHelpers.findClass("com.miui.optimizecenter.storage.AppSystemDataManager", cl);
                                Object mgr = XposedHelpers.callStaticMethod(asdm, "k", ctx);
                                long total = (Long) XposedHelpers.callMethod(mgr, "s");
                                long avail = (Long) XposedHelpers.callMethod(mgr, "f");
                                long used = Math.max(0L, total - avail);
                                long sum = sumLong(laA, "k")   // Sistema
                                        + sumLong(laA, "b")    // App e dati
                                        + sumLong(laA, "f")    // Immagini
                                        + sumLong(laA, "o")    // Audio
                                        + sumLong(laA, "n")    // Video
                                        + sumLong(laA, "a")    // APK
                                        + sumLong(laA, "d");   // Documenti
                                long other = Math.max(0L, used - sum);
                                invokeLong1(laA, "w", other);
                                XposedBridge.log(TAG + "storage detail OTHER " + other + " (used=" + used + " sum=" + sum + ")");
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + "storage detail OTHER FAILED: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + "hooked StorageViewGroup.l (storage OTHER recalc)");
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook StorageViewGroup.l FAILED: " + t);
            return false;
        }
    }

    /** SecurityCenter 10.9.5 stock (dopo factory reset): ricalcolo OTHER su la.a. */
    private void hookStorageOtherOld(final ClassLoader cl) {
        try {
            Class<?> laACls = XposedHelpers.findClass("la.a", cl);
            XposedHelpers.findAndHookMethod("com.miui.optimizecenter.widget.storage.StorageViewGroup", cl,
                    "l", laACls, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object laA = param.args[0];
                                if (laA == null) return;
                                Object ctx = XposedHelpers.callMethod(param.thisObject, "getContext");
                                Class<?> asdm = XposedHelpers.findClass("com.miui.optimizecenter.storage.AppSystemDataManager", cl);
                                Object mgr = XposedHelpers.callStaticMethod(asdm, "k", ctx);
                                long total = (Long) XposedHelpers.callMethod(mgr, "s");
                                long avail = (Long) XposedHelpers.callMethod(mgr, "f");
                                long used = Math.max(0L, total - avail);
                                long sum = sumLong(laA, "k")
                                        + sumLong(laA, "b")
                                        + sumLong(laA, "f")
                                        + sumLong(laA, "o")
                                        + sumLong(laA, "n")
                                        + sumLong(laA, "a")
                                        + sumLong(laA, "d");
                                long other = Math.max(0L, used - sum);
                                invokeLong1(laA, "w", other);
                                XposedBridge.log(TAG + "storage detail(old) OTHER " + other + " (used=" + used + " sum=" + sum + ")");
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + "storage detail(old) OTHER FAILED: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + "hooked StorageViewGroup.l (old storage OTHER recalc)");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook StorageViewGroup.l (old) FAILED: " + t);
        }
    }

    private static long sumLong(Object obj, String getter) {
        try {
            Object v = XposedHelpers.callMethod(obj, getter);
            return v instanceof Long ? (Long) v : 0L;
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static void invokeLong1(Object obj, String method, long a) {
        try {
            java.lang.reflect.Method m = obj.getClass().getMethod(method, long.class);
            m.invoke(obj, a);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "invokeLong1 " + method + " FAILED: " + t);
        }
    }

    private static void invokeLong2(Object obj, String method, long a, long b) {
        try {
            java.lang.reflect.Method m = obj.getClass().getMethod(method, long.class, long.class);
            m.invoke(obj, a, b);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "invokeLong2 " + method + " FAILED: " + t);
        }
    }

    /** App e dati per-app: raddoppia i byte di dati/app restituiti da StorageStats. */
    private void hookStorageStatsApp(ClassLoader cl) {
        String[] methods = new String[]{"getDataBytes", "getAppAccurateBytes", "getAppBytes"};
        for (final String m : methods) {
            try {
                XposedHelpers.findAndHookMethod("android.app.usage.StorageStats", cl, m, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        Object r = param.getResult();
                        if (r instanceof Long) {
                            long v = (Long) r;
                            if (v > 0) param.setResult(v * MULT);
                        }
                    }
                });
                XposedBridge.log(TAG + "hooked StorageStats." + m + " x" + MULT);
            } catch (Throwable t) {
                XposedBridge.log(TAG + "hook StorageStats." + m + " FAILED: " + t);
            }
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
