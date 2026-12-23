package app.helixgram.archive;

import android.text.TextUtils;

import org.json.JSONObject;
import org.telegram.messenger.FileLog;

import app.helixgram.HelixConfig;

public final class ArchiveIncrementalStore {

    private static final Object LOCK = new Object();

    private ArchiveIncrementalStore() {
    }

    private static String makeKey(long dialogId, long topicId) {
        return dialogId + ":" + topicId;
    }

    private static JSONObject loadRootLocked() {
        HelixConfig.ensureLoaded();
        String raw = HelixConfig.archiveIncrementalState.String();
        if (TextUtils.isEmpty(raw)) {
            return new JSONObject();
        }
        try {
            return new JSONObject(raw);
        } catch (Throwable t) {
            FileLog.e("HelixArchiveIncrementalStore parse error", t);
            return new JSONObject();
        }
    }

    private static void saveRootLocked(JSONObject root) {
        HelixConfig.archiveIncrementalState.setConfigString(root.toString());
    }

    public static int getLastMessageId(long dialogId, long topicId) {
        synchronized (LOCK) {
            JSONObject root = loadRootLocked();
            JSONObject entry = root.optJSONObject(makeKey(dialogId, topicId));
            return entry != null ? entry.optInt("lastMsgId", 0) : 0;
        }
    }

    public static long getLastExportTime(long dialogId, long topicId) {
        synchronized (LOCK) {
            JSONObject root = loadRootLocked();
            JSONObject entry = root.optJSONObject(makeKey(dialogId, topicId));
            return entry != null ? entry.optLong("lastExportMs", 0L) : 0L;
        }
    }

    public static void recordExport(long dialogId, long topicId, int maxMsgId, String fileName) {
        synchronized (LOCK) {
            try {
                JSONObject root = loadRootLocked();
                String key = makeKey(dialogId, topicId);
                JSONObject existing = root.optJSONObject(key);
                int prevMsgId = existing != null ? existing.optInt("lastMsgId", 0) : 0;

                JSONObject entry = new JSONObject();
                entry.put("lastMsgId", Math.max(prevMsgId, maxMsgId));
                entry.put("lastExportMs", System.currentTimeMillis());
                entry.put("lastFile", fileName != null ? fileName : "");
                root.put(key, entry);
                saveRootLocked(root);
            } catch (Throwable t) {
                FileLog.e("HelixArchiveIncrementalStore save error", t);
            }
        }
    }

    public static void clearState(long dialogId, long topicId) {
        synchronized (LOCK) {
            JSONObject root = loadRootLocked();
            String key = makeKey(dialogId, topicId);
            if (root.has(key)) {
                root.remove(key);
                saveRootLocked(root);
            }
        }
    }
}
