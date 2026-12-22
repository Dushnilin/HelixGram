package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.IUpdateLayout;

import java.io.File;

import app.helixgram.updater.GitHubUpdateDialog;
import app.helixgram.updater.GitHubUpdateManager;

public class UpdateLayout extends IUpdateLayout {

    private FrameLayout updateLayout;
    private RadialProgress2 updateLayoutIcon;
    private AnimatedTextView updateTextView;
    private AnimatedTextView.AnimatedTextDrawable updateSizeTextView;

    private final Activity activity;
    private final ViewGroup sideMenuContainer;

    public UpdateLayout(Activity activity, ViewGroup sideMenuContainer) {
        super(activity, sideMenuContainer);
        this.activity = activity;
        this.sideMenuContainer = sideMenuContainer;
    }

    public void updateFileProgress(Object[] args) {
        if (updateTextView == null) return;
        GitHubUpdateManager gh = GitHubUpdateManager.getInstance();
        if (gh.isUpdateAvailable() && gh.isDownloading()) {
            updateLayoutIcon.setProgress(gh.getDownloadProgress(), true);
            if (gh.isVerifying()) {
                updateTextView.setText(LocaleController.getString(R.string.HelixUpdateVerifyingSha));
            } else {
                updateTextView.setText(LocaleController.formatString(R.string.AppUpdateDownloading, gh.getDownloadPercent()));
            }
            return;
        }
        if (args == null) return;
        if (SharedConfig.isAppUpdateAvailable()) {
            String location = (String) args[0];
            String fileName = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
            if (fileName != null && fileName.equals(location)) {
                Long loadedSize = (Long) args[1];
                Long totalSize = (Long) args[2];
                float loadProgress = loadedSize / (float) totalSize;
                updateLayoutIcon.setProgress(loadProgress, true);
                updateTextView.setText(LocaleController.formatString(R.string.AppUpdateDownloading, (int) (loadProgress * 100)));
            }
        }
    }

    public void createUpdateUI(int currentAccount) {
        if (sideMenuContainer == null || updateLayout != null) {
            return;
        }
        updateLayout = new FrameLayout(activity);
        updateLayout.setVisibility(View.INVISIBLE);
        updateLayout.setTranslationY(dp(44));
        updateLayout.setBackground(Theme.getSelectorDrawable(0x40ffffff, false));
        sideMenuContainer.addView(updateLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 44, Gravity.LEFT | Gravity.BOTTOM));
        updateLayout.setOnClickListener(v -> {
            GitHubUpdateManager gh = GitHubUpdateManager.getInstance();
            if (gh.isUpdateAvailable()) {
                if (gh.isReadyToInstall()) {
                    gh.installApk(activity, gh.getReadyApkFile());
                } else if (gh.isDownloading()) {
                    gh.cancelBackgroundDownload();
                } else {
                    gh.startBackgroundDownload(activity, gh.getLatestRelease(), true);
                }
                return;
            }
            if (!SharedConfig.isAppUpdateAvailable()) {
                return;
            }
            if (updateLayoutIcon.getIcon() == MediaActionDrawable.ICON_DOWNLOAD) {
                FileLoader.getInstance(currentAccount).loadFile(SharedConfig.pendingAppUpdate.document, "update", FileLoader.PRIORITY_NORMAL, 1);
                updateAppUpdateViews(currentAccount,  true);
            } else if (updateLayoutIcon.getIcon() == MediaActionDrawable.ICON_CANCEL) {
                FileLoader.getInstance(currentAccount).cancelLoadFile(SharedConfig.pendingAppUpdate.document);
                updateAppUpdateViews(currentAccount, true);
            } else {
                AndroidUtilities.openForView(SharedConfig.pendingAppUpdate.document, true, activity);
            }
        });
        updateLayout.setOnLongClickListener(v -> {
            GitHubUpdateManager gh = GitHubUpdateManager.getInstance();
            if (gh.isUpdateAvailable() && gh.getLatestRelease() != null && activity != null && !activity.isFinishing()) {
                new GitHubUpdateDialog(activity, gh.getLatestRelease()).show();
                return true;
            }
            return false;
        });

        updateTextView = new AnimatedTextView(activity, true, true, true) {
            @Override
            protected void onDraw(Canvas canvas) {
                updateSizeTextView.setBounds(0, 0, getMeasuredWidth() - dp(20), getMeasuredHeight());
                updateSizeTextView.draw(canvas);

                canvas.save();
                canvas.translate(dp(15), 0);
                super.onDraw(canvas);
                canvas.translate((getMeasuredWidth() - width()) / 2f - dp(30), dp(11));
                updateLayoutIcon.draw(canvas);
                canvas.restore();
            }

            @Override
            protected boolean verifyDrawable(@NonNull Drawable who) {
                return super.verifyDrawable(who) || who == updateSizeTextView;
            }
        };
        updateTextView.setTextSize(dp(15));
        updateTextView.setTypeface(AndroidUtilities.bold());
        updateTextView.setTextColor(0xffffffff);
        updateTextView.setGravity(Gravity.CENTER);
        updateLayout.addView(updateTextView, LayoutHelper.createFrameMatchParent());
        updateTextView.setText(LocaleController.getString(R.string.AppUpdateBeta), false);

