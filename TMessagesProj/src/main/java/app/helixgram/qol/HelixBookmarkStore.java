package app.helixgram.qol;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

public final class HelixBookmarkStore extends SQLiteOpenHelper {

    public static final class Bookmark {
        public long id;
        public int account;
        public long dialogId;
        public long topicId;
        public int messageId;
        public String chatTitle;
        public String senderName;
        public String snippet;
        public String tags;
        public String note;
        public int msgDate;
        public long createdAt;
    }

    private static final String DB_NAME = "helix_bookmarks.db";
    private static final int DB_VERSION = 1;
    private static final String TABLE_BOOKMARKS = "bookmarks";
    private static final int MAX_SNIPPET_LENGTH = 500;

    private static final Object INSTANCE_LOCK = new Object();
    private static final Object DB_LOCK = new Object();
    private static volatile HelixBookmarkStore instance;

    private HelixBookmarkStore(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    public static HelixBookmarkStore getInstance() {
        HelixBookmarkStore current = instance;
        if (current != null) {
            return current;
        }
        synchronized (INSTANCE_LOCK) {
            if (instance == null) {
                Context ctx = ApplicationLoader.applicationContext;
                if (ctx == null) {
                    return null;
                }
                instance = new HelixBookmarkStore(ctx);
            }
            return instance;
        }
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_BOOKMARKS + " ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + "account INTEGER NOT NULL DEFAULT 0, "
                        + "dialog_id INTEGER NOT NULL, "
                        + "topic_id INTEGER NOT NULL DEFAULT 0, "
                        + "message_id INTEGER NOT NULL, "
                        + "chat_title TEXT, "
                        + "sender_name TEXT, "
                        + "snippet TEXT, "
                        + "tags TEXT, "
                        + "note TEXT, "
                        + "msg_date INTEGER NOT NULL DEFAULT 0, "
                        + "created_at INTEGER NOT NULL DEFAULT 0, "
                        + "UNIQUE(account, dialog_id, message_id)"
                        + ")"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_bookmarks_created ON "
                        + TABLE_BOOKMARKS + "(created_at DESC)"
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    public static long upsert(Bookmark bookmark) {
        if (bookmark == null || bookmark.dialogId == 0 || bookmark.messageId == 0) {
            return -1L;
        }
        HelixBookmarkStore helper = getInstance();
        if (helper == null) {
            return -1L;
        }
        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            long existingId = -1L;
            long existingCreatedAt = 0L;
            try (Cursor c = db.rawQuery(
                    "SELECT id, created_at FROM " + TABLE_BOOKMARKS
                            + " WHERE account = ? AND dialog_id = ? AND message_id = ?",
                    new String[]{
                            String.valueOf(bookmark.account),
                            String.valueOf(bookmark.dialogId),
                            String.valueOf(bookmark.messageId)
                    }
            )) {
                if (c.moveToFirst()) {
                    existingId = c.getLong(0);
                    existingCreatedAt = c.getLong(1);
                }
            }

            long now = System.currentTimeMillis();
            long createdAt = bookmark.createdAt > 0
                    ? bookmark.createdAt
                    : (existingCreatedAt > 0 ? existingCreatedAt : now);

            ContentValues cv = new ContentValues();
            cv.put("account", bookmark.account);
            cv.put("dialog_id", bookmark.dialogId);
            cv.put("topic_id", bookmark.topicId);
            cv.put("message_id", bookmark.messageId);
            cv.put("chat_title", safe(bookmark.chatTitle));
            cv.put("sender_name", safe(bookmark.senderName));
            cv.put("snippet", safe(bookmark.snippet));
            cv.put("tags", normalizeTags(bookmark.tags));
            cv.put("note", safe(bookmark.note).trim());
            cv.put("msg_date", bookmark.msgDate);
            cv.put("created_at", createdAt);

            if (existingId > 0) {
                db.update(TABLE_BOOKMARKS, cv, "id = ?", new String[]{String.valueOf(existingId)});
                bookmark.id = existingId;
                bookmark.createdAt = createdAt;
                return existingId;
            } else {
                long newId = db.insertWithOnConflict(TABLE_BOOKMARKS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                bookmark.id = newId;
                bookmark.createdAt = createdAt;
                return newId;
            }
        }
    }

    public static long upsert(
            int account,
            long dialogId,
            long topicId,
            int messageId,
            String chatTitle,
            String senderName,
            String snippet,
            String tags,
            String note,
            int msgDate
    ) {
        Bookmark b = new Bookmark();
        b.account = account;
        b.dialogId = dialogId;
        b.topicId = topicId;
        b.messageId = messageId;
        b.chatTitle = chatTitle;
        b.senderName = senderName;
        b.snippet = snippet;
        b.tags = tags;
        b.note = note;
        b.msgDate = msgDate;
        return upsert(b);
    }

    public static boolean remove(long id) {
        if (id <= 0) {
            return false;
        }
        HelixBookmarkStore helper = getInstance();
        if (helper == null) {
            return false;
        }
        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            return db.delete(TABLE_BOOKMARKS, "id = ?", new String[]{String.valueOf(id)}) > 0;
        }
    }

    public static boolean removeByMessage(int account, long dialogId, int msgId) {
        HelixBookmarkStore helper = getInstance();
        if (helper == null) {
            return false;
        }
        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getWritableDatabase();
            return db.delete(
                    TABLE_BOOKMARKS,
                    "account = ? AND dialog_id = ? AND message_id = ?",
                    new String[]{String.valueOf(account), String.valueOf(dialogId), String.valueOf(msgId)}
            ) > 0;
        }
    }

