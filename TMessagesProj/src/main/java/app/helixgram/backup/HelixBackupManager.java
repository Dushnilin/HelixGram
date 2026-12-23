package app.helixgram.backup;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import app.helixgram.HelixConfig;
import app.helixgram.qol.HelixBookmarkStore;
import app.helixgram.qol.QuickReplyStore;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.llm.LlmConfig;
import tw.nekomimi.nekogram.llm.preset.PresetRegistry;
import xyz.nextalone.nagram.NaConfig;

public final class HelixBackupManager {

    public static final class ImportReport {
        public int settingsCount;
        public int notesCount;
        public int vaultCount;
        public int bookmarksCount;
        public int snippetsCount;
        public int filtersCount;
    }

    private static final String FORMAT_ID = "helixbackup";
    private static final int FORMAT_VERSION = 1;
    private static final String KDF_NAME = "pbkdf2-hmac-sha256";
    private static final String CIPHER_NAME = "aes-256-gcm";
    private static final int PBKDF2_ITERATIONS = 120_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int KEY_BITS = 256;
    private static final int GCM_TAG_BITS = 128;
    private static final int MAX_BACKUP_BYTES = 16 * 1024 * 1024;

    private HelixBackupManager() {
    }

    public static File exportBackup(Context ctx, String password, boolean includeSecrets) throws Exception {
        if (ctx == null) {
            throw new IllegalArgumentException("Context is required");
        }
        if (password == null || password.length() < 4) {
            throw new IllegalArgumentException("Пароль должен содержать минимум 4 символа");
        }

        HelixConfig.ensureLoaded();
        JSONObject inner = buildInnerPayload(includeSecrets);
        byte[] plaintext = inner.toString().getBytes(StandardCharsets.UTF_8);

        SecureRandom rng = new SecureRandom();
        byte[] salt = new byte[SALT_BYTES];
        byte[] iv = new byte[IV_BYTES];
        rng.nextBytes(salt);
        rng.nextBytes(iv);

        byte[] keyBytes = deriveKey(password, salt, PBKDF2_ITERATIONS);
        byte[] ciphertext;
        try {
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            ciphertext = cipher.doFinal(plaintext);
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }

        SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        JSONObject outer = new JSONObject();
        outer.put("format", FORMAT_ID);
        outer.put("version", FORMAT_VERSION);
        outer.put("source", "android");
        outer.put("created_at", isoFormat.format(new Date()));
        outer.put("kdf", KDF_NAME);
        outer.put("iterations", PBKDF2_ITERATIONS);
        outer.put("salt", Base64.encodeToString(salt, Base64.NO_WRAP));
        outer.put("cipher", CIPHER_NAME);
        outer.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
        outer.put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP));

        byte[] containerBytes = outer.toString(2).getBytes(StandardCharsets.UTF_8);
        String fileName = "HelixGram_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".helixbackup";

        File localCopy = saveLocalCopy(ctx, fileName, containerBytes);
        saveToDownloads(ctx, fileName, containerBytes);
        return localCopy;
    }

    public static ImportReport importBackup(Context ctx, InputStream in, String password) throws Exception {
        if (ctx == null || in == null) {
            throw new IllegalArgumentException("Context and InputStream are required");
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Введите пароль");
        }

        byte[] rawBytes = readBounded(in, MAX_BACKUP_BYTES);
        String rawJson = new String(rawBytes, StandardCharsets.UTF_8);
        JSONObject outer = new JSONObject(rawJson);

        String format = outer.optString("format", "");
        if (!FORMAT_ID.equals(format)) {
            throw new IllegalArgumentException("Неверный формат файла резервной копии");
        }
        int version = outer.optInt("version", 0);
        if (version != FORMAT_VERSION) {
            throw new IllegalArgumentException("Неподдерживаемая версия контейнера: " + version);
        }
        String kdf = outer.optString("kdf", KDF_NAME);
        if (!KDF_NAME.equalsIgnoreCase(kdf)) {
            throw new IllegalArgumentException("Неподдерживаемый KDF: " + kdf);
        }
        String cipherName = outer.optString("cipher", CIPHER_NAME);
        if (!CIPHER_NAME.equalsIgnoreCase(cipherName)) {
            throw new IllegalArgumentException("Неподдерживаемый шифр: " + cipherName);
        }

        int iterations = outer.optInt("iterations", PBKDF2_ITERATIONS);
        if (iterations < 1000 || iterations > 5_000_000) {
            throw new IllegalArgumentException("Недопустимое число итераций KDF");
        }

        byte[] salt = Base64.decode(outer.getString("salt"), Base64.DEFAULT);
        byte[] iv = Base64.decode(outer.getString("iv"), Base64.DEFAULT);
        byte[] ciphertext = Base64.decode(outer.getString("ciphertext"), Base64.DEFAULT);

        byte[] keyBytes = deriveKey(password, salt, iterations);
        byte[] plaintext;
        try {
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "AES");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            plaintext = cipher.doFinal(ciphertext);
        } finally {
            Arrays.fill(keyBytes, (byte) 0);
        }

        JSONObject inner = new JSONObject(new String(plaintext, StandardCharsets.UTF_8));
        return applyInnerPayload(inner);
    }

    private static JSONObject buildInnerPayload(boolean includeSecrets) throws Exception {
        JSONObject inner = new JSONObject();

        // 1. settings
        JSONObject settingsObj = new JSONObject();
        List<ConfigItem> items = HelixConfig.getAllItems();
        for (int i = 0; i < items.size(); i++) {
            ConfigItem item = items.get(i);
            if (!includeSecrets && isSecretKey(item.key)) {
                continue;
            }
            if (item.type == ConfigItem.configTypeBool) {
                settingsObj.put(item.key, item.Bool());
            } else if (item.type == ConfigItem.configTypeInt) {
                settingsObj.put(item.key, item.Int());
            } else if (item.type == ConfigItem.configTypeString) {
                settingsObj.put(item.key, item.String());
            }
        }
        inner.put("settings", settingsObj);

        // 2. ai_secrets (optional)
        if (includeSecrets) {
            int preset = NaConfig.INSTANCE.getLlmProviderPreset().Int();
            JSONObject aiSecrets = new JSONObject();
            aiSecrets.put("whisper_api_key", HelixConfig.whisperApiKey.String());
            aiSecrets.put("llm_preset", preset);
            aiSecrets.put("llm_base_url", LlmConfig.INSTANCE.getEffectiveBaseUrl(preset));
            aiSecrets.put("llm_model", LlmConfig.INSTANCE.getEffectiveModelName(preset));
            aiSecrets.put("llm_api_key", LlmConfig.INSTANCE.getApiKeyConfigItem(preset).String());
            inner.put("ai_secrets", aiSecrets);
        }

        // 3. notes
        JSONObject notesObj = new JSONObject();
        Map<Long, String> notes = HelixConfig.getAllNotes();
        for (Map.Entry<Long, String> entry : notes.entrySet()) {
            notesObj.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        inner.put("notes", notesObj);

        // 4. vault_dialogs
        JSONArray vaultArr = new JSONArray();
        Set<Long> hiddenDialogs = HelixConfig.getHiddenDialogIds();
        for (Long dialogId : hiddenDialogs) {
            vaultArr.put(dialogId);
        }
        inner.put("vault_dialogs", vaultArr);

        // 5. ad_filters
        inner.put("ad_filters", parseJsonArrayOrEmpty(HelixConfig.channelAdFilterRulesJson.String()));

        // 6. per_chat_ghost
        inner.put("per_chat_ghost", parseJsonObjectOrEmpty(HelixConfig.perChatGhostRulesJson.String()));

        // 7. quick_replies
        inner.put("quick_replies", QuickReplyStore.exportToJson());

        // 8. bookmarks
        inner.put("bookmarks", HelixBookmarkStore.exportAllToJson());

        // 9. archive_schedule
        inner.put("archive_schedule", parseJsonArrayOrEmpty(HelixConfig.archiveScheduleJson.String()));

        return inner;
    }

    private static ImportReport applyInnerPayload(JSONObject inner) {
        ImportReport report = new ImportReport();
        HelixConfig.ensureLoaded();

        SharedPreferences prefs = HelixConfig.getPreferences();
        Map<String, Integer> configTypes = HelixConfig.getConfigTypes();

        JSONObject settingsObj = inner.optJSONObject("settings");
        if (settingsObj != null && prefs != null) {
            SharedPreferences.Editor editor = prefs.edit();
            Iterator<String> keys = settingsObj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Integer type = configTypes.get(key);
                if (type == null) {
                    continue;
                }
                Object val = settingsObj.opt(key);
                if (val == null || val == JSONObject.NULL) {
                    continue;
                }
                if (type == ConfigItem.configTypeBool) {
                    if (val instanceof Boolean) {
                        editor.putBoolean(key, (Boolean) val);
                        report.settingsCount++;
                    } else if (val instanceof String) {
                        editor.putBoolean(key, Boolean.parseBoolean((String) val));
                        report.settingsCount++;
                    }
                } else if (type == ConfigItem.configTypeInt) {
                    if (val instanceof Number) {
                        editor.putInt(key, ((Number) val).intValue());
                        report.settingsCount++;
                    } else if (val instanceof String) {
                        try {
                            editor.putInt(key, Integer.parseInt(((String) val).trim()));
                            report.settingsCount++;
                        } catch (NumberFormatException ignored) {
                        }
                    }
                } else if (type == ConfigItem.configTypeString) {
                    editor.putString(key, String.valueOf(val));
                    report.settingsCount++;
                }
            }
            editor.commit();
            HelixConfig.reload();
        }

        JSONObject aiSecrets = inner.optJSONObject("ai_secrets");
        if (aiSecrets != null) {
            if (aiSecrets.has("whisper_api_key")) {
                String whisperKey = aiSecrets.optString("whisper_api_key", "");
                if (!TextUtils.isEmpty(whisperKey)) {
                    HelixConfig.whisperApiKey.setConfigString(whisperKey);
                }
            }
            if (aiSecrets.has("llm_preset")) {
                int preset = aiSecrets.optInt("llm_preset", NaConfig.INSTANCE.getLlmProviderPreset().Int());
                NaConfig.INSTANCE.getLlmProviderPreset().setConfigInt(preset);

                String baseUrl = aiSecrets.optString("llm_base_url", "");
                if (preset == PresetRegistry.CUSTOM && !TextUtils.isEmpty(baseUrl)) {
                    LlmConfig.INSTANCE.setSavedCustomBaseUrl(baseUrl);
                }
                String model = aiSecrets.optString("llm_model", "");
                if (!TextUtils.isEmpty(model)) {
                    LlmConfig.INSTANCE.setSavedModelName(preset, model);
                }
                String apiKey = aiSecrets.optString("llm_api_key", "");
                if (!TextUtils.isEmpty(apiKey)) {
                    LlmConfig.INSTANCE.getApiKeyConfigItem(preset).setConfigString(apiKey);
                }
            }
        }

        JSONObject notesObj = inner.optJSONObject("notes");
        if (notesObj != null) {
            Iterator<String> noteKeys = notesObj.keys();
            while (noteKeys.hasNext()) {
                String key = noteKeys.next();
                try {
                    long dialogId = Long.parseLong(key);
                    String note = notesObj.optString(key, "");
                    if (!TextUtils.isEmpty(note)) {
                        HelixConfig.setNote(dialogId, note);
                        report.notesCount++;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }

        JSONArray vaultArr = inner.optJSONArray("vault_dialogs");
        if (vaultArr != null) {
            for (int i = 0; i < vaultArr.length(); i++) {
                long dialogId = vaultArr.optLong(i, 0L);
                if (dialogId != 0L) {
                    HelixConfig.setDialogHidden(dialogId, true);
                    report.vaultCount++;
                }
            }
        }

        JSONArray adFiltersArr = inner.optJSONArray("ad_filters");
        if (adFiltersArr != null) {
            HelixConfig.channelAdFilterRulesJson.setConfigString(
                    adFiltersArr.length() > 0 ? adFiltersArr.toString() : ""
            );
            report.filtersCount += adFiltersArr.length();
        }

        JSONObject ghostObj = inner.optJSONObject("per_chat_ghost");
        if (ghostObj != null) {
            HelixConfig.perChatGhostRulesJson.setConfigString(
                    ghostObj.length() > 0 ? ghostObj.toString() : ""
            );
            report.filtersCount += ghostObj.length();
        }

        JSONArray quickRepliesArr = inner.optJSONArray("quick_replies");
        if (quickRepliesArr != null) {
            report.snippetsCount = QuickReplyStore.importFromJson(quickRepliesArr);
        }

        JSONArray bookmarksArr = inner.optJSONArray("bookmarks");
        if (bookmarksArr != null) {
            report.bookmarksCount = HelixBookmarkStore.importFromJson(bookmarksArr);
        }

        JSONArray archiveScheduleArr = inner.optJSONArray("archive_schedule");
        if (archiveScheduleArr != null) {
            HelixConfig.archiveScheduleJson.setConfigString(
                    archiveScheduleArr.length() > 0 ? archiveScheduleArr.toString() : ""
            );
        }

        HelixConfig.reload();
        return report;
    }

    private static boolean isSecretKey(String key) {
        return HelixConfig.whisperApiKey.key.equals(key)
                || HelixConfig.hiddenVaultPin.key.equals(key)
                || HelixConfig.duressPinHash.key.equals(key)
                || HelixConfig.duressPinSalt.key.equals(key);
    }

    private static byte[] deriveKey(String password, byte[] salt, int iterations) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return factory.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private static JSONArray parseJsonArrayOrEmpty(String raw) {
        if (!TextUtils.isEmpty(raw)) {
            try {
                return new JSONArray(raw);
            } catch (Exception ignored) {
            }
        }
        return new JSONArray();
    }

    private static JSONObject parseJsonObjectOrEmpty(String raw) {
        if (!TextUtils.isEmpty(raw)) {
            try {
                return new JSONObject(raw);
            } catch (Exception ignored) {
            }
        }
        return new JSONObject();
    }

    private static File saveLocalCopy(Context ctx, String fileName, byte[] data) throws IOException {
        File dir = ctx.getExternalFilesDir("Backups");
        if (dir == null) {
            dir = new File(ctx.getFilesDir(), "Backups");
        }
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Не удалось создать папку резервных копий: " + dir.getAbsolutePath());
        }
        File outFile = new File(dir, fileName);
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            fos.write(data);
            fos.flush();
        }
        return outFile;
    }

    private static void saveToDownloads(Context ctx, String fileName, byte[] data) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentResolver resolver = ctx.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + File.separator + "HelixGram" + File.separator + "Backups" + File.separator);
                cv.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
                if (uri != null) {
                    try (OutputStream out = resolver.openOutputStream(uri)) {
                        if (out != null) {
                            out.write(data);
                            out.flush();
                        }
                    } catch (Exception e) {
                        try {
                            resolver.delete(uri, null, null);
                        } catch (Exception ignored) {
                        }
                        throw e;
                    }
                    ContentValues publish = new ContentValues();
                    publish.put(MediaStore.Downloads.IS_PENDING, 0);
                    resolver.update(uri, publish, null, null);
                }
            } catch (Throwable t) {
                FileLog.e("HelixBackupManager MediaStore export failed", t);
            }
        } else {
            try {
                File dir = new File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "HelixGram/Backups"
                );
                if (!dir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                }
                File dest = new File(dir, fileName);
                try (FileOutputStream fos = new FileOutputStream(dest)) {
                    fos.write(data);
                    fos.flush();
                }
            } catch (Throwable t) {
                FileLog.e("HelixBackupManager legacy Downloads export failed", t);
            }
        }
    }

    private static byte[] readBounded(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("Файл резервной копии слишком большой");
            }
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }
}