        updateLayoutIcon = new RadialProgress2(updateTextView);
        int themeColor = Theme.getColor(Theme.getActiveTheme().isMonetNight() ? Theme.key_featuredStickers_unread : Theme.key_featuredStickers_addButton);
        updateLayoutIcon.setColors(0xffffffff, 0xffffffff, themeColor, themeColor);
        updateLayoutIcon.setProgressRect(0, 0, dp(22), dp(22));
        updateLayoutIcon.setCircleRadius(dp(11));
        updateLayoutIcon.setAsMini();

        updateSizeTextView = new AnimatedTextView.AnimatedTextDrawable(true, true, true);
        updateSizeTextView.setCallback(updateTextView);
        updateSizeTextView.setTextSize(dp(14));
        updateSizeTextView.setTypeface(AndroidUtilities.bold());
        updateSizeTextView.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        updateSizeTextView.setTextColor(0xccffffff);
    }

    public void updateAppUpdateViews(int currentAccount, boolean animated) {
        if (sideMenuContainer == null) {
            return;
        }
        GitHubUpdateManager gh = GitHubUpdateManager.getInstance();
        boolean ghAvailable = gh.isUpdateAvailable();
        if (ghAvailable || SharedConfig.isAppUpdateAvailable()) {
            createUpdateUI(currentAccount);

            boolean showSize;
            long sizeBytes = 0L;
            if (ghAvailable) {
                GitHubUpdateManager.ReleaseInfo info = gh.getLatestRelease();
                sizeBytes = info != null ? info.apkSize : 0L;
                if (gh.isReadyToInstall()) {
                    updateLayoutIcon.setIcon(MediaActionDrawable.ICON_UPDATE, true, animated);
                    setUpdateText(LocaleController.getString(R.string.AppUpdateNow), animated);
                    showSize = false;
                } else if (gh.isDownloading()) {
                    updateLayoutIcon.setIcon(MediaActionDrawable.ICON_CANCEL, true, animated);
                    updateLayoutIcon.setProgress(gh.getDownloadProgress(), animated);
                    if (gh.isVerifying()) {
                        setUpdateText(LocaleController.getString(R.string.HelixUpdateVerifyingSha), animated);
                    } else {
                        setUpdateText(LocaleController.formatString(R.string.AppUpdateDownloading, gh.getDownloadPercent()), animated);
                    }
                    showSize = false;
                } else {
                    updateLayoutIcon.setIcon(MediaActionDrawable.ICON_DOWNLOAD, true, animated);
                    setUpdateText(LocaleController.getString(R.string.AppUpdate).replace("Telegram", LocaleController.getString(R.string.NagramX)), animated);
                    showSize = sizeBytes > 0L;
                }
            } else {
                String fileName = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                File path = FileLoader.getInstance(currentAccount).getPathToAttach(SharedConfig.pendingAppUpdate.document, true);
                sizeBytes = SharedConfig.pendingAppUpdate.document.size;
                if (path.exists()) {
                    updateLayoutIcon.setIcon(MediaActionDrawable.ICON_UPDATE, true, animated);
                    setUpdateText(LocaleController.getString(R.string.AppUpdateNow), animated);
                    showSize = false;
                } else {
                    if (FileLoader.getInstance(currentAccount).isLoadingFile(fileName)) {
                        updateLayoutIcon.setIcon(MediaActionDrawable.ICON_CANCEL, true, animated);
                        updateLayoutIcon.setProgress(0, false);
                        Float p = ImageLoader.getInstance().getFileProgress(fileName);
                        setUpdateText(LocaleController.formatString(R.string.AppUpdateDownloading, (int) ((p != null ? p : 0.0f) * 100)), animated);
                        showSize = false;
                    } else {
                        updateLayoutIcon.setIcon(MediaActionDrawable.ICON_DOWNLOAD, true, animated);
                        setUpdateText(LocaleController.getString(R.string.AppUpdate).replace("Telegram", LocaleController.getString(R.string.NagramX)), animated);
                        showSize = true;
                    }
                }
            }
            updateSizeTextView.setText(showSize ? AndroidUtilities.formatFileSize(sizeBytes) : null, animated);
            if (updateLayout.getTag() != null) {
                return;
            }
            updateLayout.setVisibility(View.VISIBLE);
            updateLayout.setTag(1);
            sideMenuContainer.requestLayout();
            if (animated) {
                updateLayout.animate().translationY(0).setInterpolator(CubicBezierInterpolator.EASE_OUT).setListener(null).setDuration(180).start();
            } else {
                updateLayout.setTranslationY(0);
            }
        } else {
            if (updateLayout == null || updateLayout.getTag() == null) {
                return;
            }
            updateLayout.setTag(null);
            if (animated) {
                updateLayout.animate().translationY(dp(44)).setInterpolator(CubicBezierInterpolator.EASE_OUT).setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (updateLayout.getTag() == null) {
                            updateLayout.setVisibility(View.GONE);
                            sideMenuContainer.requestLayout();
                        }
                    }
                }).setDuration(180).start();
            } else {
                updateLayout.setTranslationY(dp(44));
                updateLayout.setVisibility(View.GONE);
                sideMenuContainer.requestLayout();
            }
        }
    }

    private void setUpdateText(String text, boolean animate) {
        updateTextView.setText(text, animate);
    }
}
