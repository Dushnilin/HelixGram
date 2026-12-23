package app.helixgram.privacy;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import app.helixgram.HelixConfig;

public final class PerChatGhostManager {

    public static final int MODE_DEFAULT = 0;
    public static final int MODE_FORCE_GHOST = 1;
    public static final int MODE_FORCE_NORMAL = 2;

    public static final class ChatGhostRule {
        public int readMode;
        public int typingMode;
        public int storiesMode;

        public ChatGhostRule() {
            this(MODE_DEFAULT, MODE_DEFAULT, MODE_DEFAULT);
        }

        public ChatGhostRule(int readMode, int typingMode, int storiesMode) {
            this.readMode = clampMode(readMode);
            this.typingMode = clampMode(typingMode);
            this.storiesMode = clampMode(storiesMode);
        }

        public ChatGhostRule copy() {
            return new ChatGhostRule(readMode, typingMode, storiesMode);
        }

        public boolean isAllDefault() {
            return readMode == MODE_DEFAULT && typingMode == MODE_DEFAULT && storiesMode == MODE_DEFAULT;
        }
    }

    private static final Object LOCK = new Object();
    private static final ConcurrentHashMap<Long, ChatGhostRule> RULES = new ConcurrentHashMap<>();
    private static volatile boolean loaded = false;
    private static volatile String loadedRawJson;

    private PerChatGhostManager() {
    }

    public static ChatGhostRule getRule(long dialogId) {
        ensureLoaded();
        ChatGhostRule rule = RULES.get(dialogId);
        if (rule == null) {
            long absId = Math.abs(dialogId);
            if (absId != dialogId) {
                rule = RULES.get(absId);
            }
        }
        return rule != null ? rule.copy() : new ChatGhostRule();
    }

    public static void setRule(long dialogId, ChatGhostRule rule) {
        ensureLoaded();
        synchronized (LOCK) {
            if (rule == null || rule.isAllDefault()) {
                RULES.remove(dialogId);
                RULES.remove(Math.abs(dialogId));
            } else {
                RULES.put(dialogId, rule.copy());
            }
            persistLocked();
        }
    }

    public static boolean shouldBlockRead(long dialogId, boolean globalWouldBlock) {
        ChatGhostRule rule = getRule(dialogId);
        if (rule.readMode == MODE_FORCE_GHOST) {
            return true;
        }
        if (rule.readMode == MODE_FORCE_NORMAL) {
            return false;
        }
        return globalWouldBlock;
    }

    public static boolean shouldBlockTyping(long dialogId, boolean globalWouldBlock) {
        ChatGhostRule rule = getRule(dialogId);
        if (rule.typingMode == MODE_FORCE_GHOST) {
            return true;
        }
        if (rule.typingMode == MODE_FORCE_NORMAL) {
            return false;
        }
        return globalWouldBlock;
    }

    public static boolean shouldBlockStories(long dialogId, boolean globalWouldBlock) {
        ChatGhostRule rule = getRule(dialogId);
        if (rule.storiesMode == MODE_FORCE_GHOST) {
            return true;
        }
        if (rule.storiesMode == MODE_FORCE_NORMAL) {
            return false;
        }
        return globalWouldBlock;
    }

    public static void showDialog(Context ctx, long dialogId, Theme.ResourcesProvider rp) {
        if (ctx == null) {
            return;
        }
        ChatGhostRule working = getRule(dialogId);

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(4));

        TextSettingsCell readCell = new TextSettingsCell(ctx, rp);
        TextSettingsCell typingCell = new TextSettingsCell(ctx, rp);
        TextSettingsCell storiesCell = new TextSettingsCell(ctx, rp);

        readCell.setTextAndValue(getString(R.string.HelixPerChatGhostRead), getModeLabel(working.readMode), true);
        typingCell.setTextAndValue(getString(R.string.HelixPerChatGhostTyping), getModeLabel(working.typingMode), true);
        storiesCell.setTextAndValue(getString(R.string.HelixPerChatGhostStories), getModeLabel(working.storiesMode), false);

        readCell.setBackground(Theme.getSelectorDrawable(false));
        typingCell.setBackground(Theme.getSelectorDrawable(false));
        storiesCell.setBackground(Theme.getSelectorDrawable(false));

