package app.helixgram.ai;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.Utilities;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

import app.helixgram.HelixConfig;

public final class HelixLiveTranslator {

    private static volatile TranslateCacheDbHelper dbHelper;

    private HelixLiveTranslator() {
    }

    public static boolean isEnabled() {
        HelixConfig.ensureLoaded();
        return HelixConfig.aiLiveTranslateEnabled.Bool() && HelixAiClient.isConfigured();
    }

    public static String getTargetLanguage() {
        HelixConfig.ensureLoaded();
        String configured = HelixConfig.aiLiveTranslateTargetLang.String().trim();
        if (!TextUtils.isEmpty(configured)) {
            return configured;
        }
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        String lang = locale != null ? locale.getLanguage() : null;
        return !TextUtils.isEmpty(lang) ? lang : "en";
    }

    public static String getCached(String text, String targetLang) {
        if (TextUtils.isEmpty(text)) {
            return null;
        }
        TranslateCacheDbHelper helper = getHelper();
        if (helper == null) {
            return null;
        }
        String resolvedLang = resolveLang(targetLang);
        String key = computeCacheKey(resolvedLang, text);
        try (Cursor cursor = helper.getReadableDatabase().query(
                TranslateCacheDbHelper.TABLE_NAME,
                new String[]{TranslateCacheDbHelper.COL_TRANSLATED},
                TranslateCacheDbHelper.COL_KEY + " = ?",
                new String[]{key},
                null,
                null,
                null
        )) {
            if (cursor != null && cursor.moveToFirst()) {
                String value = cursor.getString(0);
                return TextUtils.isEmpty(value) ? null : value;
            }
        } catch (Throwable t) {
            FileLog.e("HelixLiveTranslator getCached error", t);
        }
        return null;
    }

    public static void translateAsync(
            String text,
            String targetLang,
            Utilities.Callback2<String, String> callback
    ) {
        if (callback == null) {
            return;
        }
        if (TextUtils.isEmpty(text) || text.trim().isEmpty()) {
            AndroidUtilities.runOnUIThread(() -> callback.run(text != null ? text : "", null));
            return;
        }

        final String resolvedLang = resolveLang(targetLang);
        Utilities.globalQueue.postRunnable(() -> {
            String cached = getCached(text, resolvedLang);
            if (!TextUtils.isEmpty(cached)) {
                AndroidUtilities.runOnUIThread(() -> callback.run(cached, null));
                return;
            }

            String systemPrompt = "You are a precise translator. Translate the user's message into language '"
                    + resolvedLang
                    + "'. Preserve formatting, line breaks, emojis, URLs, and @mentions. "
                    + "Output only the translated text with no quotes or extra commentary.";

            HelixAiClient.completeAsync(systemPrompt, text, (result, error) -> {
                if (!TextUtils.isEmpty(result) && TextUtils.isEmpty(error)) {
                    Utilities.globalQueue.postRunnable(() -> putCached(resolvedLang, text, result));
                    callback.run(result, null);
                } else {
                    callback.run(null, error);
                }
            });
        });
    }

    public static void clearCache() {
        TranslateCacheDbHelper helper = getHelper();
        if (helper == null) {
            return;
        }
        try {
            helper.getWritableDatabase().delete(TranslateCacheDbHelper.TABLE_NAME, null, null);
        } catch (Throwable t) {
            FileLog.e("HelixLiveTranslator clearCache error", t);
        }
    }

    private static String resolveLang(String targetLang) {
        String lang = !TextUtils.isEmpty(targetLang) ? targetLang.trim() : getTargetLanguage();
        return TextUtils.isEmpty(lang) ? "en" : lang.toLowerCase(Locale.ROOT);
    }

    private static void putCached(String targetLang, String sourceText, String translated) {
        TranslateCacheDbHelper helper = getHelper();
        if (helper == null || TextUtils.isEmpty(translated)) {
            return;
        }
        try {
            ContentValues cv = new ContentValues();
            cv.put(TranslateCacheDbHelper.COL_KEY, computeCacheKey(targetLang, sourceText));
            cv.put(TranslateCacheDbHelper.COL_TRANSLATED, translated);
            cv.put(TranslateCacheDbHelper.COL_TARGET_LANG, targetLang);
            cv.put(TranslateCacheDbHelper.COL_UPDATED_AT, System.currentTimeMillis());
            helper.getWritableDatabase().insertWithOnConflict(
                    TranslateCacheDbHelper.TABLE_NAME,
                    null,
                    cv,
                    SQLiteDatabase.CONFLICT_REPLACE
            );
        } catch (Throwable t) {
            FileLog.e("HelixLiveTranslator putCached error", t);
        }
    }

    private static String computeCacheKey(String targetLang, String text) {
        String input = targetLang + "|" + text;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            return String.valueOf(input.hashCode());
        }
    }

    private static TranslateCacheDbHelper getHelper() {
        TranslateCacheDbHelper existing = dbHelper;
        if (existing != null) {
            return existing;
        }
        synchronized (HelixLiveTranslator.class) {
            if (dbHelper == null && ApplicationLoader.applicationContext != null) {
                dbHelper = new TranslateCacheDbHelper(ApplicationLoader.applicationContext);
            }
            return dbHelper;
        }
    }

    private static final class TranslateCacheDbHelper extends SQLiteOpenHelper {
        private static final String DB_NAME = "helix_translate_cache.db";
        private static final int DB_VERSION = 1;
        private static final String TABLE_NAME = "translations";
        private static final String COL_KEY = "cache_key";
        private static final String COL_TRANSLATED = "translated";
        private static final String COL_TARGET_LANG = "target_lang";
        private static final String COL_UPDATED_AT = "updated_at";

        TranslateCacheDbHelper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " ("
                    + COL_KEY + " TEXT PRIMARY KEY, "
                    + COL_TRANSLATED + " TEXT, "
                    + COL_TARGET_LANG + " TEXT, "
                    + COL_UPDATED_AT + " INTEGER)");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
            onCreate(db);
        }
    }
}
