package app.helixgram.privacy;

import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.helixgram.HelixConfig;

public final class UrlTrackerCleaner {

    private static final Set<String> TRACKING_PARAMS = new HashSet<>(Arrays.asList(
            "fbclid",
            "gclid",
            "dclid",
            "gbraid",
            "wbraid",
            "yclid",
            "ysclid",
            "ymclid",
            "mc_cid",
            "mc_eid",
            "igshid",
            "igsh",
            "si",
            "ref_src",
            "ref_url",
            "spm",
            "scm",
            "mkt_tok",
            "msclkid",
            "ttclid",
            "twclid",
            "_hsenc",
            "_hsmi",
            "vero_id",
            "oly_enc_id",
            "oly_anon_id",
            "rb_clickid",
            "wickedid",
            "epik",
            "srsltid"
    ));

    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://[^\\s<>\"'\\]\\[]+",
            Pattern.CASE_INSENSITIVE
    );

    private UrlTrackerCleaner() {
    }

    public static Uri cleanUri(Uri uri) {
        if (uri == null || !HelixConfig.cleanUrlTrackers.Bool()) {
            return uri;
        }
        try {
            String scheme = uri.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                return uri;
            }
            String host = uri.getHost();
            if (TextUtils.isEmpty(host)) {
                return uri;
            }
            String encodedQuery = uri.getEncodedQuery();
            if (TextUtils.isEmpty(encodedQuery)) {
                return uri;
            }

            String lowerHost = host.toLowerCase(Locale.ROOT);
            String[] pairs = encodedQuery.split("&", -1);
            List<String> kept = new ArrayList<>(pairs.length);
            boolean changed = false;

            for (String pair : pairs) {
                if (pair.isEmpty()) {
                    changed = true;
                    continue;
                }
                int eqIndex = pair.indexOf('=');
                String rawKey = eqIndex >= 0 ? pair.substring(0, eqIndex) : pair;
                String decodedKey = Uri.decode(rawKey);
                if (isTrackingParam(decodedKey, lowerHost)) {
                    changed = true;
                } else {
                    kept.add(pair);
                }
            }

            if (!changed) {
                return uri;
            }

            String newQuery = kept.isEmpty() ? null : TextUtils.join("&", kept);
            return uri.buildUpon().encodedQuery(newQuery).build();
        } catch (Exception ignored) {
            return uri;
        }
    }

    public static String cleanUrlString(String url) {
        if (TextUtils.isEmpty(url) || !HelixConfig.cleanUrlTrackers.Bool()) {
            return url;
        }
        try {
            Uri parsed = Uri.parse(url);
            String scheme = parsed.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                return url;
            }
            if (TextUtils.isEmpty(parsed.getHost())) {
                return url;
            }
            Uri cleaned = cleanUri(parsed);
            return cleaned == parsed ? url : cleaned.toString();
        } catch (Exception ignored) {
            return url;
        }
    }

    public static CharSequence cleanUrlsInText(CharSequence text) {
        if (TextUtils.isEmpty(text) || !HelixConfig.cleanUrlTrackers.Bool()) {
            return text;
        }
        try {
            Matcher matcher = URL_PATTERN.matcher(text);
            List<int[]> ranges = null;
            List<String> replacements = null;

            while (matcher.find()) {
                int start = matcher.start();
                int end = trimTrailingPunctuation(text, start, matcher.end());
                if (end <= start) {
                    continue;
                }
                String rawUrl = text.subSequence(start, end).toString();
                String cleanedUrl = cleanUrlString(rawUrl);
                if (!TextUtils.equals(rawUrl, cleanedUrl)) {
                    if (ranges == null) {
                        ranges = new ArrayList<>();
                        replacements = new ArrayList<>();
                    }
                    ranges.add(new int[]{start, end});
                    replacements.add(cleanedUrl);
                }
            }

            if (ranges == null) {
                return text;
            }

            if (text instanceof Spanned) {
                SpannableStringBuilder ssb = new SpannableStringBuilder(text);
                for (int i = ranges.size() - 1; i >= 0; i--) {
                    int[] range = ranges.get(i);
                    ssb.replace(range[0], range[1], replacements.get(i));
                }
                return ssb;
            } else {
                StringBuilder sb = new StringBuilder(text);
                for (int i = ranges.size() - 1; i >= 0; i--) {
                    int[] range = ranges.get(i);
                    sb.replace(range[0], range[1], replacements.get(i));
                }
                return sb.toString();
            }
        } catch (Exception ignored) {
            return text;
        }
    }

    private static int trimTrailingPunctuation(CharSequence text, int start, int end) {
        while (end > start) {
            char c = text.charAt(end - 1);
            if (c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?' || c == '"' || c == '\'') {
                end--;
            } else if (c == ')' && countChar(text, start, end, ')') > countChar(text, start, end, '(')) {
                end--;
            } else {
                break;
            }
        }
        return end;
    }

    private static int countChar(CharSequence text, int start, int end, char target) {
        int count = 0;
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == target) {
                count++;
            }
        }
        return count;
    }

    private static boolean isTrackingParam(String key, String lowerHost) {
        if (TextUtils.isEmpty(key)) {
            return false;
        }
        String lowerKey = key.toLowerCase(Locale.ROOT);
        if (lowerKey.startsWith("utm_")) {
            return true;
        }
        if (TRACKING_PARAMS.contains(lowerKey)) {
            return true;
        }
        if ("pp".equals(lowerKey) && isYouTubeHost(lowerHost)) {
            return true;
        }
        return "s".equals(lowerKey) && isXOrTwitterHost(lowerHost);
    }

    private static boolean isYouTubeHost(String host) {
        return "youtu.be".equals(host)
                || "youtube.com".equals(host)
                || host.endsWith(".youtube.com");
    }

    private static boolean isXOrTwitterHost(String host) {
        return "x.com".equals(host)
                || host.endsWith(".x.com")
                || "twitter.com".equals(host)
                || host.endsWith(".twitter.com");
    }
}