    public static boolean isBookmarked(int account, long dialogId, int msgId) {
        HelixBookmarkStore helper = getInstance();
        if (helper == null) {
            return false;
        }
        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getReadableDatabase();
            try (Cursor c = db.rawQuery(
                    "SELECT 1 FROM " + TABLE_BOOKMARKS
                            + " WHERE account = ? AND dialog_id = ? AND message_id = ? LIMIT 1",
                    new String[]{String.valueOf(account), String.valueOf(dialogId), String.valueOf(msgId)}
            )) {
                return c.moveToFirst();
            } catch (Throwable t) {
                FileLog.e("HelixBookmarkStore isBookmarked failed", t);
                return false;
            }
        }
    }

    public static Bookmark getByMessage(int account, long dialogId, int msgId) {
        HelixBookmarkStore helper = getInstance();
        if (helper == null) {
            return null;
        }
        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getReadableDatabase();
            try (Cursor c = db.rawQuery(
                    "SELECT id, account, dialog_id, topic_id, message_id, chat_title, sender_name, snippet, tags, note, msg_date, created_at "
                            + "FROM " + TABLE_BOOKMARKS
                            + " WHERE account = ? AND dialog_id = ? AND message_id = ? LIMIT 1",
                    new String[]{String.valueOf(account), String.valueOf(dialogId), String.valueOf(msgId)}
            )) {
                if (c.moveToFirst()) {
                    return readBookmark(c);
                }
            } catch (Throwable t) {
                FileLog.e("HelixBookmarkStore getByMessage failed", t);
            }
            return null;
        }
    }

    public static List<Bookmark> getAll(String tagFilter, String query) {
        List<Bookmark> result = new ArrayList<>();
        HelixBookmarkStore helper = getInstance();
        if (helper == null) {
            return result;
        }
        String normalizedTag = normalizeSingleTag(tagFilter);
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);

        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getReadableDatabase();
            try (Cursor c = db.rawQuery(
                    "SELECT id, account, dialog_id, topic_id, message_id, chat_title, sender_name, snippet, tags, note, msg_date, created_at "
                            + "FROM " + TABLE_BOOKMARKS + " ORDER BY created_at DESC, id DESC",
                    null
            )) {
                while (c.moveToNext()) {
                    Bookmark b = readBookmark(c);
                    if (!normalizedTag.isEmpty() && !hasTag(b.tags, normalizedTag)) {
                        continue;
                    }
                    if (!needle.isEmpty() && !matchesQuery(b, needle)) {
                        continue;
                    }
                    result.add(b);
                }
            } catch (Throwable t) {
                FileLog.e("HelixBookmarkStore getAll failed", t);
            }
        }
        return result;
    }

    public static List<String> getAllTags() {
        Set<String> tagsSet = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        HelixBookmarkStore helper = getInstance();
        if (helper == null) {
            return new ArrayList<>();
        }
        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getReadableDatabase();
            try (Cursor c = db.rawQuery("SELECT tags FROM " + TABLE_BOOKMARKS, null)) {
                while (c.moveToNext()) {
                    String raw = c.getString(0);
                    if (TextUtils.isEmpty(raw)) {
                        continue;
                    }
                    String[] parts = raw.trim().split("\\s+");
                    for (String part : parts) {
                        String t = normalizeSingleTag(part);
                        if (!t.isEmpty()) {
                            tagsSet.add(t);
                        }
                    }
                }
            } catch (Throwable t) {
                FileLog.e("HelixBookmarkStore getAllTags failed", t);
            }
        }
        return new ArrayList<>(tagsSet);
    }

    public static JSONArray exportAllToJson() {
        List<Bookmark> all = getAll(null, null);
        JSONArray array = new JSONArray();
        for (int i = 0; i < all.size(); i++) {
            Bookmark b = all.get(i);
            try {
                JSONObject obj = new JSONObject();
                obj.put("account", b.account);
                obj.put("dialog_id", b.dialogId);
                obj.put("topic_id", b.topicId);
                obj.put("message_id", b.messageId);
                obj.put("chat_title", safe(b.chatTitle));
                obj.put("sender_name", safe(b.senderName));
                obj.put("snippet", safe(b.snippet));
                obj.put("tags", safe(b.tags));
                obj.put("note", safe(b.note));
                obj.put("msg_date", b.msgDate);
                obj.put("created_at", b.createdAt);
                array.put(obj);
            } catch (Exception e) {
                FileLog.e("HelixBookmarkStore exportAllToJson error", e);
            }
        }
        return array;
    }

    public static int importFromJson(JSONArray array) {
        if (array == null) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null) {
                continue;
            }
            long dialogId = obj.optLong("dialog_id", 0);
            int messageId = obj.optInt("message_id", 0);
            if (dialogId == 0 || messageId == 0) {
                continue;
            }
            Bookmark b = new Bookmark();
            b.account = obj.optInt("account", 0);
            b.dialogId = dialogId;
            b.topicId = obj.optLong("topic_id", 0);
            b.messageId = messageId;
            b.chatTitle = obj.optString("chat_title", "");
            b.senderName = obj.optString("sender_name", "");
            b.snippet = obj.optString("snippet", "");
            b.tags = normalizeTags(obj.optString("tags", ""));
            b.note = obj.optString("note", "");
            b.msgDate = obj.optInt("msg_date", 0);
            b.createdAt = obj.optLong("created_at", System.currentTimeMillis());
            if (upsert(b) >= 0) {
                count++;
            }
        }
        return count;
    }

    public static String normalizeTags(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String[] parts = trimmed.split("[\\s,;]+");
        LinkedHashMap<String, String> unique = new LinkedHashMap<>();
        for (int i = 0; i < parts.length; i++) {
            String tag = normalizeSingleTag(parts[i]);
            if (!tag.isEmpty()) {
                String lowerKey = tag.toLowerCase(Locale.ROOT);
                if (!unique.containsKey(lowerKey)) {
                    unique.put(lowerKey, lowerKey);
                }
            }
        }
        if (unique.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String t : unique.values()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(t);
        }
        return sb.toString();
    }

    public static void showAddBookmarkDialog(
            Context ctx,
            int account,
            MessageObject msg,
            long topicId,
            Theme.ResourcesProvider rp
    ) {
        if (ctx == null || msg == null || msg.messageOwner == null) {
            return;
        }
        final long dialogId = msg.getDialogId();
        final int messageId = msg.getId();
        final int msgDate = msg.messageOwner.date;
        final String chatTitle = resolveDialogTitle(account, dialogId);
        final String senderName = resolveSenderName(account, msg);
        final String snippet = extractSnippet(msg);

        final Bookmark existing = getByMessage(account, dialogId, messageId);
        final boolean alreadyBookmarked = existing != null;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(8), dp(22), dp(4));

        EditText tagsInput = createStyledInput(ctx, "Теги (например: #работа #важно)", true, rp);
        if (alreadyBookmarked && !TextUtils.isEmpty(existing.tags)) {
            tagsInput.setText(existing.tags);
            tagsInput.setSelection(existing.tags.length());
        }
        container.addView(tagsInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        EditText noteInput = createStyledInput(ctx, "Заметка (необязательно)", false, rp);
        noteInput.setSingleLine(false);
        noteInput.setMinLines(2);
        noteInput.setMaxLines(5);
        noteInput.setGravity(Gravity.TOP | Gravity.START);
        noteInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (alreadyBookmarked && !TextUtils.isEmpty(existing.note)) {
            noteInput.setText(existing.note);
        }
        container.addView(noteInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(alreadyBookmarked ? "Редактировать закладку" : "Добавить в закладки");
        if (!TextUtils.isEmpty(chatTitle)) {
            builder.setSubtitle(chatTitle);
        }
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            String tags = normalizeTags(tagsInput.getText() != null ? tagsInput.getText().toString() : "");
            String note = noteInput.getText() != null ? noteInput.getText().toString().trim() : "";
            long effectiveTopicId = topicId != 0 ? topicId : (existing != null ? existing.topicId : 0L);

            Utilities.globalQueue.postRunnable(() -> {
                upsert(account, dialogId, effectiveTopicId, messageId, chatTitle, senderName, snippet, tags, note, msgDate);
                AndroidUtilities.runOnUIThread(() -> Toast.makeText(
                        ctx.getApplicationContext(),
                        alreadyBookmarked ? "Закладка обновлена" : "Добавлено в закладки",
                        Toast.LENGTH_SHORT
                ).show());
            });
        });

        if (alreadyBookmarked) {
            builder.setNeutralButton("Удалить из закладок", (dialog, which) ->
                    Utilities.globalQueue.postRunnable(() -> {
                        removeByMessage(account, dialogId, messageId);
                        AndroidUtilities.runOnUIThread(() -> Toast.makeText(
                                ctx.getApplicationContext(),
                                "Удалено из закладок",
                                Toast.LENGTH_SHORT
                        ).show());
                    })
            );
        }

        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            View neutralBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neutralBtn instanceof TextView) {
                ((TextView) neutralBtn).setTextColor(Theme.getColor(Theme.key_text_RedBold, rp));
            }
            tagsInput.requestFocus();
            AndroidUtilities.showKeyboard(tagsInput);
        });
        dialog.show();
    }

    private static Bookmark readBookmark(Cursor c) {
        Bookmark b = new Bookmark();
        b.id = c.getLong(0);
        b.account = c.getInt(1);
        b.dialogId = c.getLong(2);
        b.topicId = c.getLong(3);
        b.messageId = c.getInt(4);
        b.chatTitle = safe(c.getString(5));
        b.senderName = safe(c.getString(6));
        b.snippet = safe(c.getString(7));
        b.tags = safe(c.getString(8));
        b.note = safe(c.getString(9));
        b.msgDate = c.getInt(10);
        b.createdAt = c.getLong(11);
        return b;
    }

    private static String normalizeSingleTag(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        while (trimmed.startsWith("#")) {
            trimmed = trimmed.substring(1).trim();
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        return "#" + trimmed.toLowerCase(Locale.ROOT);
    }

    private static boolean hasTag(String tagsString, String normalizedTag) {
        if (TextUtils.isEmpty(tagsString) || TextUtils.isEmpty(normalizedTag)) {
            return false;
        }
        String[] parts = tagsString.trim().split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            if (normalizedTag.equalsIgnoreCase(parts[i])) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesQuery(Bookmark b, String needle) {
        return containsLower(b.chatTitle, needle)
                || containsLower(b.senderName, needle)
                || containsLower(b.snippet, needle)
                || containsLower(b.tags, needle)
                || containsLower(b.note, needle);
    }

    private static boolean containsLower(String value, String needle) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static String resolveDialogTitle(int account, long dialogId) {
        try {
            MessagesController mc = MessagesController.getInstance(account);
            if (DialogObject.isEncryptedDialog(dialogId)) {
                TLRPC.EncryptedChat encryptedChat = mc.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
                if (encryptedChat != null) {
                    TLRPC.User user = mc.getUser(encryptedChat.user_id);
                    if (user != null) {
                        return UserObject.getUserName(user);
                    }
                }
                return "Secret #" + DialogObject.getEncryptedChatId(dialogId);
            }
            if (dialogId > 0) {
                TLRPC.User user = mc.getUser(dialogId);
                if (user != null) {
                    String name = UserObject.getUserName(user);
                    if (!TextUtils.isEmpty(name)) {
                        return name;
                    }
                }
                return "User " + dialogId;
            }
            TLRPC.Chat chat = mc.getChat(-dialogId);
            if (chat != null && !TextUtils.isEmpty(chat.title)) {
                return chat.title;
            }
        } catch (Throwable t) {
            FileLog.e("HelixBookmarkStore resolveDialogTitle failed", t);
        }
        return "Chat " + dialogId;
    }

    private static String resolveSenderName(int account, MessageObject msg) {
        try {
            MessagesController mc = MessagesController.getInstance(account);
            long senderId = msg.getSenderId();
            if (senderId == 0 && msg.messageOwner != null && msg.messageOwner.from_id != null) {
                senderId = MessageObject.getPeerId(msg.messageOwner.from_id);
            }
            if (senderId == 0) {
                senderId = msg.getDialogId();
            }
            String name = null;
            if (senderId > 0) {
                TLRPC.User user = mc.getUser(senderId);
                if (user != null) {
                    name = UserObject.getUserName(user);
                }
            } else if (senderId < 0) {
                TLRPC.Chat chat = mc.getChat(-senderId);
                if (chat != null) {
                    name = chat.title;
                }
            }
            String postAuthor = msg.messageOwner != null ? msg.messageOwner.post_author : null;
            if (!TextUtils.isEmpty(postAuthor)) {
                name = !TextUtils.isEmpty(name) ? (name + " (" + postAuthor + ")") : postAuthor;
            }
            return !TextUtils.isEmpty(name) ? name : "";
        } catch (Throwable t) {
            FileLog.e("HelixBookmarkStore resolveSenderName failed", t);
            return "";
        }
    }

    private static String extractSnippet(MessageObject msg) {
        String mediaLabel = "";
        if (msg.isPhoto()) {
            mediaLabel = "[Фото]";
        } else if (msg.isVideo() || msg.isRoundVideo()) {
            mediaLabel = "[Видео]";
        } else if (msg.isVoice()) {
            mediaLabel = "[Голосовое]";
        } else if (msg.getDocument() != null) {
            String docName = msg.getDocumentName();
            mediaLabel = !TextUtils.isEmpty(docName) ? "[Файл: " + docName + "]" : "[Файл]";
        }

        String text = null;
        if (msg.messageOwner != null && !TextUtils.isEmpty(msg.messageOwner.message)) {
            text = msg.messageOwner.message;
        } else if (!TextUtils.isEmpty(msg.caption)) {
            text = msg.caption.toString();
        } else if (!TextUtils.isEmpty(msg.messageText)) {
            text = msg.messageText.toString();
        }

        if (!TextUtils.isEmpty(text)) {
            text = text.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
        }

        String combined;
        if (!TextUtils.isEmpty(mediaLabel) && !TextUtils.isEmpty(text)) {
            combined = mediaLabel + " " + text;
        } else if (!TextUtils.isEmpty(mediaLabel)) {
            combined = mediaLabel;
        } else {
            combined = text != null ? text : "";
        }

        if (combined.length() > MAX_SNIPPET_LENGTH) {
            return combined.substring(0, MAX_SNIPPET_LENGTH - 1) + "…";
        }
        return combined;
    }

    private static EditText createStyledInput(Context ctx, String hint, boolean singleLine, Theme.ResourcesProvider rp) {
        EditText editText = new EditText(ctx);
        editText.setHint(hint);
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, rp));
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        editText.setSingleLine(singleLine);
        if (singleLine) {
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        editText.setPadding(dp(12), dp(10), dp(12), dp(10));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, rp), 12));
        bg.setStroke(dp(1), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextGray3, rp), 64));
        editText.setBackground(bg);
        return editText;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
