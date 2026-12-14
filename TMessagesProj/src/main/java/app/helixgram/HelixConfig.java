package app.helixgram;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tw.nekomimi.nekogram.config.ConfigItem;

public final class HelixConfig {
    public static final String PREFS_NAME = "nkmrcfg";
    public static final String NOTE_KEY_PREFIX = "helix_note_";
    public static final String VAULT_KEY_PREFIX = "helix_vault_";

    private static final Object LOCK = new Object();
    private static final List<ConfigItem> ITEMS = new ArrayList<>();
    private static volatile boolean loaded = false;
    private static SharedPreferences preferences;

    // Block 1: Content Freedom
    public static final ConfigItem allowSaveRestricted = addBool("helix_allowSaveRestricted", true);
    public static final ConfigItem smartReuploadForward = addBool("helix_smartReuploadForward", true);
    public static final ConfigItem smartForwardIncludeSource = addBool("helix_smartForwardIncludeSource", false);
    public static final ConfigItem allowScreenshotsEverywhere = addBool("helix_allowScreenshotsEverywhere", true);
    public static final ConfigItem blockScreenshotNotifications = addBool("helix_blockScreenshotNotifications", true);
    public static final ConfigItem allowSaveTtlMedia = addBool("helix_allowSaveTtlMedia", true);

    // Block 2: Chat Archiver (ZIP)
    public static final ConfigItem archiveIncludeDeleted = addBool("helix_archiveIncludeDeleted", true);
    public static final ConfigItem archiveMaxFileMb = addInt("helix_archiveMaxFileMb", 50);

    // Block 3: AI Tools
    public static final ConfigItem aiSummaryEnabled = addBool("helix_aiSummaryEnabled", true);
    public static final ConfigItem aiComposeEnabled = addBool("helix_aiComposeEnabled", true);
    public static final ConfigItem aiVoiceSummaryEnabled = addBool("helix_aiVoiceSummaryEnabled", true);

    // Block 4: Privacy & Control
    public static final ConfigItem blockAllAds = addBool("helix_blockAllAds", true);
    public static final ConfigItem stripExifOnSend = addBool("helix_stripExifOnSend", true);
    public static final ConfigItem cleanUrlTrackers = addBool("helix_cleanUrlTrackers", true);
    public static final ConfigItem hiddenVaultPin = addString("helix_vault_pin", "");
    public static final ConfigItem hiddenVaultDialogs = addString("helix_vault_dialogs", "");

    // Block 5: Power User QoL
    public static final ConfigItem enableContactNotes = addBool("helix_enableContactNotes", true);
    public static final ConfigItem enableProfileHistory = addBool("helix_enableProfileHistory", true);

    private HelixConfig() {
    }

    private static ConfigItem addBool(String key, boolean defaultValue) {
        ConfigItem item = new ConfigItem(key, ConfigItem.configTypeBool, defaultValue);
        ITEMS.add(item);
        return item;
    }

    private static ConfigItem addInt(String key, int defaultValue) {
        ConfigItem item = new ConfigItem(key, ConfigItem.configTypeInt, defaultValue);
        ITEMS.add(item);
        return item;
    }

    private static ConfigItem addString(String key, String defaultValue) {
        ConfigItem item = new ConfigItem(key, ConfigItem.configTypeString, defaultValue);
        ITEMS.add(item);
        return item;
    }

    public static SharedPreferences getPreferences() {
        ensureLoaded();
        return preferences;
    }

    public static void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (LOCK) {
            if (loaded) {
                return;
            }
            Context ctx = ApplicationLoader.applicationContext;
            if (ctx == null) {
                return;
            }
            preferences = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            for (ConfigItem item : ITEMS) {
                if (!preferences.contains(item.key)) {
                    item.value = item.defaultValue;
                    continue;
                }
                try {
                    if (item.type == ConfigItem.configTypeBool) {
                        item.value = preferences.getBoolean(item.key, (Boolean) item.defaultValue);
                    } else if (item.type == ConfigItem.configTypeInt) {
                        item.value = preferences.getInt(item.key, (Integer) item.defaultValue);
                    } else if (item.type == ConfigItem.configTypeString) {
                        item.value = preferences.getString(item.key, (String) item.defaultValue);
                    }
                } catch (Exception ignored) {
                    item.value = item.defaultValue;
                }
            }
            loaded = true;
        }
    }

    public static void reload() {
        synchronized (LOCK) {
            loaded = false;
        }
        ensureLoaded();
    }

    public static Map<String, Integer> getConfigTypes() {
        Map<String, Integer> map = new HashMap<>();
        for (ConfigItem item : ITEMS) {
            map.put(item.key, item.type);
        }
        return map;
    }

    // Contact & Chat Local Notes (stored in nkmrcfg so CloudSettingsHelper syncs them automatically)
    public static String getNote(long dialogId) {
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return "";
        }
        return prefs.getString(NOTE_KEY_PREFIX + dialogId, "");
    }

    public static void setNote(long dialogId, String note) {
        SharedPreferences prefs = getPreferences();
        if (prefs == null) {
            return;
        }
        String cleaned = note == null ? "" : note.trim();
        if (cleaned.isEmpty()) {
            prefs.edit().remove(NOTE_KEY_PREFIX + dialogId).apply();
        } else {
            prefs.edit().putString(NOTE_KEY_PREFIX + dialogId, cleaned).apply();
        }
    }

    // Hidden Vault Dialog IDs
    public static Set<Long> getHiddenDialogIds() {
        ensureLoaded();
        Set<Long> result = new HashSet<>();
        String raw = hiddenVaultDialogs.String();
        if (TextUtils.isEmpty(raw)) {
            return result;
        }
        String[] parts = raw.split(",");
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                try {
                    result.add(Long.parseLong(trimmed));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return result;
    }

    public static boolean isDialogHidden(long dialogId) {
        return getHiddenDialogIds().contains(dialogId);
    }

    public static void setDialogHidden(long dialogId, boolean hidden) {
        Set<Long> set = getHiddenDialogIds();
        if (hidden) {
            set.add(dialogId);
        } else {
            set.remove(dialogId);
        }
        StringBuilder sb = new StringBuilder();
        for (Long id : set) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        hiddenVaultDialogs.setConfigString(sb.toString());
    }
}
