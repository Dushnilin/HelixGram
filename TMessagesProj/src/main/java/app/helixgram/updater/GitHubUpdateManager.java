package app.helixgram.updater;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tw.nekomimi.nekogram.helpers.remote.UpdateHelper;
import xyz.nextalone.nagram.NaConfig;

public final class GitHubUpdateManager {

    public static final String REPO_OWNER = "Dushnilin";
    public static final String REPO_NAME = "HelixGram";
    private static final String API_LATEST_RELEASE = "https://api.github.com/repos/" + REPO_OWNER + "/" + REPO_NAME + "/releases/latest";
    private static final String API_ALL_RELEASES = "https://api.github.com/repos/" + REPO_OWNER + "/" + REPO_NAME + "/releases?per_page=10";
    private static final String USER_AGENT = "HelixGram-Android/" + BuildConfig.VERSION_NAME;

    private static final String PREFS_NAME = "helix_github_updater";
    private static final String KEY_LAST_CHECK = "last_check_time";
    private static final String KEY_DISMISSED_TAG = "dismissed_tag";
    private static final String KEY_DISMISSED_TIME = "dismissed_time";
    private static final String KEY_ETAG_PREFIX = "etag_";
    private static final String KEY_CACHE_PREFIX = "cache_json_";

    private static final long AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;
    private static final long REMIND_LATER_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    private static final int MAX_REDIRECTS = 8;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 30000;

