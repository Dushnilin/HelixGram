package app.helixgram.privacy;

import android.text.TextUtils;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_keyboard;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import app.helixgram.HelixConfig;

public final class ChannelAdFilter {

    public static final class FilterRule {
        public String id;
        public String pattern;
        public boolean isRegex;
        public boolean enabled;
        public String note;
        public long senderId;

        public FilterRule() {
            this.id = UUID.randomUUID().toString();
            this.pattern = "";
            this.isRegex = false;
            this.enabled = true;
            this.note = "";
            this.senderId = 0L;
        }

        public FilterRule(String id, String pattern, boolean isRegex, boolean enabled, String note, long senderId) {
            this.id = TextUtils.isEmpty(id) ? UUID.randomUUID().toString() : id;
            this.pattern = pattern == null ? "" : pattern;
            this.isRegex = isRegex;
            this.enabled = enabled;
            this.note = note == null ? "" : note;
            this.senderId = senderId;
        }

        public FilterRule copy() {
            return new FilterRule(id, pattern, isRegex, enabled, note, senderId);
        }

        public String displayLabel() {
            if (!TextUtils.isEmpty(note)) {
                return note.trim();
            }
            if (!TextUtils.isEmpty(pattern)) {
                return pattern.trim();
            }
            if (senderId != 0L) {
                return "ID " + senderId;
            }
            return "rule";
        }
    }

    private static final int MATCH_CACHE_SIZE = 2048;
    private static final Pattern INVALID_REGEX_SENTINEL = Pattern.compile("$^");

    private static final Object RULES_LOCK = new Object();
    private static final ConcurrentHashMap<String, Pattern> PATTERN_CACHE = new ConcurrentHashMap<>();
    private static final LruCache<String, String> MATCH_CACHE = new LruCache<>(MATCH_CACHE_SIZE);
    private static final Set<String> REVEALED = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static volatile List<FilterRule> cachedRules;
    private static volatile String cachedRawJson;

    private ChannelAdFilter() {
    }

    public static String matchRuleLabel(MessageObject msg) {
        HelixConfig.ensureLoaded();
        if (msg == null || msg.messageOwner == null || !HelixConfig.channelAdFilterEnabled.Bool()) {
            return null;
        }
        long dialogId = msg.getDialogId();
        if (dialogId >= 0 || msg.isOutOwner()) {
            return null;
        }
        int msgId = msg.getId();
        if (isRevealed(dialogId, msgId)) {
            return null;
        }

        String cacheKey = dialogId + ":" + msgId + ":" + msg.messageOwner.edit_date;
        String cached = MATCH_CACHE.get(cacheKey);
        if (cached != null) {
            return cached.isEmpty() ? null : cached;
        }

        List<FilterRule> rules = getRulesSnapshot();
        String matched = evaluateRules(msg, rules);
        MATCH_CACHE.put(cacheKey, matched != null ? matched : "");
        return matched;
    }

    public static boolean isHiddenCompletely(MessageObject msg) {
        return matchRuleLabel(msg) != null && HelixConfig.channelAdFilterMode.Int() == 0;
    }

    public static boolean isCollapsedStub(MessageObject msg) {
        return matchRuleLabel(msg) != null && HelixConfig.channelAdFilterMode.Int() == 1;
    }

    public static void revealMessage(long dialogId, int msgId) {
        REVEALED.add(revealKey(dialogId, msgId));
    }

    public static boolean isRevealed(long dialogId, int msgId) {
        return REVEALED.contains(revealKey(dialogId, msgId));
    }

    public static List<FilterRule> getRules() {
        List<FilterRule> snapshot = getRulesSnapshot();
        List<FilterRule> copy = new ArrayList<>(snapshot.size());
        for (FilterRule rule : snapshot) {
            copy.add(rule.copy());
        }
        return copy;
    }

    public static void saveRules(List<FilterRule> rules) {
        JSONArray array = toJsonArray(rules);
        String serialized = array.toString();
        HelixConfig.ensureLoaded();
        HelixConfig.channelAdFilterRulesJson.setConfigString(serialized);
        synchronized (RULES_LOCK) {
            List<FilterRule> normalized = new ArrayList<>();
            if (rules != null) {
                for (FilterRule rule : rules) {
                    if (rule != null) {
                        normalized.add(rule.copy());
                    }
                }
            }
            cachedRules = Collections.unmodifiableList(normalized);
            cachedRawJson = serialized;
        }
        invalidateCache();
    }

