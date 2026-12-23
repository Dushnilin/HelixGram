package app.helixgram.voice;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import app.helixgram.HelixConfig;
import app.helixgram.freedom.SmartForwardHelper;
import tw.nekomimi.nekogram.helpers.MessageHelper;
import tw.nekomimi.nekogram.llm.LlmConfig;
import xyz.nextalone.nagram.NaConfig;

public final class HelixWhisperTranscriber {

    private static final String GROQ_URL = "https://api.groq.com/openai/v1/audio/transcriptions";
    private static final String GROQ_MODEL = "whisper-large-v3-turbo";
    private static final String OPENAI_URL = "https://api.openai.com/openai/v1/audio/transcriptions";
    private static final String OPENAI_MODEL = "whisper-1";

    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    private static volatile CacheDbHelper cacheDbHelper;

    private HelixWhisperTranscriber() {
    }

    public static boolean isAvailable() {
        HelixConfig.ensureLoaded();
        return HelixConfig.whisperTranscribeEnabled.Bool() && !TextUtils.isEmpty(resolveApiKey());
    }

    public static String resolveApiKey() {
        HelixConfig.ensureLoaded();
        String explicitKey = HelixConfig.whisperApiKey.String().trim();
        if (!TextUtils.isEmpty(explicitKey)) {
            return explicitKey;
        }
        String llmKey = LlmConfig.INSTANCE.getFirstApiKey(NaConfig.INSTANCE.getLlmProviderPreset().Int());
        return llmKey != null ? llmKey.trim() : "";
    }

