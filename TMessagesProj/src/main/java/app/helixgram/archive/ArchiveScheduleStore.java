package app.helixgram.archive;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.List;

import app.helixgram.HelixConfig;

public final class ArchiveScheduleStore {

    private static final Object LOCK = new Object();

    private ArchiveScheduleStore() {
    }

    public static final class ScheduleEntry {
        public int account;
        public long dialogId;
        public long topicId;
        public String title;
        public int intervalDays;
        public boolean includeMedia;
        public boolean incremental;
        public long lastRunMs;
        public boolean enabled;
    }

    public static List<ScheduleEntry> getEntries() {
        synchronized (LOCK) {
            HelixConfig.ensureLoaded();
            String raw = HelixConfig.archiveScheduleJson.String();
            if (TextUtils.isEmpty(raw)) {
                return new ArrayList<>();
            }
            try {
                return parseJsonArray(new JSONArray(raw));
            } catch (Throwable t) {
                FileLog.e("HelixArchiveScheduleStore parse error", t);
                return new ArrayList<>();
            }
        }
    }

    public static void saveEntries(List<ScheduleEntry> entries) {
        synchronized (LOCK) {
            JSONArray array = toJsonArray(entries);
            HelixConfig.archiveScheduleJson.setConfigString(array.toString());
        }
    }

    public static void upsert(ScheduleEntry entry) {
        if (entry == null) {
            return;
        }
        synchronized (LOCK) {
            List<ScheduleEntry> entries = getEntries();
            boolean replaced = false;
            for (int i = 0; i < entries.size(); i++) {
                ScheduleEntry cur = entries.get(i);
                if (cur.dialogId == entry.dialogId && cur.topicId == entry.topicId) {
                    entries.set(i, entry);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                entries.add(entry);
            }
            saveEntries(entries);
        }
    }

    public static void remove(long dialogId, long topicId) {
        synchronized (LOCK) {
            List<ScheduleEntry> entries = getEntries();
            boolean changed = false;
            for (int i = entries.size() - 1; i >= 0; i--) {
                ScheduleEntry cur = entries.get(i);
                if (cur.dialogId == dialogId && cur.topicId == topicId) {
                    entries.remove(i);
                    changed = true;
                }
            }
            if (changed) {
                saveEntries(entries);
            }
        }
    }

    public static void markRan(long dialogId, long topicId, long nowMs) {
        synchronized (LOCK) {
            List<ScheduleEntry> entries = getEntries();
            boolean changed = false;
            for (ScheduleEntry cur : entries) {
                if (cur.dialogId == dialogId && cur.topicId == topicId) {
                    cur.lastRunMs = nowMs;
                    changed = true;
                }
            }
            if (changed) {
                saveEntries(entries);
            }
        }
    }

    public static JSONArray exportToJson() {
        synchronized (LOCK) {
            return toJsonArray(getEntries());
        }
    }

    public static void importFromJson(JSONArray array) {
        synchronized (LOCK) {
            List<ScheduleEntry> parsed = parseJsonArray(array);
            saveEntries(parsed);
        }
    }

    private static List<ScheduleEntry> parseJsonArray(JSONArray array) {
        List<ScheduleEntry> result = new ArrayList<>();
        if (array == null) {
            return result;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null) {
                continue;
            }
            ScheduleEntry entry = new ScheduleEntry();
            entry.account = obj.optInt("account", 0);
            entry.dialogId = obj.optLong("dialogId", 0L);
            entry.topicId = obj.optLong("topicId", 0L);
            entry.title = obj.optString("title", "");
            int interval = obj.optInt("intervalDays", 7);
            entry.intervalDays = interval > 0 ? interval : 7;
            entry.includeMedia = obj.optBoolean("includeMedia", true);
            entry.incremental = obj.optBoolean("incremental", true);
            entry.lastRunMs = obj.optLong("lastRunMs", 0L);
            entry.enabled = obj.optBoolean("enabled", true);
            if (entry.dialogId != 0L) {
                result.add(entry);
            }
        }
        return result;
    }

    private static JSONArray toJsonArray(List<ScheduleEntry> entries) {
        JSONArray array = new JSONArray();
        if (entries == null) {
            return array;
        }
        for (ScheduleEntry entry : entries) {
            if (entry == null || entry.dialogId == 0L) {
                continue;
            }
            try {
                JSONObject obj = new JSONObject();
                obj.put("account", entry.account);
                obj.put("dialogId", entry.dialogId);
                obj.put("topicId", entry.topicId);
                obj.put("title", entry.title != null ? entry.title : "");
                obj.put("intervalDays", entry.intervalDays > 0 ? entry.intervalDays : 7);
                obj.put("includeMedia", entry.includeMedia);
                obj.put("incremental", entry.incremental);
                obj.put("lastRunMs", entry.lastRunMs);
                obj.put("enabled", entry.enabled);
                array.put(obj);
            } catch (Throwable t) {
                FileLog.e("HelixArchiveScheduleStore serialize error", t);
            }
        }
        return array;
    }
}
