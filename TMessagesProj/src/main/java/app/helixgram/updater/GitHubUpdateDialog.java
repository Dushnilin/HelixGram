package app.helixgram.updater;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

public class GitHubUpdateDialog extends BottomSheet {

    private final Activity activity;
    private final GitHubUpdateManager.ReleaseInfo releaseInfo;

    private final TextView statusTextView;
    private final ProgressBar progressBar;
    private final TextView primaryButton;
    private final TextView laterButton;

    private AtomicBoolean activeCancelToken;
    private File readyApkFile;
    private boolean isDownloading;

    public GitHubUpdateDialog(Activity activity, GitHubUpdateManager.ReleaseInfo info) {
        super(activity, false);
        this.activity = activity;
        this.releaseInfo = info;

        setApplyTopPadding(false);
        setApplyBottomPadding(true);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(20), dp(22), dp(14));

        TextView titleView = new TextView(activity);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        titleView.setText(LocaleController.getString(R.string.HelixUpdateAvailableTitle));
        root.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView metaView = new TextView(activity);
        metaView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        metaView.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        metaView.setText(buildMetaLine(info));
        root.addView(metaView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 12));

        ScrollView scrollView = new ScrollView(activity) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int maxHeight = dp(240);
                int mode = MeasureSpec.getMode(heightMeasureSpec);
                int size = MeasureSpec.getSize(heightMeasureSpec);
                int constrained = (mode == MeasureSpec.UNSPECIFIED || size > maxHeight)
                        ? MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST)
                        : heightMeasureSpec;
                super.onMeasure(widthMeasureSpec, constrained);
            }
        };
        scrollView.setVerticalScrollBarEnabled(true);

        TextView changelogView = new TextView(activity);
        changelogView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        changelogView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        changelogView.setLineSpacing(dp(2), 1.0f);
        changelogView.setText(TextUtils.isEmpty(info.changelog)
                ? LocaleController.getString(R.string.AppUpdateChangelogEmpty)
                : info.changelog);
        scrollView.addView(changelogView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        root.addView(scrollView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 14));

        statusTextView = new TextView(activity);
        statusTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        statusTextView.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        statusTextView.setVisibility(View.GONE);
        root.addView(statusTextView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 6));

        progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setProgressTintList(ColorStateList.valueOf(Theme.getColor(Theme.key_featuredStickers_addButton)));
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, dp(6), 0, 0, 0, 14));

        primaryButton = new TextView(activity);
        primaryButton.setGravity(Gravity.CENTER);
        primaryButton.setTypeface(AndroidUtilities.bold());
        primaryButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        primaryButton.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText));
        primaryButton.setBackground(Theme.createSimpleSelectorRoundRectDrawable(
                dp(8),
                Theme.getColor(Theme.key_featuredStickers_addButton),
                Theme.getColor(Theme.key_featuredStickers_addButtonPressed)
        ));
        primaryButton.setOnClickListener(v -> onPrimaryClick());
        root.addView(primaryButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 0, 0, 8));

        LinearLayout secondaryRow = new LinearLayout(activity);
        secondaryRow.setOrientation(LinearLayout.HORIZONTAL);
        secondaryRow.setGravity(Gravity.CENTER);

        TextView githubButton = new TextView(activity);
        githubButton.setGravity(Gravity.CENTER);
        githubButton.setTypeface(AndroidUtilities.bold());
        githubButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        githubButton.setTextColor(Theme.getColor(Theme.key_dialogTextBlue2));
        githubButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
        githubButton.setText(LocaleController.getString(R.string.HelixUpdateOpenGitHub));
        githubButton.setOnClickListener(v -> {
            Browser.openUrl(activity, releaseInfo.htmlUrl);
            dismiss();
        });
        secondaryRow.addView(githubButton, LayoutHelper.createLinear(0, 42, 1f));

        laterButton = new TextView(activity);
        laterButton.setGravity(Gravity.CENTER);
        laterButton.setTypeface(AndroidUtilities.bold());
        laterButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        laterButton.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        laterButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2));
        laterButton.setText(LocaleController.getString(R.string.AppUpdateRemindMeLater));
        laterButton.setOnClickListener(v -> {
            if (!isDownloading) {
                GitHubUpdateManager.getInstance().markDismissed(releaseInfo.tagName);
            }
            dismiss();
        });
        secondaryRow.addView(laterButton, LayoutHelper.createLinear(0, 42, 1f));

        root.addView(secondaryRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        setCustomView(root);
        refreshIdleState();
    }

    private String buildMetaLine(GitHubUpdateManager.ReleaseInfo info) {
        StringBuilder sb = new StringBuilder();
        sb.append(!TextUtils.isEmpty(info.tagName) ? info.tagName : info.releaseName);
        if (info.versionCode > 0) {
            sb.append(" (").append(info.versionCode).append(")");
        }
        if (info.apkSize > 0L) {
            sb.append(" • ").append(AndroidUtilities.formatFileSize(info.apkSize));
        }
        if (!TextUtils.isEmpty(info.apkAbi)) {
            sb.append(" • ").append(info.apkAbi);
        }
        if (info.prerelease) {
            sb.append(" • Beta");
        }
        return sb.toString();
    }

    private void refreshIdleState() {
        isDownloading = false;
        setCancelable(true);
        setCanceledOnTouchOutside(true);
        laterButton.setEnabled(true);
        laterButton.setAlpha(1f);

        if (readyApkFile != null && readyApkFile.exists()) {
            primaryButton.setText(LocaleController.getString(R.string.HelixUpdateInstallNow));
            statusTextView.setText(LocaleController.getString(R.string.HelixUpdateReadyToInstall));
            statusTextView.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
            statusTextView.setVisibility(View.VISIBLE);
            progressBar.setVisibility(View.GONE);
        } else if (GitHubUpdateManager.getInstance().hasCachedApkMatchingSize(releaseInfo)) {
            primaryButton.setText(LocaleController.getString(R.string.HelixUpdateInstallNow));
        } else {
            primaryButton.setText(LocaleController.getString(R.string.HelixUpdateDownloadAndInstall));
        }
    }

    private void onPrimaryClick() {
        if (isDownloading) {
            if (activeCancelToken != null) {
                activeCancelToken.set(true);
            }
            return;
        }
        if (readyApkFile != null && readyApkFile.exists()) {
            if (GitHubUpdateManager.getInstance().installApk(activity, readyApkFile)) {
                dismiss();
            }
            return;
        }
        startDownload();
    }

    private void startDownload() {
        isDownloading = true;
        setCancelable(false);
        setCanceledOnTouchOutside(false);
        laterButton.setEnabled(false);
        laterButton.setAlpha(0.5f);

        primaryButton.setText(LocaleController.getString(R.string.Cancel));
        statusTextView.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        statusTextView.setText(LocaleController.formatString(R.string.HelixUpdateDownloadingProgress, 0, "0 B",
                releaseInfo.apkSize > 0L ? AndroidUtilities.formatFileSize(releaseInfo.apkSize) : "…"));
        statusTextView.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(releaseInfo.apkSize <= 0L);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.VISIBLE);

        activeCancelToken = GitHubUpdateManager.getInstance().downloadAndVerifyApk(
                releaseInfo,
                new GitHubUpdateManager.DownloadCallback() {
                    @Override
                    public void onProgress(long downloadedBytes, long totalBytes, int percent) {
                        if (!isShowing()) {
                            return;
                        }
                        if (percent >= 0) {
                            progressBar.setIndeterminate(false);
                            progressBar.setProgress(percent);
                            statusTextView.setText(LocaleController.formatString(
                                    R.string.HelixUpdateDownloadingProgress,
                                    percent,
                                    AndroidUtilities.formatFileSize(downloadedBytes),
                                    AndroidUtilities.formatFileSize(totalBytes)
                            ));
                        } else {
                            progressBar.setIndeterminate(true);
                            statusTextView.setText(AndroidUtilities.formatFileSize(downloadedBytes));
                        }
                    }

                    @Override
                    public void onVerifying() {
                        if (!isShowing()) {
                            return;
                        }
                        progressBar.setIndeterminate(true);
                        statusTextView.setText(LocaleController.getString(R.string.HelixUpdateVerifyingSha));
                    }

                    @Override
                    public void onComplete(File apkFile) {
                        activeCancelToken = null;
                        readyApkFile = apkFile;
                        if (!isShowing()) {
                            return;
                        }
                        refreshIdleState();
                        if (GitHubUpdateManager.getInstance().installApk(activity, apkFile)) {
                            dismiss();
                        }
                    }

                    @Override
                    public void onCancelled() {
                        activeCancelToken = null;
                        if (!isShowing()) {
                            return;
                        }
                        progressBar.setVisibility(View.GONE);
                        statusTextView.setVisibility(View.GONE);
                        refreshIdleState();
                    }

                    @Override
                    public void onError(String message) {
                        activeCancelToken = null;
                        if (!isShowing()) {
                            return;
                        }
                        progressBar.setVisibility(View.GONE);
                        statusTextView.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
                        statusTextView.setText(LocaleController.formatString(R.string.HelixUpdateDownloadError, message));
                        statusTextView.setVisibility(View.VISIBLE);
                        refreshIdleState();
                    }
                }
        );
    }

    @Override
    public void dismiss() {
        if (activeCancelToken != null) {
            activeCancelToken.set(true);
            activeCancelToken = null;
        }
        super.dismiss();
    }
}
