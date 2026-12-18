package it.fake256.xiaomi;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * Registra il modulo nella configurazione di Vector senza installare alcuna app:
 * aggiunge/aggiorna la riga in modules (con apk_path del file montato dal modulo Magisk)
 * e le righe di scope per Settings, Sicurezza e Pulizia.
 * Eseguibile con app_process:
 *   CLASSPATH=... app_process /system/bin --nice-name=DbSetup it.fake256.xiaomi.DbSetup <apk_path>
 */
public class DbSetup {
    private static final String DB = "/data/adb/lspd/config/modules_config.db";
    private static final String MODULE = "com.miui.devicestats";
    private static final String OLD_MODULE = "it.fake256.xiaomi";
    private static final String[] SCOPE = {
            "com.android.settings", "com.miui.securitycenter", "com.miui.cleaner"
    };

    public static void main(String[] args) {
        String apk = args.length > 0 ? args[0] : "/system/etc/cosmetica/module.apk";
        SQLiteDatabase db = SQLiteDatabase.openDatabase(DB, null, SQLiteDatabase.OPEN_READWRITE);
        try {
            // Rimuove l'eventuale modulo del vecchio package di test.
            db.delete("modules", "module_pkg_name = ?", new String[]{OLD_MODULE});

            long mid = -1;
            Cursor c = db.rawQuery("SELECT mid FROM modules WHERE module_pkg_name = ?", new String[]{MODULE});
            if (c.moveToFirst()) mid = c.getLong(0);
            c.close();

            ContentValues cv = new ContentValues();
            cv.put("module_pkg_name", MODULE);
            cv.put("apk_path", apk);
            cv.put("enabled", 1);
            if (mid >= 0) {
                db.update("modules", cv, "module_pkg_name = ?", new String[]{MODULE});
            } else {
                db.insertOrThrow("modules", null, cv);
                c = db.rawQuery("SELECT mid FROM modules WHERE module_pkg_name = ?", new String[]{MODULE});
                if (c.moveToFirst()) mid = c.getLong(0);
                c.close();
            }

            if (mid >= 0) {
                for (String app : SCOPE) {
                    ContentValues s = new ContentValues();
                    s.put("mid", mid);
                    s.put("app_pkg_name", app);
                    s.put("user_id", 0);
                    db.insertWithOnConflict("scope", null, s, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            System.out.println("FAKE256 DbSetup ok mid=" + mid + " apk=" + apk);
        } finally {
            db.close();
        }
    }
}