    public static String getCached(int account, long dialogId, int msgId) {
        CacheDbHelper helper = getCacheHelper();
        if (helper == null) {
            return null;
        }
        String key = buildCacheKey(account, dialogId, msgId);
        try (Cursor cursor = helper.getReadableDatabase().query(
                CacheDbHelper.TABLE_NAME,
                new String[]{CacheDbHelper.COL_TEXT},
                CacheDbHelper.COL_KEY + " = ?",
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
            FileLog.e("HelixWhisperTranscriber getCached error", t);
        }
        return null;
    }

    public static void transcribeMessage(
            int account,
            MessageObject messageObject,
            Utilities.Callback2<String, String> callback
    ) {
        if (callback == null) {
            return;
        }
        if (messageObject == null || messageObject.messageOwner == null) {
            AndroidUtilities.runOnUIThread(() ->
                    callback.run(null, LocaleController.formatString(R.string.HelixWhisperFailed, "Invalid message"))
            );
            return;
        }

        long dialogId = messageObject.getDialogId();
        int msgId = messageObject.getId();
        String cached = getCached(account, dialogId, msgId);
        if (!TextUtils.isEmpty(cached)) {
            AndroidUtilities.runOnUIThread(() -> callback.run(cached, null));
            return;
        }

        Utilities.globalQueue.postRunnable(() -> {
            File tempAudioFile = null;
            try {
                String apiKey = resolveApiKey();
                if (TextUtils.isEmpty(apiKey)) {
                    postError(callback, LocaleController.getString(R.string.HelixWhisperNotConfigured));
                    return;
                }

                File mediaFile = resolveOrDownloadFile(account, messageObject);
                if (mediaFile == null || !mediaFile.exists() || mediaFile.length() == 0) {
                    postError(callback, "Media file is not available");
                    return;
                }

                File uploadFile = mediaFile;
                String lowerName = mediaFile.getName().toLowerCase(Locale.ROOT);
                if (messageObject.isRoundVideo() || lowerName.endsWith(".mp4")) {
                    File cacheDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
                    if (cacheDir != null && !cacheDir.exists()) {
                        cacheDir.mkdirs();
                    }
                    tempAudioFile = File.createTempFile("whisper_", ".m4a", cacheDir);
                    extractAudioTrack(mediaFile.getAbsolutePath(), tempAudioFile.getAbsolutePath());
                    if (tempAudioFile.exists() && tempAudioFile.length() > 0) {
                        uploadFile = tempAudioFile;
                    }
                }

                HelixConfig.ensureLoaded();
                String endpoint = HelixConfig.whisperBaseUrl.String().trim();
                if (TextUtils.isEmpty(endpoint)) {
                    endpoint = GROQ_URL;
                }
                String model = HelixConfig.whisperModel.String().trim();
                if (TextUtils.isEmpty(model)) {
                    model = GROQ_MODEL;
                }

                String transcript = uploadForTranscription(endpoint, apiKey, model, uploadFile);
                if (TextUtils.isEmpty(transcript)) {
                    postError(callback, "Empty transcription response");
                    return;
                }

                putCached(account, dialogId, msgId, transcript);
                AndroidUtilities.runOnUIThread(() -> callback.run(transcript, null));
            } catch (Throwable t) {
                FileLog.e("HelixWhisperTranscriber transcribe error", t);
                String reason = !TextUtils.isEmpty(t.getMessage()) ? t.getMessage() : t.getClass().getSimpleName();
                postError(callback, reason);
            } finally {
                if (tempAudioFile != null && tempAudioFile.exists()) {
                    tempAudioFile.delete();
                }
            }
        });
    }

    public static void showSettingsDialog(Context ctx, Theme.ResourcesProvider rp) {
        if (ctx == null) {
            return;
        }
        HelixConfig.ensureLoaded();

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(8), dp(22), dp(4));

        TextView presetLabel = new TextView(ctx);
        presetLabel.setText(LocaleController.getString(R.string.HelixWhisperPreset));
        presetLabel.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, rp));
        presetLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        root.addView(presetLabel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

        LinearLayout presetRow = new LinearLayout(ctx);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(presetRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        EditTextBoldCursor urlEdit = createField(
                ctx, rp, HelixConfig.whisperBaseUrl.String(),
                LocaleController.getString(R.string.HelixWhisperEndpointHint),
                EditorInfo.IME_ACTION_NEXT
        );
        EditTextBoldCursor keyEdit = createField(
                ctx, rp, HelixConfig.whisperApiKey.String(),
                LocaleController.getString(R.string.HelixWhisperApiKeyHint),
                EditorInfo.IME_ACTION_NEXT
        );
        EditTextBoldCursor modelEdit = createField(
                ctx, rp, HelixConfig.whisperModel.String(),
                LocaleController.getString(R.string.HelixWhisperModelHint),
                EditorInfo.IME_ACTION_DONE
        );

        TextView groqBtn = createPresetChip(ctx, rp, "Groq Whisper", v -> {
            urlEdit.setText(GROQ_URL);
            modelEdit.setText(GROQ_MODEL);
        });
        TextView openaiBtn = createPresetChip(ctx, rp, "OpenAI Whisper", v -> {
            urlEdit.setText(OPENAI_URL);
            modelEdit.setText(OPENAI_MODEL);
        });
        presetRow.addView(groqBtn, LayoutHelper.createLinear(0, 36, 1.0f, 0, 0, 6, 0));
        presetRow.addView(openaiBtn, LayoutHelper.createLinear(0, 36, 1.0f, 6, 0, 0, 0));

        root.addView(urlEdit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        root.addView(keyEdit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        root.addView(modelEdit, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(LocaleController.getString(R.string.HelixWhisperSettings));
        builder.setView(root);
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(LocaleController.getString(R.string.Save), (dialog, which) -> {
            String url = urlEdit.getText() != null ? urlEdit.getText().toString().trim() : "";
            String key = keyEdit.getText() != null ? keyEdit.getText().toString().trim() : "";
            String model = modelEdit.getText() != null ? modelEdit.getText().toString().trim() : "";
            HelixConfig.whisperBaseUrl.setConfigString(TextUtils.isEmpty(url) ? GROQ_URL : url);
            HelixConfig.whisperApiKey.setConfigString(key);
            HelixConfig.whisperModel.setConfigString(TextUtils.isEmpty(model) ? GROQ_MODEL : model);
            Toast.makeText(ctx, LocaleController.getString(R.string.HelixWhisperSaved), Toast.LENGTH_SHORT).show();
        });
        builder.show();
    }

    private static EditTextBoldCursor createField(
            Context ctx,
            Theme.ResourcesProvider rp,
            String value,
            String hint,
            int imeOptions
    ) {
        EditTextBoldCursor edit = new EditTextBoldCursor(ctx) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(dp(56), View.MeasureSpec.EXACTLY));
            }
        };
        edit.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        edit.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        edit.setHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, rp));
        edit.setHeaderHintColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, rp));
        edit.setSingleLine(true);
        edit.setFocusable(true);
        edit.setTransformHintToHeader(true);
        edit.setLineColors(
                Theme.getColor(Theme.key_windowBackgroundWhiteInputField, rp),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated, rp),
                Theme.getColor(Theme.key_text_RedRegular, rp)
        );
        edit.setBackground(null);
        edit.setPadding(0, 0, 0, 0);
        edit.setText(value != null ? value : "");
        edit.setHintText(hint);
        edit.setImeOptions(imeOptions);
        return edit;
    }

    private static TextView createPresetChip(
            Context ctx,
            Theme.ResourcesProvider rp,
            String label,
            View.OnClickListener listener
    ) {
        TextView chip = new TextView(ctx);
        chip.setText(label);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        chip.setTypeface(AndroidUtilities.bold());
        chip.setGravity(Gravity.CENTER);
        chip.setTextColor(Theme.getColor(Theme.key_dialogButton, rp));
        chip.setBackground(Theme.createSimpleSelectorRoundRectDrawable(
                dp(8),
                Theme.getColor(Theme.key_dialogBackgroundGray, rp),
                Theme.getColor(Theme.key_listSelector, rp)
        ));
        chip.setOnClickListener(listener);
        return chip;
    }

    private static File resolveOrDownloadFile(int account, MessageObject messageObject) {
        String path = MessageHelper.getPathToMessage(messageObject, account);
        if (!TextUtils.isEmpty(path)) {
            File file = new File(path);
            if (file.exists() && file.length() > 0) {
                return file;
            }
        }
        File loaderFile = FileLoader.getInstance(account).getPathToMessage(messageObject.messageOwner);
        if (loaderFile != null && loaderFile.exists() && loaderFile.length() > 0) {
            return loaderFile;
        }
        return SmartForwardHelper.downloadMessageBlocking(account, messageObject);
    }

    private static void extractAudioTrack(String inputPath, String outputPath) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        boolean started = false;
        try {
            extractor.setDataSource(inputPath);
            int audioTrackIndex = -1;
            MediaFormat audioFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrackIndex = i;
                    audioFormat = format;
                    break;
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                throw new IOException("No audio track found");
            }

            muxer = new MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outTrack = muxer.addTrack(audioFormat);
            muxer.start();
            started = true;

            extractor.selectTrack(audioTrackIndex);
            ByteBuffer buffer = ByteBuffer.allocate(128 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                int sampleSize = extractor.readSampleData(buffer, 0);
                if (sampleSize < 0) {
                    break;
                }
                info.offset = 0;
                info.size = sampleSize;
                info.presentationTimeUs = extractor.getSampleTime();
                info.flags = extractor.getSampleFlags();
                muxer.writeSampleData(outTrack, buffer, info);
                extractor.advance();
            }
        } finally {
            if (muxer != null) {
                if (started) {
                    try {
                        muxer.stop();
                    } catch (Exception ignored) {
                    }
                }
                try {
                    muxer.release();
                } catch (Exception ignored) {
                }
            }
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }
    }

    private static String uploadForTranscription(
            String endpoint,
            String apiKey,
            String model,
            File audioFile
    ) throws Exception {
        String boundary = "----HelixWhisper" + UUID.randomUUID().toString().replace("-", "");
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoInput(true);
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

            try (OutputStream out = new BufferedOutputStream(conn.getOutputStream())) {
                writeFormField(out, boundary, "model", model);
                writeFormField(out, boundary, "response_format", "json");
                writeFileField(out, boundary, "file", audioFile);
                out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
                out.flush();
            }

            int status = conn.getResponseCode();
            InputStream stream = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(stream);
            if (status < 200 || status >= 300) {
                String apiError = parseErrorMessage(body);
                throw new IOException("HTTP " + status + (TextUtils.isEmpty(apiError) ? "" : ": " + apiError));
            }
            JSONObject json = new JSONObject(body);
            return json.optString("text", "").trim();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static void writeFormField(OutputStream out, String boundary, String name, String value) throws IOException {
        String header = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n"
                + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                + (value != null ? value : "") + "\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeFileField(OutputStream out, String boundary, String fieldName, File file) throws IOException {
        String fileName = sanitizeHeaderFileName(file.getName());
        String contentType = guessAudioContentType(fileName);
        String header = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + fileName + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));

        byte[] buf = new byte[16 * 1024];
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
        }
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static String sanitizeHeaderFileName(String name) {
        if (TextUtils.isEmpty(name)) {
            return "audio.ogg";
        }
        return name.replace("\"", "_").replace("\r", "").replace("\n", "");
    }

    private static String guessAudioContentType(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".m4a") || lower.endsWith(".mp4")) {
            return "audio/mp4";
        }
        if (lower.endsWith(".mp3")) {
            return "audio/mpeg";
        }
        if (lower.endsWith(".wav")) {
            return "audio/wav";
        }
        if (lower.endsWith(".ogg") || lower.endsWith(".oga") || lower.endsWith(".opus")) {
            return "audio/ogg";
        }
        return "application/octet-stream";
    }

    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) != -1) {
                bos.write(buf, 0, read);
            }
            return bos.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String parseErrorMessage(String body) {
        if (TextUtils.isEmpty(body)) {
            return "";
        }
        try {
            JSONObject obj = new JSONObject(body);
            JSONObject err = obj.optJSONObject("error");
            if (err != null) {
                String msg = err.optString("message", "");
                if (!TextUtils.isEmpty(msg)) {
                    return msg;
                }
            }
            String msg = obj.optString("message", "");
            if (!TextUtils.isEmpty(msg)) {
                return msg;
            }
        } catch (Exception ignored) {
        }
        return body.length() > 200 ? body.substring(0, 200) : body;
    }

    private static void postError(Utilities.Callback2<String, String> callback, String detail) {
        String formatted = LocaleController.formatString(R.string.HelixWhisperFailed, detail != null ? detail : "Unknown error");
        AndroidUtilities.runOnUIThread(() -> callback.run(null, formatted));
    }

    private static String buildCacheKey(int account, long dialogId, int msgId) {
        return account + ":" + dialogId + ":" + msgId;
    }

    private static void putCached(int account, long dialogId, int msgId, String text) {
        CacheDbHelper helper = getCacheHelper();
        if (helper == null || TextUtils.isEmpty(text)) {
            return;
        }
        try {
            ContentValues cv = new ContentValues();
            cv.put(CacheDbHelper.COL_KEY, buildCacheKey(account, dialogId, msgId));
            cv.put(CacheDbHelper.COL_TEXT, text);
            cv.put(CacheDbHelper.COL_UPDATED_AT, System.currentTimeMillis());
            helper.getWritableDatabase().insertWithOnConflict(
                    CacheDbHelper.TABLE_NAME,
                    null,
                    cv,
                    SQLiteDatabase.CONFLICT_REPLACE
            );
        } catch (Throwable t) {
            FileLog.e("HelixWhisperTranscriber putCached error", t);
        }
    }

    private static CacheDbHelper getCacheHelper() {
        CacheDbHelper existing = cacheDbHelper;
        if (existing != null) {
            return existing;
        }
        synchronized (HelixWhisperTranscriber.class) {
            if (cacheDbHelper == null && ApplicationLoader.applicationContext != null) {
                cacheDbHelper = new CacheDbHelper(ApplicationLoader.applicationContext);
            }
            return cacheDbHelper;
        }
    }

    private static final class CacheDbHelper extends SQLiteOpenHelper {
        private static final String DB_NAME = "helix_whisper_cache.db";
        private static final int DB_VERSION = 1;
        private static final String TABLE_NAME = "transcriptions";
        private static final String COL_KEY = "cache_key";
        private static final String COL_TEXT = "text";
        private static final String COL_UPDATED_AT = "updated_at";

        CacheDbHelper(Context context) {
            super(context, DB_NAME, null, DB_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " ("
                    + COL_KEY + " TEXT PRIMARY KEY, "
                    + COL_TEXT + " TEXT, "
                    + COL_UPDATED_AT + " INTEGER)");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
            onCreate(db);
        }
    }
}