    public static void resetDefaults() {
        saveRules(buildDefaultRules());
    }

    public static void invalidateCache() {
        PATTERN_CACHE.clear();
        MATCH_CACHE.evictAll();
        synchronized (RULES_LOCK) {
            cachedRules = null;
            cachedRawJson = null;
        }
    }

    public static JSONArray exportRulesJson() {
        return toJsonArray(getRulesSnapshot());
    }

    public static void importRulesJson(JSONArray array) {
        if (array == null) {
            return;
        }
        List<FilterRule> parsed = parseJsonArray(array);
        saveRules(parsed);
    }

    private static String revealKey(long dialogId, int msgId) {
        return dialogId + ":" + msgId;
    }

    private static List<FilterRule> getRulesSnapshot() {
        HelixConfig.ensureLoaded();
        String raw = HelixConfig.channelAdFilterRulesJson.String();
        List<FilterRule> current = cachedRules;
        if (current != null && TextUtils.equals(raw, cachedRawJson)) {
            return current;
        }
        synchronized (RULES_LOCK) {
            raw = HelixConfig.channelAdFilterRulesJson.String();
            if (cachedRules != null && TextUtils.equals(raw, cachedRawJson)) {
                return cachedRules;
            }
            List<FilterRule> loaded;
            if (TextUtils.isEmpty(raw)) {
                loaded = buildDefaultRules();
            } else {
                try {
                    loaded = parseJsonArray(new JSONArray(raw));
                } catch (JSONException e) {
                    FileLog.e(e);
                    loaded = buildDefaultRules();
                }
            }
            cachedRules = Collections.unmodifiableList(loaded);
            cachedRawJson = raw;
            return cachedRules;
        }
    }

    private static List<FilterRule> buildDefaultRules() {
        List<FilterRule> defaults = new ArrayList<>();
        defaults.add(new FilterRule("def_erid", "erid:", false, true, "erid", 0L));
        defaults.add(new FilterRule("def_ad_tag", "#реклама", false, true, "#реклама", 0L));
        defaults.add(new FilterRule("def_ad_word", "Реклама.", false, true, "Реклама", 0L));
        defaults.add(new FilterRule("def_inn", "ИНН \\d{10,12}", true, true, "ИНН", 0L));
        defaults.add(new FilterRule("def_promo", "промокод", false, true, "промокод", 0L));
        defaults.add(new FilterRule("def_subscribe", "подписывайся", false, true, "подписывайся", 0L));
        return defaults;
    }