    private static final Pattern APK_VERSION_CODE_PATTERN =
            Pattern.compile("-(\\d+)-(?:arm64-v8a|armeabi-v7a|x86_64|x86|universal)\\.apk$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIGITS_PATTERN = Pattern.compile("\\d+");

    private static final GitHubUpdateManager INSTANCE = new GitHubUpdateManager();

    public enum DownloadState {
        IDLE,
        DOWNLOADING,
        VERIFYING,
        READY
    }

    private final AtomicBoolean checking = new AtomicBoolean(false);
    private volatile ReleaseInfo latestRelease;
    private volatile DownloadState downloadState = DownloadState.IDLE;
    private volatile float downloadProgress = 0f;
    private volatile int downloadPercent = 0;
    private volatile long downloadedBytes = 0L;
    private volatile long totalBytes = 0L;
    private volatile File readyApkFile;
    private volatile String readyReleaseTag;
    private volatile String lastDownloadError;
    private volatile AtomicBoolean activeDownloadCancel;

    private GitHubUpdateManager() {
    }

    public static GitHubUpdateManager getInstance() {
        return INSTANCE;
    }

    public ReleaseInfo getLatestRelease() {
        return latestRelease;
    }

    public boolean isUpdateAvailable() {
        ReleaseInfo r = latestRelease;
        return r != null && isNewerRelease(r, false);
    }

    public DownloadState getDownloadState() {
        return downloadState;
    }

    public boolean isDownloading() {
        DownloadState s = downloadState;
        return s == DownloadState.DOWNLOADING || s == DownloadState.VERIFYING;
    }

    public boolean isVerifying() {
        return downloadState == DownloadState.VERIFYING;
    }

    public boolean isReadyToInstall() {
        File f = readyApkFile;
        ReleaseInfo r = latestRelease;
        return downloadState == DownloadState.READY
                && f != null
                && f.exists()
                && r != null
                && TextUtils.equals(readyReleaseTag, r.tagName);
    }

    public float getDownloadProgress() {
        return downloadProgress;
    }

    public int getDownloadPercent() {
        return downloadPercent;
    }

    public long getDownloadedBytes() {
        return downloadedBytes;
    }

    public long getTotalBytes() {
        return totalBytes;
    }

    public File getReadyApkFile() {
        return isReadyToInstall() ? readyApkFile : null;
    }

    public String getLastDownloadError() {
        return lastDownloadError;
    }

    private void notifyUpdateAvailable() {
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateAvailable));
    }

    private void notifyUpdateLoading() {
        AndroidUtilities.runOnUIThread(() ->
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.appUpdateLoading));
    }

    public void startBackgroundDownload(Activity activity, ReleaseInfo info, boolean autoInstallOnComplete) {
        if (info == null) {
            return;
        }
        if (isDownloading()) {
            return;
        }
        if (isReadyToInstall() && TextUtils.equals(readyReleaseTag, info.tagName)) {
            if (autoInstallOnComplete && activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                installApk(activity, readyApkFile);
            }
            notifyUpdateAvailable();
            return;
        }

        latestRelease = info;
        downloadState = DownloadState.DOWNLOADING;
        downloadProgress = 0f;
        downloadPercent = 0;
        downloadedBytes = 0L;
        totalBytes = info.apkSize;
        lastDownloadError = null;
        notifyUpdateAvailable();
        notifyUpdateLoading();

        final WeakReference<Activity> activityRef = new WeakReference<>(activity);
        activeDownloadCancel = downloadAndVerifyApk(info, new DownloadCallback() {
            @Override
            public void onProgress(long downloaded, long total, int percent) {
                downloadedBytes = downloaded;
                totalBytes = total > 0L ? total : info.apkSize;
                downloadPercent = Math.max(0, percent);
                downloadProgress = totalBytes > 0L ? Math.min(1f, downloaded / (float) totalBytes) : 0f;
                notifyUpdateLoading();
            }

            @Override
            public void onVerifying() {
                downloadState = DownloadState.VERIFYING;
                downloadProgress = 1f;
                downloadPercent = 100;
                notifyUpdateLoading();
            }

            @Override
            public void onComplete(File apkFile) {
                activeDownloadCancel = null;
                readyApkFile = apkFile;
                readyReleaseTag = info.tagName;
                downloadState = DownloadState.READY;
                downloadProgress = 1f;
                downloadPercent = 100;
                lastDownloadError = null;
                notifyUpdateAvailable();
                if (autoInstallOnComplete) {
                    Activity a = activityRef.get();
                    if (a != null && !a.isFinishing() && !a.isDestroyed()) {
                        installApk(a, apkFile);
                    }
                }
            }

            @Override
            public void onCancelled() {
                activeDownloadCancel = null;
                downloadState = DownloadState.IDLE;
                downloadProgress = 0f;
                downloadPercent = 0;
                notifyUpdateAvailable();
            }

            @Override
            public void onError(String message) {
                activeDownloadCancel = null;
                downloadState = DownloadState.IDLE;
                downloadProgress = 0f;
                downloadPercent = 0;
                lastDownloadError = message;
                notifyUpdateAvailable();
                Activity a = activityRef.get();
                if (autoInstallOnComplete && a != null && !a.isFinishing() && !a.isDestroyed()) {
                    Toast.makeText(
                            a,
                            LocaleController.formatString(R.string.HelixUpdateDownloadError, message),
                            Toast.LENGTH_LONG
                    ).show();
                }
            }
        });
    }

    public void cancelBackgroundDownload() {
        AtomicBoolean token = activeDownloadCancel;
        if (token != null) {
            token.set(true);
            activeDownloadCancel = null;
        }
        if (downloadState == DownloadState.DOWNLOADING || downloadState == DownloadState.VERIFYING) {
            downloadState = DownloadState.IDLE;
            downloadProgress = 0f;
            downloadPercent = 0;
            notifyUpdateAvailable();
        }
    }

    public static final class ReleaseInfo {
        public final String tagName;
        public final String releaseName;
        public final String changelog;
        public final String htmlUrl;
        public final boolean prerelease;
        public final int versionCode;
        public final String apkName;
        public final String apkUrl;
        public final long apkSize;
        public final String apkAbi;
        public final String checksumsUrl;
        public final String expectedSha256;

        public ReleaseInfo(
                String tagName,
                String releaseName,
                String changelog,
                String htmlUrl,
                boolean prerelease,
                int versionCode,
                String apkName,
                String apkUrl,
                long apkSize,
                String apkAbi,
                String checksumsUrl,
                String expectedSha256
        ) {
            this.tagName = tagName;
            this.releaseName = releaseName;
            this.changelog = changelog;
            this.htmlUrl = htmlUrl;
            this.prerelease = prerelease;
            this.versionCode = versionCode;
            this.apkName = apkName;
            this.apkUrl = apkUrl;
            this.apkSize = apkSize;
            this.apkAbi = apkAbi;
            this.checksumsUrl = checksumsUrl;
            this.expectedSha256 = expectedSha256;
        }
    }

    public interface DownloadCallback {
        void onProgress(long downloadedBytes, long totalBytes, int percent);

        void onVerifying();

        void onComplete(File apkFile);

        void onCancelled();

        void onError(String message);
    }

    private SharedPreferences getPrefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public void markDismissed(String tagName) {
        if (TextUtils.isEmpty(tagName)) {
            return;
        }
        getPrefs().edit()
                .putString(KEY_DISMISSED_TAG, tagName)
                .putLong(KEY_DISMISSED_TIME, System.currentTimeMillis())
                .apply();
    }

    public void clearCachedUpdates() {
        cancelBackgroundDownload();
        latestRelease = null;
        readyApkFile = null;
        readyReleaseTag = null;
        downloadState = DownloadState.IDLE;
        downloadProgress = 0f;
        downloadPercent = 0;
        lastDownloadError = null;
        notifyUpdateAvailable();
        Utilities.globalQueue.postRunnable(() -> {
            File dir = getUpdatesDir();
            if (dir.exists() && dir.isDirectory()) {
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File f : files) {
                        if (!f.delete()) {
                            f.deleteOnExit();
                        }
                    }
                }
            }
        });
    }

    public File getUpdatesDir() {
        return new File(ApplicationLoader.applicationContext.getCacheDir(), "helix_updates");
    }

    public File getCachedApkFile(ReleaseInfo info) {
        if (info == null || TextUtils.isEmpty(info.apkName)) {
            return null;
        }
        return new File(getUpdatesDir(), sanitizeFileName(info.apkName));
    }

    public boolean hasCachedApkMatchingSize(ReleaseInfo info) {
        File file = getCachedApkFile(info);
        if (file == null || !file.exists() || file.length() <= 0L) {
            return false;
        }
        return info.apkSize <= 0L || file.length() == info.apkSize;
    }

    public void checkForUpdate(Activity activity, boolean force, boolean updateAlways, Browser.Progress progress) {
        int channel = NaConfig.INSTANCE.getAutoUpdateChannel().Int();
        if (!force && channel == UpdateHelper.UPDATE_OFF) {
            return;
        }
        SharedPreferences prefs = getPrefs();
        boolean includePrereleases = channel == UpdateHelper.UPDATE_CHANNEL_BETA;
        if (!force) {
            long lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L);
            if (Math.abs(System.currentTimeMillis() - lastCheck) < AUTO_CHECK_INTERVAL_MS) {
                restoreCachedReleaseIfNeeded(includePrereleases);
                return;
            }
        }
        if (!checking.compareAndSet(false, true)) {
            if (progress != null) {
                AndroidUtilities.runOnUIThread(progress::end);
            }
            return;
        }
        if (progress != null) {
            AndroidUtilities.runOnUIThread(progress::init);
        }

        Utilities.globalQueue.postRunnable(() -> {
            ReleaseInfo found = null;
            String errorMessage = null;
            try {
                found = fetchLatestRelease(includePrereleases);
                long now = System.currentTimeMillis();
                prefs.edit().putLong(KEY_LAST_CHECK, now).apply();
                SharedConfig.lastUpdateCheckTime = now;
                SharedConfig.setNewAppVersionAvailable(null);
            } catch (Exception e) {
                FileLog.e("HelixGram GitHub update check failed", e);
                errorMessage = !TextUtils.isEmpty(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
            }

            final ReleaseInfo release = found;
            final String error = errorMessage;
            AndroidUtilities.runOnUIThread(() -> {
                checking.set(false);
                if (progress != null) {
                    progress.end();
                }
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }

                if (release != null && isNewerRelease(release, updateAlways)) {
                    latestRelease = release;
                    if (readyApkFile != null && !TextUtils.equals(readyReleaseTag, release.tagName)) {
                        readyApkFile = null;
                        readyReleaseTag = null;
                        if (downloadState == DownloadState.READY) {
                            downloadState = DownloadState.IDLE;
                        }
                    }
                    notifyUpdateAvailable();
                    if (force) {
                        try {
                            new GitHubUpdateDialog(activity, release).show();
                        } catch (Exception e) {
                            FileLog.e("HelixGram GitHubUpdateDialog show failed", e);
                        }
                    }
                    return;
                }

                if (latestRelease != null && !isNewerRelease(latestRelease, false)) {
                    latestRelease = null;
                    notifyUpdateAvailable();
                }

                if (force) {
                    if (error != null) {
                        AlertsCreator.createSimpleAlert(
                                activity,
                                LocaleController.getString(R.string.ErrorOccurred) + "\n" + error
                        ).show();
                    } else {
                        showUpToDateFeedback(activity);
                    }
                }
            });
        });
    }

    private void showUpToDateFeedback(Activity activity) {
        if (activity instanceof LaunchActivity) {
            BaseFragment fragment = ((LaunchActivity) activity).getLastFragment();
            if (fragment != null) {
                BulletinFactory.of(fragment)
                        .createSimpleBulletin(R.raw.done, LocaleController.getString(R.string.YourVersionIsLatestNax))
                        .show();
                return;
            }
        }
        Toast.makeText(activity, LocaleController.getString(R.string.YourVersionIsLatestNax), Toast.LENGTH_SHORT).show();
    }

    private boolean isRecentlyDismissed(String tagName) {
        if (TextUtils.isEmpty(tagName)) {
            return false;
        }
        SharedPreferences prefs = getPrefs();
        String dismissedTag = prefs.getString(KEY_DISMISSED_TAG, "");
        long dismissedTime = prefs.getLong(KEY_DISMISSED_TIME, 0L);
        return tagName.equals(dismissedTag)
                && Math.abs(System.currentTimeMillis() - dismissedTime) < REMIND_LATER_INTERVAL_MS;
    }

    private void restoreCachedReleaseIfNeeded(boolean includePrereleases) {
        if (latestRelease != null) {
            if (isNewerRelease(latestRelease, false)) {
                notifyUpdateAvailable();
            }
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            try {
                SharedPreferences prefs = getPrefs();
                String cacheKey = includePrereleases ? "beta" : "release";
                ReleaseInfo parsed = null;
                String body = prefs.getString(KEY_CACHE_PREFIX + cacheKey, null);
                if (!includePrereleases && !TextUtils.isEmpty(body)) {
                    parsed = parseReleaseInfo(new JSONObject(body));
                }
                if (parsed == null) {
                    String listBody = prefs.getString(KEY_CACHE_PREFIX + cacheKey + "_list", null);
                    if (!TextUtils.isEmpty(listBody)) {
                        JSONArray arr = new JSONArray(listBody);
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject cand = arr.optJSONObject(i);
                            if (cand == null || cand.optBoolean("draft", false)) {
                                continue;
                            }
                            if (!includePrereleases && cand.optBoolean("prerelease", false)) {
                                continue;
                            }
                            parsed = parseReleaseInfo(cand);
                            if (parsed != null) {
                                break;
                            }
                        }
                    }
                }
                if (parsed != null && isNewerRelease(parsed, false)) {
                    latestRelease = parsed;
                    notifyUpdateAvailable();
                }
            } catch (Exception ignored) {
            }
        });
    }

    private ReleaseInfo fetchLatestRelease(boolean includePrereleases) throws Exception {
        String cacheKey = includePrereleases ? "beta" : "release";
        JSONObject releaseJson = null;

        if (!includePrereleases) {
            String body = fetchJsonWithEtag(API_LATEST_RELEASE, cacheKey, true);
            if (!TextUtils.isEmpty(body)) {
                releaseJson = new JSONObject(body);
            }
        }

        if (releaseJson == null) {
            String body = fetchJsonWithEtag(API_ALL_RELEASES, cacheKey + "_list", false);
            if (TextUtils.isEmpty(body)) {
                return null;
            }
            JSONArray array = new JSONArray(body);
            for (int i = 0; i < array.length(); i++) {
                JSONObject candidate = array.optJSONObject(i);
                if (candidate == null || candidate.optBoolean("draft", false)) {
                    continue;
                }
                if (!includePrereleases && candidate.optBoolean("prerelease", false)) {
                    continue;
                }
                if (parseReleaseInfo(candidate) != null) {
                    releaseJson = candidate;
                    break;
                }
            }
        }

        return releaseJson != null ? parseReleaseInfo(releaseJson) : null;
    }

    private String fetchJsonWithEtag(String apiUrl, String cacheKey, boolean allow404) throws IOException {
        SharedPreferences prefs = getPrefs();
        String cachedEtag = prefs.getString(KEY_ETAG_PREFIX + cacheKey, null);
        String cachedBody = prefs.getString(KEY_CACHE_PREFIX + cacheKey, null);

        HttpURLConnection conn = openConnectionFollowingRedirects(apiUrl, cachedEtag, true);
        try {
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && !TextUtils.isEmpty(cachedBody)) {
                return cachedBody;
            }
            if (code == HttpURLConnection.HTTP_FORBIDDEN && !TextUtils.isEmpty(cachedBody)) {
                return cachedBody;
            }
            if (code == HttpURLConnection.HTTP_NOT_FOUND && allow404) {
                return null;
            }
            if (code < 200 || code >= 300) {
                throw new IOException("GitHub API HTTP " + code);
            }
            String body = readStreamAsUtf8(conn.getInputStream());
            String etag = conn.getHeaderField("ETag");
            SharedPreferences.Editor editor = prefs.edit().putString(KEY_CACHE_PREFIX + cacheKey, body);
            if (!TextUtils.isEmpty(etag)) {
                editor.putString(KEY_ETAG_PREFIX + cacheKey, etag);
            }
            editor.apply();
            return body;
        } finally {
            conn.disconnect();
        }
    }

    private ReleaseInfo parseReleaseInfo(JSONObject json) {
        if (json == null || json.optBoolean("draft", false)) {
            return null;
        }
        JSONArray assets = json.optJSONArray("assets");
        if (assets == null || assets.length() == 0) {
            return null;
        }

        String checksumsUrl = null;
        List<JSONObject> apkAssets = new ArrayList<>();
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String name = asset.optString("name", "");
            String url = asset.optString("browser_download_url", "");
            if (TextUtils.isEmpty(name) || TextUtils.isEmpty(url)) {
                continue;
            }
            String lower = name.toLowerCase(Locale.US);
            if (lower.equals("sha256sums.txt")) {
                checksumsUrl = url;
            } else if (lower.endsWith(".apk")) {
                apkAssets.add(asset);
            }
        }

        if (apkAssets.isEmpty()) {
            return null;
        }

        JSONObject chosen = null;
        String chosenAbi = "universal";

        for (String abi : Build.SUPPORTED_ABIS) {
            String suffix = "-" + abi.toLowerCase(Locale.US) + ".apk";
            for (JSONObject asset : apkAssets) {
                String lower = asset.optString("name", "").toLowerCase(Locale.US);
                if (lower.endsWith(suffix)) {
                    chosen = asset;
                    chosenAbi = abi;
                    break;
                }
            }
            if (chosen != null) {
                break;
            }
        }

        if (chosen == null) {
            for (JSONObject asset : apkAssets) {
                String lower = asset.optString("name", "").toLowerCase(Locale.US);
                if (lower.endsWith("-universal.apk")) {
                    chosen = asset;
                    chosenAbi = "universal";
                    break;
                }
            }
        }

        if (chosen == null) {
            chosen = apkAssets.get(0);
            chosenAbi = "apk";
        }

        String apkName = chosen.optString("name", "");
        String apkUrl = chosen.optString("browser_download_url", "");
        long apkSize = chosen.optLong("size", -1L);
        String digest = chosen.optString("digest", "");
        String expectedSha256 = null;
        if (digest.toLowerCase(Locale.US).startsWith("sha256:")) {
            String hex = digest.substring("sha256:".length()).trim();
            if (hex.length() == 64) {
                expectedSha256 = hex.toLowerCase(Locale.US);
            }
        }

        String tagName = json.optString("tag_name", "").trim();
        String releaseName = json.optString("name", tagName).trim();
        if (TextUtils.isEmpty(releaseName)) {
            releaseName = tagName;
        }
        String htmlUrl = json.optString("html_url", "https://github.com/" + REPO_OWNER + "/" + REPO_NAME + "/releases");
        boolean prerelease = json.optBoolean("prerelease", false);
        String rawBody = json.optString("body", "");
        String changelog = formatChangelog(rawBody);
        int versionCode = extractVersionCode(apkName);

        return new ReleaseInfo(
                tagName,
                releaseName,
                changelog,
                htmlUrl,
                prerelease,
                versionCode,
                apkName,
                apkUrl,
                apkSize,
                chosenAbi,
                checksumsUrl,
                expectedSha256
        );
    }

    static int extractVersionCode(String apkName) {
        if (TextUtils.isEmpty(apkName)) {
            return -1;
        }
        Matcher matcher = APK_VERSION_CODE_PATTERN.matcher(apkName);
        if (matcher.find()) {
            try {
                return Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    static boolean isNewerRelease(ReleaseInfo info, boolean updateAlways) {
        if (info == null) {
            return false;
        }
        if (updateAlways) {
            return true;
        }
        if (info.versionCode > 0) {
            return info.versionCode > BuildConfig.VERSION_CODE;
        }
        return compareVersionStrings(info.tagName, BuildConfig.VERSION_NAME) > 0;
    }

    static int compareVersionStrings(String remote, String local) {
        List<Integer> rParts = extractVersionParts(remote);
        List<Integer> lParts = extractVersionParts(local);
        int max = Math.max(rParts.size(), lParts.size());
        for (int i = 0; i < max; i++) {
            int rv = i < rParts.size() ? rParts.get(i) : 0;
            int lv = i < lParts.size() ? lParts.get(i) : 0;
            if (rv != lv) {
                return Integer.compare(rv, lv);
            }
        }
        return 0;
    }

    private static List<Integer> extractVersionParts(String raw) {
        List<Integer> parts = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) {
            return parts;
        }
        Matcher matcher = DIGITS_PATTERN.matcher(raw);
        while (matcher.find() && parts.size() < 5) {
            try {
                parts.add(Integer.parseInt(matcher.group()));
            } catch (NumberFormatException ignored) {
            }
        }
        return parts;
    }

    private static String formatChangelog(String body) {
        if (TextUtils.isEmpty(body)) {
            return "";
        }
        String trimmed = body.trim();
        int checksumsIdx = trimmed.indexOf("### SHA-256");
        if (checksumsIdx > 0) {
            trimmed = trimmed.substring(0, checksumsIdx).trim();
        }
        return trimmed
                .replace("\r\n", "\n")
                .replaceAll("(?m)^#{1,6}\\s+", "")
                .replace("**", "")
                .replace("`", "")
                .trim();
    }

    public AtomicBoolean downloadAndVerifyApk(ReleaseInfo info, DownloadCallback callback) {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        Thread worker = new Thread(() -> runDownload(info, cancelled, callback), "HelixApkDownload");
        worker.start();
        return cancelled;
    }

    private void runDownload(ReleaseInfo info, AtomicBoolean cancelled, DownloadCallback callback) {
        File dir = getUpdatesDir();
        if (!dir.exists() && !dir.mkdirs()) {
            postError(callback, "Failed to create update cache directory");
            return;
        }

        File target = getCachedApkFile(info);
        if (target == null) {
            postError(callback, "Invalid APK file name");
            return;
        }
        File temp = new File(dir, target.getName() + ".part");

        try {
            String expectedSha = info.expectedSha256;
            if (TextUtils.isEmpty(expectedSha) && !TextUtils.isEmpty(info.checksumsUrl)) {
                expectedSha = fetchExpectedSha256(info.checksumsUrl, info.apkName);
            }

            if (cancelled.get()) {
                postCancelled(callback);
                return;
            }

            if (target.exists() && target.length() > 0L && (info.apkSize <= 0L || target.length() == info.apkSize)) {
                if (TextUtils.isEmpty(expectedSha)) {
                    postComplete(callback, target);
                    return;
                }
                postVerifying(callback);
                String cachedSha = computeFileSha256(target);
                if (expectedSha.equalsIgnoreCase(cachedSha)) {
                    postComplete(callback, target);
                    return;
                }
                // Stale or corrupted cached APK — remove and re-download.
                target.delete();
            }

            cleanupOldApks(dir, target.getName());

            HttpURLConnection conn = openConnectionFollowingRedirects(info.apkUrl, null, false);
            try {
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new IOException("Download HTTP " + code);
                }

                long total = conn.getContentLengthLong();
                if (total <= 0L) {
                    total = info.apkSize;
                }

                MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[64 * 1024];
                long downloaded = 0L;
                long lastUiUpdate = 0L;

                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (cancelled.get()) {
                            out.close();
                            temp.delete();
                            postCancelled(callback);
                            return;
                        }
                        out.write(buffer, 0, read);
                        sha256.update(buffer, 0, read);
                        downloaded += read;

                        long now = System.currentTimeMillis();
                        if (now - lastUiUpdate >= 100L) {
                            lastUiUpdate = now;
                            int pct = total > 0L ? (int) Math.min(100L, (downloaded * 100L) / total) : -1;
                            postProgress(callback, downloaded, total, pct);
                        }
                    }
                    out.flush();
                }

                if (cancelled.get()) {
                    temp.delete();
                    postCancelled(callback);
                    return;
                }

                postProgress(callback, downloaded, total > 0L ? total : downloaded, 100);
                postVerifying(callback);

                if (!TextUtils.isEmpty(expectedSha)) {
                    String actualSha = bytesToHex(sha256.digest());
                    if (!expectedSha.equalsIgnoreCase(actualSha)) {
                        temp.delete();
                        postError(callback, LocaleController.getString(R.string.HelixUpdateChecksumFailed));
                        return;
                    }
                }

                if (target.exists() && !target.delete()) {
                    throw new IOException("Cannot replace cached APK");
                }
                if (!temp.renameTo(target)) {
                    throw new IOException("Cannot finalize downloaded APK");
                }

                postComplete(callback, target);
            } finally {
                conn.disconnect();
            }
        } catch (Exception e) {
            temp.delete();
            if (cancelled.get()) {
                postCancelled(callback);
                return;
            }
            FileLog.e("HelixGram APK download failed", e);
            String msg = !TextUtils.isEmpty(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
            postError(callback, msg);
        }
    }

    private void cleanupOldApks(File dir, String keepName) {
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (!file.getName().equals(keepName)) {
                file.delete();
            }
        }
    }

    private String fetchExpectedSha256(String checksumsUrl, String apkName) {
        HttpURLConnection conn = null;
        try {
            conn = openConnectionFollowingRedirects(checksumsUrl, null, false);
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
                return null;
            }
            String content = readStreamAsUtf8(conn.getInputStream());
            for (String line : content.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                String[] parts = trimmed.split("\\s+");
                if (parts.length >= 2) {
                    String filePart = parts[parts.length - 1].replace("*", "");
                    if (apkName.equals(filePart) && parts[0].length() == 64) {
                        return parts[0].toLowerCase(Locale.US);
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e("HelixGram SHA256SUMS fetch failed", e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return null;
    }

    public boolean installApk(Activity activity, File apkFile) {
        if (activity == null || apkFile == null || !apkFile.exists()) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            showInstallPermissionDialog(activity);
            return false;
        }
        try {
            Uri uri = FileProvider.getUriForFile(
                    activity,
                    ApplicationLoader.getApplicationId() + ".provider",
                    apkFile
            );
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            return true;
        } catch (Exception e) {
            FileLog.e("HelixGram installApk failed", e);
            Toast.makeText(
                    activity,
                    LocaleController.getString(R.string.ErrorOccurred) + ": " + e.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
            return false;
        }
    }

    private void showInstallPermissionDialog(Activity activity) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(LocaleController.getString(R.string.HelixUpdateInstallPermissionTitle));
        builder.setMessage(LocaleController.getString(R.string.HelixUpdateInstallPermissionDesc));
        builder.setPositiveButton(LocaleController.getString(R.string.Settings), (d, w) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    Intent intent = new Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + ApplicationLoader.getApplicationId())
                    );
                    activity.startActivity(intent);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.show();
    }

    private HttpURLConnection openConnectionFollowingRedirects(String startUrl, String etag, boolean githubApi) throws IOException {
        String currentUrl = startUrl;
        for (int redirect = 0; redirect <= MAX_REDIRECTS; redirect++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (githubApi && redirect == 0) {
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                if (!TextUtils.isEmpty(etag)) {
                    conn.setRequestProperty("If-None-Match", etag);
                }
            }

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (TextUtils.isEmpty(location)) {
                    throw new IOException("Redirect without Location header");
                }
                currentUrl = new URL(new URL(currentUrl), location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private static String readStreamAsUtf8(InputStream in) throws IOException {
        try (InputStream stream = new BufferedInputStream(in);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = stream.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String computeFileSha256(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[64 * 1024];
        try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
            int n;
            while ((n = in.read(buf)) != -1) {
                md.update(buf, 0, n);
            }
        }
        return bytesToHex(md.digest());
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static String sanitizeFileName(String name) {
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private static void postProgress(DownloadCallback cb, long downloaded, long total, int percent) {
        if (cb != null) {
            AndroidUtilities.runOnUIThread(() -> cb.onProgress(downloaded, total, percent));
        }
    }

    private static void postVerifying(DownloadCallback cb) {
        if (cb != null) {
            AndroidUtilities.runOnUIThread(cb::onVerifying);
        }
    }

    private static void postComplete(DownloadCallback cb, File file) {
        if (cb != null) {
            AndroidUtilities.runOnUIThread(() -> cb.onComplete(file));
        }
    }

    private static void postCancelled(DownloadCallback cb) {
        if (cb != null) {
            AndroidUtilities.runOnUIThread(cb::onCancelled);
        }
    }

    private static void postError(DownloadCallback cb, String msg) {
        if (cb != null) {
            AndroidUtilities.runOnUIThread(() -> cb.onError(msg));
        }
    }
}