        readCell.setOnClickListener(v -> {
            working.readMode = nextMode(working.readMode);
            readCell.setTextAndValue(getString(R.string.HelixPerChatGhostRead), getModeLabel(working.readMode), true);
        });
        typingCell.setOnClickListener(v -> {
            working.typingMode = nextMode(working.typingMode);
            typingCell.setTextAndValue(getString(R.string.HelixPerChatGhostTyping), getModeLabel(working.typingMode), true);
        });
        storiesCell.setOnClickListener(v -> {
            working.storiesMode = nextMode(working.storiesMode);
            storiesCell.setTextAndValue(getString(R.string.HelixPerChatGhostStories), getModeLabel(working.storiesMode), false);
        });

        container.addView(readCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(typingCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        container.addView(storiesCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(getString(R.string.HelixPerChatGhost));
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            setRule(dialogId, working);
            Toast.makeText(ctx, getString(R.string.HelixPerChatGhostSaved), Toast.LENGTH_SHORT).show();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.create().show();
    }

    public static JSONObject exportToJson() {
        ensureLoaded();
        JSONObject root = new JSONObject();
        synchronized (LOCK) {
            for (Map.Entry<Long, ChatGhostRule> entry : RULES.entrySet()) {
                ChatGhostRule rule = entry.getValue();
                if (rule == null || rule.isAllDefault()) {
                    continue;
                }
                try {
                    JSONObject item = new JSONObject();
                    item.put("r", rule.readMode);
                    item.put("t", rule.typingMode);
                    item.put("s", rule.storiesMode);
                    root.put(String.valueOf(entry.getKey()), item);
                } catch (JSONException e) {
                    FileLog.e(e);
                }
            }
        }
        return root;
    }

    public static void importFromJson(JSONObject obj) {
        if (obj == null) {
            return;
        }
        synchronized (LOCK) {
            RULES.clear();
            parseIntoMapLocked(obj);
            persistLocked();
            loaded = true;
        }
    }

    private static void ensureLoaded() {
        HelixConfig.ensureLoaded();
        String raw = HelixConfig.perChatGhostRulesJson.String();
        if (loaded && TextUtils.equals(raw, loadedRawJson)) {
            return;
        }
        synchronized (LOCK) {
            raw = HelixConfig.perChatGhostRulesJson.String();
            if (loaded && TextUtils.equals(raw, loadedRawJson)) {
                return;
            }
            RULES.clear();
            if (!TextUtils.isEmpty(raw)) {
                try {
                    parseIntoMapLocked(new JSONObject(raw));
                } catch (JSONException e) {
                    FileLog.e(e);
                }
            }
            loadedRawJson = raw;
            loaded = true;
        }
    }

    private static void parseIntoMapLocked(JSONObject root) {
        Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            try {
                long dialogId = Long.parseLong(key);
                JSONObject item = root.optJSONObject(key);
                if (item != null) {
                    ChatGhostRule rule = new ChatGhostRule(
                            item.optInt("r", MODE_DEFAULT),
                            item.optInt("t", MODE_DEFAULT),
                            item.optInt("s", MODE_DEFAULT)
                    );
                    if (!rule.isAllDefault()) {
                        RULES.put(dialogId, rule);
                    }
                }
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private static void persistLocked() {
        JSONObject root = new JSONObject();
        for (Map.Entry<Long, ChatGhostRule> entry : RULES.entrySet()) {
            ChatGhostRule rule = entry.getValue();
            if (rule == null || rule.isAllDefault()) {
                continue;
            }
            try {
                JSONObject item = new JSONObject();
                item.put("r", rule.readMode);
                item.put("t", rule.typingMode);
                item.put("s", rule.storiesMode);
                root.put(String.valueOf(entry.getKey()), item);
            } catch (JSONException e) {
                FileLog.e(e);
            }
        }
        String serialized = root.toString();
        HelixConfig.perChatGhostRulesJson.setConfigString(serialized);
        loadedRawJson = serialized;
    }

    private static int clampMode(int mode) {
        if (mode == MODE_FORCE_GHOST || mode == MODE_FORCE_NORMAL) {
            return mode;
        }
        return MODE_DEFAULT;
    }

    private static int nextMode(int mode) {
        return (clampMode(mode) + 1) % 3;
    }

    private static String getModeLabel(int mode) {
        if (mode == MODE_FORCE_GHOST) {
            return getString(R.string.HelixPerChatGhostForceOn);
        }
        if (mode == MODE_FORCE_NORMAL) {
            return getString(R.string.HelixPerChatGhostForceOff);
        }
        return getString(R.string.HelixPerChatGhostDefault);
    }
}