    private static List<FilterRule> parseJsonArray(JSONArray array) {
        List<FilterRule> list = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.optJSONObject(i);
            if (obj == null) {
                continue;
            }
            FilterRule rule = new FilterRule(
                    obj.optString("id", ""),
                    obj.optString("pattern", ""),
                    obj.optBoolean("isRegex", false),
                    obj.optBoolean("enabled", true),
                    obj.optString("note", ""),
                    obj.optLong("senderId", 0L)
            );
            if (!TextUtils.isEmpty(rule.pattern) || rule.senderId != 0L) {
                list.add(rule);
            }
        }
        return list;
    }

    private static JSONArray toJsonArray(List<FilterRule> rules) {
        JSONArray array = new JSONArray();
        if (rules == null) {
            return array;
        }
        for (FilterRule rule : rules) {
            if (rule == null) {
                continue;
            }
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", TextUtils.isEmpty(rule.id) ? UUID.randomUUID().toString() : rule.id);
                obj.put("pattern", rule.pattern == null ? "" : rule.pattern);
                obj.put("isRegex", rule.isRegex);
                obj.put("enabled", rule.enabled);
                obj.put("note", rule.note == null ? "" : rule.note);
                if (rule.senderId != 0L) {
                    obj.put("senderId", rule.senderId);
                }
                array.put(obj);
            } catch (JSONException e) {
                FileLog.e(e);
            }
        }
        return array;
    }

    private static String evaluateRules(MessageObject msg, List<FilterRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return null;
        }

        long senderId = msg.getSenderId();
        long fromChatId = msg.getFromChatId();

        List<String> textCandidates = null;
        List<String> lowerCandidates = null;

        for (FilterRule rule : rules) {
            if (rule == null || !rule.enabled) {
                continue;
            }

            if (rule.senderId != 0L && (senderId == rule.senderId || fromChatId == rule.senderId)) {
                return rule.displayLabel();
            }

            if (TextUtils.isEmpty(rule.pattern)) {
                continue;
            }

            if (textCandidates == null) {
                textCandidates = collectTextCandidates(msg);
            }
            if (textCandidates.isEmpty()) {
                continue;
            }

            if (rule.isRegex) {
                Pattern compiled = getCompiledPattern(rule.pattern);
                if (compiled == null) {
                    continue;
                }
                for (int i = 0; i < textCandidates.size(); i++) {
                    if (compiled.matcher(textCandidates.get(i)).find()) {
                        return rule.displayLabel();
                    }
                }
            } else {
                if (lowerCandidates == null) {
                    lowerCandidates = new ArrayList<>(textCandidates.size());
                    for (int i = 0; i < textCandidates.size(); i++) {
                        lowerCandidates.add(textCandidates.get(i).toLowerCase(Locale.ROOT));
                    }
                }
                String needle = rule.pattern.toLowerCase(Locale.ROOT);
                if (needle.isEmpty()) {
                    continue;
                }
                for (int i = 0; i < lowerCandidates.size(); i++) {
                    if (lowerCandidates.get(i).contains(needle)) {
                        return rule.displayLabel();
                    }
                }
            }
        }
        return null;
    }

    private static List<String> collectTextCandidates(MessageObject msg) {
        ArrayList<String> list = new ArrayList<>(4);
        if (!TextUtils.isEmpty(msg.messageText)) {
            list.add(msg.messageText.toString());
        }
        if (!TextUtils.isEmpty(msg.caption)) {
            list.add(msg.caption.toString());
        }
        if (msg.messageOwner != null) {
            String ownerMsg = msg.messageOwner.message;
            if (!TextUtils.isEmpty(ownerMsg) && (list.isEmpty() || !TextUtils.equals(list.get(0), ownerMsg))) {
                list.add(ownerMsg);
            }
            if (msg.messageOwner.reply_markup instanceof TLRPC.TL_replyInlineMarkup) {
                TLRPC.TL_replyInlineMarkup markup = (TLRPC.TL_replyInlineMarkup) msg.messageOwner.reply_markup;
                if (markup.rows != null) {
                    for (int r = 0; r < markup.rows.size(); r++) {
                        TL_keyboard.KeyboardInlineButtonRow row = markup.rows.get(r);
                        if (row == null || row.buttons == null) {
                            continue;
                        }
                        for (int b = 0; b < row.buttons.size(); b++) {
                            TL_keyboard.KeyboardInlineButton btn = row.buttons.get(b);
                            if (btn == null) {
                                continue;
                            }
                            if (!TextUtils.isEmpty(btn.text)) {
                                list.add(btn.text);
                            }
                            String url = btn.getUrl();
                            if (!TextUtils.isEmpty(url)) {
                                list.add(url);
                            }
                        }
                    }
                }
            }
        }
        return list;
    }

    private static Pattern getCompiledPattern(String regex) {
        if (TextUtils.isEmpty(regex)) {
            return null;
        }
        Pattern cached = PATTERN_CACHE.get(regex);
        if (cached != null) {
            return cached == INVALID_REGEX_SENTINEL ? null : cached;
        }
        Pattern compiled;
        try {
            compiled = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        } catch (PatternSyntaxException | IllegalArgumentException e) {
            FileLog.e("ChannelAdFilter invalid regex: " + regex, e);
            compiled = INVALID_REGEX_SENTINEL;
        }
        PATTERN_CACHE.putIfAbsent(regex, compiled);
        return compiled == INVALID_REGEX_SENTINEL ? null : compiled;
    }
}
