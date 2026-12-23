package app.helixgram.qol;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.helixgram.HelixConfig;

public final class QuickReplyStore {

    public static final class Snippet {
        public String shortcut;
        public String title;
        public String body;

        public Snippet() {
        }

        public Snippet(String shortcut, String title, String body) {
            this.shortcut = shortcut;
            this.title = title;
            this.body = body;
        }
    }

    private static final Object LOCK = new Object();

    private QuickReplyStore() {
    }

    public static List<Snippet> getAll() {
        synchronized (LOCK) {
            HelixConfig.ensureLoaded();
            List<Snippet> result = new ArrayList<>();
            String raw = HelixConfig.quickRepliesJson.String();
            if (TextUtils.isEmpty(raw)) {
                return result;
            }
            try {
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.optJSONObject(i);
                    if (obj == null) {
                        continue;
                    }
                    String shortcut = normalizeShortcut(obj.optString("shortcut", ""));
                    if (shortcut.isEmpty()) {
                        continue;
                    }
                    Snippet snippet = new Snippet();
                    snippet.shortcut = shortcut;
                    snippet.title = obj.optString("title", "").trim();
                    snippet.body = obj.optString("body", "");
                    result.add(snippet);
                }
            } catch (Exception e) {
                FileLog.e("QuickReplyStore getAll failed", e);
            }
            return result;
        }
    }

    public static void saveAll(List<Snippet> snippets) {
        synchronized (LOCK) {
            HelixConfig.ensureLoaded();
            JSONArray array = new JSONArray();
            if (snippets != null) {
                for (int i = 0; i < snippets.size(); i++) {
                    Snippet s = snippets.get(i);
                    if (s == null) {
                        continue;
                    }
                    String shortcut = normalizeShortcut(s.shortcut);
                    if (shortcut.isEmpty()) {
                        continue;
                    }
                    try {
                        JSONObject obj = new JSONObject();
                        obj.put("shortcut", shortcut);
                        obj.put("title", s.title != null ? s.title.trim() : "");
                        obj.put("body", s.body != null ? s.body : "");
                        array.put(obj);
                    } catch (Exception e) {
                        FileLog.e("QuickReplyStore saveAll item error", e);
                    }
                }
            }
            HelixConfig.quickRepliesJson.setConfigString(array.toString());
        }
    }

    public static void upsert(Snippet snippet) {
        if (snippet == null) {
            return;
        }
        String shortcut = normalizeShortcut(snippet.shortcut);
        if (shortcut.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            List<Snippet> list = getAll();
            Snippet copy = new Snippet(
                    shortcut,
                    snippet.title != null ? snippet.title.trim() : "",
                    snippet.body != null ? snippet.body : ""
            );
            boolean replaced = false;
            for (int i = 0; i < list.size(); i++) {
                if (shortcut.equalsIgnoreCase(list.get(i).shortcut)) {
                    list.set(i, copy);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                list.add(copy);
            }
            saveAll(list);
        }
    }

    public static boolean remove(String shortcut) {
        String normalized = normalizeShortcut(shortcut);
        if (normalized.isEmpty()) {
            return false;
        }
        synchronized (LOCK) {
            List<Snippet> list = getAll();
            boolean removed = false;
            for (int i = list.size() - 1; i >= 0; i--) {
                if (normalized.equalsIgnoreCase(list.get(i).shortcut)) {
                    list.remove(i);
                    removed = true;
                }
            }
            if (removed) {
                saveAll(list);
            }
            return removed;
        }
    }

    public static List<Snippet> findMatching(String queryWithoutSlash) {
        String needle = normalizeShortcut(queryWithoutSlash).toLowerCase(Locale.ROOT);
        List<Snippet> all = getAll();
        if (needle.isEmpty()) {
            return all;
        }
        List<Snippet> prefixMatches = new ArrayList<>();
        List<Snippet> otherMatches = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            Snippet s = all.get(i);
            String sc = s.shortcut != null ? s.shortcut.toLowerCase(Locale.ROOT) : "";
            String title = s.title != null ? s.title.toLowerCase(Locale.ROOT) : "";
            if (sc.startsWith(needle)) {
                prefixMatches.add(s);
            } else if (sc.contains(needle) || title.contains(needle)) {
                otherMatches.add(s);
            }
        }
        prefixMatches.addAll(otherMatches);
        return prefixMatches;
    }

    public static String expandVariables(String body, int account, long dialogId) {
        if (body == null) {
            return "";
        }
        Date now = new Date();
        String dateStr = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now);
        String timeStr = new SimpleDateFormat("HH:mm", Locale.US).format(now);
        String peerName = resolveDialogName(account, dialogId);
        String meName = resolveSelfName(account);

        String result = body;
        result = result.replace("{date}", dateStr);
        result = result.replace("{time}", timeStr);
        result = result.replace("{name}", peerName);
        result = result.replace("{chat}", peerName);
        result = result.replace("{me}", meName);
        return result;
    }

    public static JSONArray exportToJson() {
        List<Snippet> list = getAll();
        JSONArray array = new JSONArray();
        for (int i = 0; i < list.size(); i++) {
            Snippet s = list.get(i);
            try {
                JSONObject obj = new JSONObject();
                obj.put("shortcut", s.shortcut != null ? s.shortcut : "");
                obj.put("title", s.title != null ? s.title : "");
                obj.put("body", s.body != null ? s.body : "");
                array.put(obj);
            } catch (Exception e) {
                FileLog.e("QuickReplyStore exportToJson error", e);
            }
        }
        return array;
    }

    public static int importFromJson(JSONArray array) {
        if (array == null) {
            return 0;
        }
        int count = 0;
        synchronized (LOCK) {
            List<Snippet> merged = getAll();
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String shortcut = normalizeShortcut(obj.optString("shortcut", ""));
                if (shortcut.isEmpty()) {
                    continue;
                }
                Snippet incoming = new Snippet(
                        shortcut,
                        obj.optString("title", "").trim(),
                        obj.optString("body", "")
                );
                boolean replaced = false;
                for (int j = 0; j < merged.size(); j++) {
                    if (shortcut.equalsIgnoreCase(merged.get(j).shortcut)) {
                        merged.set(j, incoming);
                        replaced = true;
                        break;
                    }
                }
                if (!replaced) {
                    merged.add(incoming);
                }
                count++;
            }
            saveAll(merged);
        }
        return count;
    }

    public static String normalizeShortcut(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1).trim();
        }
        return trimmed.replaceAll("\\s+", "_");
    }

    private static String resolveDialogName(int account, long dialogId) {
        if (dialogId == 0) {
            return "";
        }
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
                return "";
            }
            if (dialogId > 0) {
                TLRPC.User user = mc.getUser(dialogId);
                if (user != null) {
                    return UserObject.getUserName(user);
                }
            } else {
                TLRPC.Chat chat = mc.getChat(-dialogId);
                if (chat != null && !TextUtils.isEmpty(chat.title)) {
                    return chat.title;
                }
            }
        } catch (Throwable t) {
            FileLog.e("QuickReplyStore resolveDialogName failed", t);
        }
        return "";
    }

    private static String resolveSelfName(int account) {
        try {
            TLRPC.User self = UserConfig.getInstance(account).getCurrentUser();
            if (self != null) {
                return UserObject.getUserName(self);
            }
        } catch (Throwable t) {
            FileLog.e("QuickReplyStore resolveSelfName failed", t);
        }
        return "";
    }
}
