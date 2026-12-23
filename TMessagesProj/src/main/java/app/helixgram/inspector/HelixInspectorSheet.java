package app.helixgram.inspector;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import app.helixgram.freedom.TtlMediaSaver;
import tw.nekomimi.nekogram.helpers.MessageHelper;

public final class HelixInspectorSheet {

    private HelixInspectorSheet() {
    }

    public static void showForMessage(Context ctx, int account, MessageObject msg, Theme.ResourcesProvider rp) {
        if (ctx == null || msg == null || msg.messageOwner == null) {
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            try {
                JSONObject json = buildMessageJson(account, msg);
                String pretty = json.toString(2);
                String summary = buildReadableSummary(json);
                AndroidUtilities.runOnUIThread(() -> showSheet(ctx, summary, pretty, rp));
            } catch (Throwable t) {
                FileLog.e("HelixInspectorSheet showForMessage error", t);
            }
        });
    }

    public static void showForUser(Context ctx, int account, TLRPC.User user, Theme.ResourcesProvider rp) {
        if (ctx == null || user == null) {
            return;
        }
        try {
            JSONObject json = buildUserJson(user);
            String pretty = json.toString(2);
            String summary = buildReadableSummary(json);
            AndroidUtilities.runOnUIThread(() -> showSheet(ctx, summary, pretty, rp));
        } catch (Throwable t) {
            FileLog.e("HelixInspectorSheet showForUser error", t);
        }
    }

    private static JSONObject buildMessageJson(int account, MessageObject msg) throws Exception {
        TLRPC.Message owner = msg.messageOwner;
        JSONObject root = new JSONObject();
        root.put("type", "message");
        root.put("id", owner.id);
        root.put("dialog_id", msg.getDialogId());

        long senderId = msg.getSenderId();
        root.put("from_id", senderId);
        if (senderId > 0) {
            String regEst = RegistrationDateEstimator.estimate(senderId);
            if (!TextUtils.isEmpty(regEst)) {
                root.put("sender_est_registration", regEst);
            }
        }

        root.put("date", owner.date);
        if (owner.date > 0) {
            root.put("date_utc", formatEpoch(owner.date));
        }
        if (owner.edit_date > 0) {
            root.put("edit_date", owner.edit_date);
            root.put("edit_date_utc", formatEpoch(owner.edit_date));
        }
        if (owner.views > 0) {
            root.put("views", owner.views);
        }
        if (owner.forwards > 0) {
            root.put("forwards", owner.forwards);
        }
        if (owner.grouped_id != 0) {
            root.put("grouped_id", owner.grouped_id);
        }

        int dcId = 0;
        String mimeType = null;
        long mediaSize = 0L;

        TLRPC.Document doc = msg.getDocument();
        TLRPC.Photo photo = owner.media != null ? owner.media.photo : null;
        if (doc != null) {
            dcId = doc.dc_id;
            mimeType = doc.mime_type;
            mediaSize = doc.size;
        } else if (photo != null) {
            dcId = photo.dc_id;
            mimeType = "image/jpeg";
        }
        if (dcId > 0) {
            root.put("dc_id", dcId);
        }
        if (!TextUtils.isEmpty(mimeType)) {
            root.put("mime_type", mimeType);
        }

        File localFile = resolveLocalMediaFile(account, msg);
        if (localFile != null && localFile.isFile()) {
            if (mediaSize <= 0L) {
                mediaSize = localFile.length();
            }
            root.put("local_file", localFile.getName());
            root.put("local_size_bytes", localFile.length());
            JSONObject mediaProbe = probeLocalMedia(localFile, mimeType);
            if (mediaProbe != null && mediaProbe.length() > 0) {
                root.put("media_details", mediaProbe);
            }
        }
        if (mediaSize > 0L) {
            root.put("size_bytes", mediaSize);
        }

        return root;
    }

    private static JSONObject buildUserJson(TLRPC.User user) throws Exception {
        JSONObject root = new JSONObject();
        root.put("type", "user");
        root.put("id", user.id);
        String name = UserObject.getUserName(user);
        if (!TextUtils.isEmpty(name)) {
            root.put("name", name);
        }
        if (!TextUtils.isEmpty(user.first_name)) {
            root.put("first_name", user.first_name);
        }
        if (!TextUtils.isEmpty(user.last_name)) {
            root.put("last_name", user.last_name);
        }
        if (!TextUtils.isEmpty(user.username)) {
            root.put("username", "@" + user.username);
        }
        if (!TextUtils.isEmpty(user.phone)) {
            root.put("phone", user.phone);
        }
        String regEst = RegistrationDateEstimator.estimate(user.id);
        if (!TextUtils.isEmpty(regEst)) {
            root.put("est_registration", regEst);
        }
        if (user.photo != null && user.photo.dc_id > 0) {
            root.put("dc_id", user.photo.dc_id);
        }
        root.put("bot", user.bot);
        root.put("verified", user.verified);
        root.put("premium", user.premium);
        root.put("scam", user.scam);
        root.put("fake", user.fake);
        root.put("restricted", user.restricted);
        root.put("deleted", user.deleted);
        if (!TextUtils.isEmpty(user.lang_code)) {
            root.put("lang_code", user.lang_code);
        }
        return root;
    }

    private static File resolveLocalMediaFile(int account, MessageObject msg) {
        String path = MessageHelper.getPathToMessage(msg, account);
        if (!TextUtils.isEmpty(path)) {
            File f = new File(path);
            if (f.isFile() && f.length() > 0) {
                return f;
            }
        }
        File ttlFile = TtlMediaSaver.resolveDecryptedMediaFile(account, msg);
        if (ttlFile != null && ttlFile.isFile() && ttlFile.length() > 0) {
            return ttlFile;
        }
        if (msg.getDocument() != null) {
            File f = FileLoader.getInstance(account).getPathToAttach(msg.getDocument(), true);
            if (f.isFile() && f.length() > 0) {
                return f;
            }
        }
        return null;
    }

    private static JSONObject probeLocalMedia(File file, String mimeHint) {
        JSONObject info = new JSONObject();
        try {
            if (mimeHint != null && mimeHint.startsWith("image/")) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
                if (opts.outWidth > 0 && opts.outHeight > 0) {
                    info.put("width", opts.outWidth);
                    info.put("height", opts.outHeight);
                }
                return info;
            }

            MediaExtractor extractor = new MediaExtractor();
            try {
                extractor.setDataSource(file.getAbsolutePath());
                int trackCount = extractor.getTrackCount();
                JSONArray tracks = new JSONArray();
                for (int i = 0; i < trackCount; i++) {
                    MediaFormat format = extractor.getTrackFormat(i);
                    JSONObject trackObj = new JSONObject();
                    String mime = format.containsKey(MediaFormat.KEY_MIME) ? format.getString(MediaFormat.KEY_MIME) : null;
                    if (!TextUtils.isEmpty(mime)) {
                        trackObj.put("codec_mime", mime);
                    }
                    if (format.containsKey(MediaFormat.KEY_WIDTH) && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                        trackObj.put("width", format.getInteger(MediaFormat.KEY_WIDTH));
                        trackObj.put("height", format.getInteger(MediaFormat.KEY_HEIGHT));
                    }
                    if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        try {
                            trackObj.put("fps", format.getInteger(MediaFormat.KEY_FRAME_RATE));
                        } catch (ClassCastException e) {
                            trackObj.put("fps", format.getFloat(MediaFormat.KEY_FRAME_RATE));
                        }
                    }
                    if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        trackObj.put("bitrate", format.getInteger(MediaFormat.KEY_BIT_RATE));
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        trackObj.put("channels", format.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                    }
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        trackObj.put("sample_rate", format.getInteger(MediaFormat.KEY_SAMPLE_RATE));
                    }
                    if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        long us = format.getLong(MediaFormat.KEY_DURATION);
                        trackObj.put("duration_ms", us / 1000L);
                    }
                    tracks.put(trackObj);
                }
                if (tracks.length() > 0) {
                    info.put("tracks", tracks);
                }
            } finally {
                extractor.release();
            }
        } catch (Throwable ignored) {
        }
        return info;
    }

    private static String buildReadableSummary(JSONObject json) {
        StringBuilder sb = new StringBuilder();
        String type = json.optString("type", "");
        if ("user".equals(type)) {
            appendLine(sb, "ID", String.valueOf(json.optLong("id")));
            if (json.has("name")) appendLine(sb, "Name", json.optString("name"));
            if (json.has("username")) appendLine(sb, "Username", json.optString("username"));
            if (json.has("phone")) appendLine(sb, "Phone", json.optString("phone"));
            if (json.has("est_registration")) appendLine(sb, LocaleController.getString(R.string.HelixInspectorRegDate), json.optString("est_registration"));
            if (json.has("dc_id")) appendLine(sb, "DC", "DC" + json.optInt("dc_id"));
        } else {
            appendLine(sb, "Message ID", String.valueOf(json.optInt("id")));
            appendLine(sb, "Dialog ID", String.valueOf(json.optLong("dialog_id")));
            appendLine(sb, "From ID", String.valueOf(json.optLong("from_id")));
            if (json.has("sender_est_registration")) {
                appendLine(sb, LocaleController.getString(R.string.HelixInspectorRegDate), json.optString("sender_est_registration"));
            }
            if (json.has("date_utc")) appendLine(sb, "Date", json.optString("date_utc"));
            if (json.has("edit_date_utc")) appendLine(sb, "Edited", json.optString("edit_date_utc"));
            if (json.has("dc_id")) appendLine(sb, "DC", "DC" + json.optInt("dc_id"));
            if (json.has("mime_type")) appendLine(sb, "MIME", json.optString("mime_type"));
            if (json.has("size_bytes")) appendLine(sb, "Size", AndroidUtilities.formatFileSize(json.optLong("size_bytes")));
        }
        return sb.toString().trim();
    }

    private static void appendLine(StringBuilder sb, String label, String value) {
        if (!TextUtils.isEmpty(value)) {
            sb.append(label).append(": ").append(value).append('\n');
        }
    }

    private static String formatEpoch(int epochSec) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        return sdf.format(new Date(epochSec * 1000L));
    }

    private static void showSheet(Context ctx, String summary, String prettyJson, Theme.ResourcesProvider rp) {
        BottomSheet sheet = new BottomSheet(ctx, false, rp);
        sheet.setApplyBottomPadding(false);
        sheet.setApplyTopPadding(false);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(14), dp(20), dp(20));

        TextView titleView = new TextView(ctx);
        titleView.setText(LocaleController.getString(R.string.HelixInspectorTitle));
        titleView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        titleView.setTypeface(AndroidUtilities.bold());
        root.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        ScrollView scrollView = new ScrollView(ctx);
        scrollView.setVerticalScrollBarEnabled(true);

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);

        if (!TextUtils.isEmpty(summary)) {
            TextView summaryView = new TextView(ctx);
            summaryView.setText(summary);
            summaryView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
            summaryView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            summaryView.setLineSpacing(dp(2), 1.0f);
            summaryView.setTextIsSelectable(true);
            content.addView(summaryView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 12));
        }

        TextView jsonView = new TextView(ctx);
        jsonView.setText(prettyJson);
        jsonView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, rp));
        jsonView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        jsonView.setTypeface(Typeface.MONOSPACE);
        jsonView.setTextIsSelectable(true);
        content.addView(jsonView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        scrollView.addView(content, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        LinearLayout.LayoutParams scrollLp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f);
        scrollLp.bottomMargin = dp(14);
        root.addView(scrollView, scrollLp);

        TextView copyBtn = new TextView(ctx);
        copyBtn.setText(LocaleController.getString(R.string.HelixInspectorCopyJson));
        copyBtn.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText, rp));
        copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        copyBtn.setTypeface(AndroidUtilities.bold());
        copyBtn.setGravity(Gravity.CENTER);
        copyBtn.setBackground(Theme.createSimpleSelectorRoundRectDrawable(
                dp(10),
                Theme.getColor(Theme.key_featuredStickers_addButton, rp),
                Theme.getColor(Theme.key_featuredStickers_addButtonPressed, rp)
        ));
        copyBtn.setOnClickListener(v -> {
            AndroidUtilities.addToClipboard(prettyJson);
            Toast.makeText(ctx, LocaleController.getString(R.string.HelixInspectorCopied), Toast.LENGTH_SHORT).show();
            sheet.dismiss();
        });
        root.addView(copyBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 46));

        sheet.setCustomView(root);
        sheet.show();
    }
}
