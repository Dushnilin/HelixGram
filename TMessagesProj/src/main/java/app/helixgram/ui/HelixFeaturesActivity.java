package app.helixgram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;

import app.helixgram.HelixConfig;
import app.helixgram.ai.HelixLiveTranslator;
import app.helixgram.archive.ArchiveScheduleActivity;
import app.helixgram.archive.ArchiveScheduleStore;
import app.helixgram.archive.ArchiveViewerActivity;
import app.helixgram.backup.HelixBackupDialog;
import app.helixgram.privacy.AdFilterRulesActivity;
import app.helixgram.privacy.ChannelAdFilter;
import app.helixgram.privacy.DuressPinManager;
import app.helixgram.privacy.GlobalDeletedHistoryActivity;
import app.helixgram.privacy.PrivacyBlurController;
import app.helixgram.qol.HelixBookmarksActivity;
import app.helixgram.qol.QuickRepliesActivity;
import app.helixgram.qol.QuickReplyStore;
import app.helixgram.updater.GitHubUpdateManager;
import app.helixgram.voice.HelixWhisperTranscriber;
import app.helixgram.voice.SkipSilenceController;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.helpers.remote.UpdateHelper;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;
import xyz.nextalone.nagram.NaConfig;

public class HelixFeaturesActivity extends BaseNekoSettingsActivity {

    private int freedomHeaderRow;
    private int allowSaveRestrictedRow;
    private int smartReuploadForwardRow;
    private int smartForwardIncludeSourceRow;
    private int allowScreenshotsRow;
    private int blockScreenshotNotifyRow;
    private int allowSaveTtlRow;
    private int autoSaveTtlRow;
    private int freedomDividerRow;

    private int archiveHeaderRow;
    private int archiveViewerRow;
    private int archiveScheduleRow;
    private int archiveIncludeDeletedRow;
    private int archiveMaxFileMbRow;
    private int archiveDividerRow;

    private int aiHeaderRow;
    private int whisperTranscribeRow;
    private int whisperSettingsRow;
    private int skipSilenceRow;
    private int aiFolderDigestRow;
    private int aiLiveTranslateRow;
    private int aiLiveTranslateClearRow;
    private int aiSummaryRow;
    private int aiComposeRow;
    private int aiVoiceSummaryRow;
    private int aiDividerRow;

    private int privacyHeaderRow;
    private int globalDeletedRow;
    private int hiddenVaultPinRow;
    private int duressPinRow;
    private int channelAdFilterRulesRow;
    private int blockAllAdsRow;
    private int privacyBlurRecentRow;
    private int privacyBlurMetroRow;
    private int stripExifRow;
    private int cleanUrlTrackersRow;
    private int privacyDividerRow;

    private int guardsHeaderRow;
    private int guardCallsRow;
    private int guardShortVoiceRow;
    private int guardMarkAllReadRow;
    private int guardLeaveGroupRow;
    private int guardsDividerRow;

    private int qolHeaderRow;
    private int quickRepliesRow;
    private int bookmarksRow;
    private int backupRow;
    private int editDiffRow;
    private int contactNotesRow;
    private int profileHistoryRow;
    private int qolDividerRow;

    private int updatesHeaderRow;
    private int checkUpdatesRow;
    private int updateChannelRow;
    private int updatesDividerRow;

    @Override
    protected void updateRows() {
        super.updateRows();
        HelixConfig.ensureLoaded();

        freedomHeaderRow = addRow();
        allowSaveRestrictedRow = addRow();
        smartReuploadForwardRow = addRow();
        smartForwardIncludeSourceRow = addRow();
        allowScreenshotsRow = addRow();
        blockScreenshotNotifyRow = addRow();
        allowSaveTtlRow = addRow();
        autoSaveTtlRow = addRow();
        freedomDividerRow = addRow();

        archiveHeaderRow = addRow();
        archiveViewerRow = addRow();
        archiveScheduleRow = addRow();
        archiveIncludeDeletedRow = addRow();
        archiveMaxFileMbRow = addRow();
        archiveDividerRow = addRow();

        aiHeaderRow = addRow();
        whisperTranscribeRow = addRow();
        whisperSettingsRow = addRow();
        skipSilenceRow = addRow();
        aiFolderDigestRow = addRow();
        aiLiveTranslateRow = addRow();
        aiLiveTranslateClearRow = addRow();
        aiSummaryRow = addRow();
        aiComposeRow = addRow();
        aiVoiceSummaryRow = addRow();
        aiDividerRow = addRow();

        privacyHeaderRow = addRow();
        globalDeletedRow = addRow();
        hiddenVaultPinRow = addRow();
        duressPinRow = addRow();
        channelAdFilterRulesRow = addRow();
        blockAllAdsRow = addRow();
        privacyBlurRecentRow = addRow();
        privacyBlurMetroRow = addRow();
        stripExifRow = addRow();
        cleanUrlTrackersRow = addRow();
        privacyDividerRow = addRow();

        guardsHeaderRow = addRow();
        guardCallsRow = addRow();
        guardShortVoiceRow = addRow();
        guardMarkAllReadRow = addRow();
        guardLeaveGroupRow = addRow();
        guardsDividerRow = addRow();

        qolHeaderRow = addRow();
        quickRepliesRow = addRow();
        bookmarksRow = addRow();
        backupRow = addRow();
        editDiffRow = addRow();
        contactNotesRow = addRow();
        profileHistoryRow = addRow();
        qolDividerRow = addRow();

        updatesHeaderRow = addRow();
        checkUpdatesRow = addRow();
        updateChannelRow = addRow();
        updatesDividerRow = addRow();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.HelixPlusSettings);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == allowSaveRestrictedRow) {
            toggle(view, HelixConfig.allowSaveRestricted);
        } else if (position == smartReuploadForwardRow) {
            toggle(view, HelixConfig.smartReuploadForward);
        } else if (position == smartForwardIncludeSourceRow) {
            toggle(view, HelixConfig.smartForwardIncludeSource);
        } else if (position == allowScreenshotsRow) {
            toggle(view, HelixConfig.allowScreenshotsEverywhere);
        } else if (position == blockScreenshotNotifyRow) {
            toggle(view, HelixConfig.blockScreenshotNotifications);
        } else if (position == allowSaveTtlRow) {
            toggle(view, HelixConfig.allowSaveTtlMedia);
        } else if (position == autoSaveTtlRow) {
            toggle(view, HelixConfig.autoSaveTtlMedia);
        } else if (position == archiveViewerRow) {
            presentFragment(new ArchiveViewerActivity());
        } else if (position == archiveScheduleRow) {
            presentFragment(new ArchiveScheduleActivity());
        } else if (position == archiveIncludeDeletedRow) {
            toggle(view, HelixConfig.archiveIncludeDeleted);
        } else if (position == archiveMaxFileMbRow) {
            showMaxFileSizePicker();
        } else if (position == whisperTranscribeRow) {
            toggle(view, HelixConfig.whisperTranscribeEnabled);
        } else if (position == whisperSettingsRow) {
            HelixWhisperTranscriber.showSettingsDialog(getParentActivity(), resourcesProvider);
        } else if (position == skipSilenceRow) {
            boolean next = SkipSilenceController.toggle();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(next);
            }
        } else if (position == aiFolderDigestRow) {
            toggle(view, HelixConfig.aiFolderDigestEnabled);
        } else if (position == aiLiveTranslateRow) {
            toggle(view, HelixConfig.aiLiveTranslateEnabled);
        } else if (position == aiLiveTranslateClearRow) {
            HelixLiveTranslator.clearCache();
            if (getParentActivity() != null) {
                Toast.makeText(getParentActivity(), getString(R.string.HelixLiveTranslateCacheCleared), Toast.LENGTH_SHORT).show();
            }
        } else if (position == aiSummaryRow) {
            toggle(view, HelixConfig.aiSummaryEnabled);
        } else if (position == aiComposeRow) {
            toggle(view, HelixConfig.aiComposeEnabled);
        } else if (position == aiVoiceSummaryRow) {
            toggle(view, HelixConfig.aiVoiceSummaryEnabled);
        } else if (position == globalDeletedRow) {
            openGlobalDeletedHistory();
        } else if (position == hiddenVaultPinRow) {
            showVaultPinDialog();
        } else if (position == duressPinRow) {
            DuressPinManager.showConfigDialog(getParentActivity(), resourcesProvider, () -> {
                if (listAdapter != null) {
                    listAdapter.notifyItemChanged(duressPinRow);
                }
            });
        } else if (position == channelAdFilterRulesRow) {
            presentFragment(new AdFilterRulesActivity());
        } else if (position == blockAllAdsRow) {
            toggle(view, HelixConfig.blockAllAds);
        } else if (position == privacyBlurRecentRow) {
            toggle(view, HelixConfig.privacyBlurRecentApps);
        } else if (position == privacyBlurMetroRow) {
            boolean active = PrivacyBlurController.toggleMetroBlur(getParentActivity());
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(active);
            }
        } else if (position == stripExifRow) {
            toggle(view, HelixConfig.stripExifOnSend);
        } else if (position == cleanUrlTrackersRow) {
            toggle(view, HelixConfig.cleanUrlTrackers);
        } else if (position == guardCallsRow) {
            toggle(view, HelixConfig.guardConfirmCalls);
        } else if (position == guardShortVoiceRow) {
            int next = HelixConfig.guardShortVoiceMs.Int() > 0 ? 0 : 1200;
            HelixConfig.guardShortVoiceMs.setConfigInt(next);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(next > 0);
            }
        } else if (position == guardMarkAllReadRow) {
            toggle(view, HelixConfig.guardConfirmMarkAllRead);
        } else if (position == guardLeaveGroupRow) {
            toggle(view, HelixConfig.guardConfirmLeaveGroup);
        } else if (position == quickRepliesRow) {
            presentFragment(new QuickRepliesActivity());
        } else if (position == bookmarksRow) {
            presentFragment(new HelixBookmarksActivity());
        } else if (position == backupRow) {
            HelixBackupDialog.show(this, getParentActivity(), resourcesProvider);
        } else if (position == editDiffRow) {
            toggle(view, HelixConfig.enableEditDiff);
        } else if (position == contactNotesRow) {
            toggle(view, HelixConfig.enableContactNotes);
        } else if (position == profileHistoryRow) {
            toggle(view, HelixConfig.enableProfileHistory);
        } else if (position == checkUpdatesRow) {
            if (getParentActivity() != null) {
                Toast.makeText(getParentActivity(), getString(R.string.HelixUpdateChecking), Toast.LENGTH_SHORT).show();
                GitHubUpdateManager.getInstance().checkForUpdate(getParentActivity(), true, false, null);
            }
        } else if (position == updateChannelRow) {
            showUpdateChannelPicker();
        }
    }

    private void showUpdateChannelPicker() {
        final int[] channels = {
                UpdateHelper.UPDATE_OFF,
                UpdateHelper.UPDATE_CHANNEL_RELEASE,
                UpdateHelper.UPDATE_CHANNEL_BETA
        };
        final String[] labels = {
                getString(R.string.AutoCheckUpdateOFF),
                getString(R.string.AutoCheckUpdateRelease),
                getString(R.string.AutoCheckUpdateBeta)
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), resourcesProvider);
        builder.setTitle(getString(R.string.AutoCheckUpdateSwitch));
        builder.setItems(labels, (d, which) -> {
            int chosen = channels[which];
            NaConfig.INSTANCE.getAutoUpdateChannel().setConfigInt(chosen);
            if (chosen == UpdateHelper.UPDATE_OFF) {
                UpdateHelper.cleanAppUpdate();
            }
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(updateChannelRow);
            }
        });
        showDialog(builder.create());
    }

    private String getUpdateChannelLabel(int channel) {
        switch (channel) {
            case UpdateHelper.UPDATE_OFF:
                return getString(R.string.AutoCheckUpdateOFF);
            case UpdateHelper.UPDATE_CHANNEL_BETA:
                return getString(R.string.AutoCheckUpdateBeta);
            case UpdateHelper.UPDATE_CHANNEL_RELEASE:
            default:
                return getString(R.string.AutoCheckUpdateRelease);
        }
    }

    protected void openGlobalDeletedHistory() {
        presentFragment(new GlobalDeletedHistoryActivity());
    }

    private void toggle(View view, ConfigItem item) {
        boolean next = item.toggleConfigBool();
        if (view instanceof TextCheckCell) {
            ((TextCheckCell) view).setChecked(next);
        }
    }

    private void showMaxFileSizePicker() {
        final int[] values = {20, 50, 200, 0};
        final String[] labels = {
                "20 MB",
                "50 MB",
                "200 MB",
                getString(R.string.HelixArchiveMaxSizeUnlimited)
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), resourcesProvider);
        builder.setTitle(getString(R.string.HelixArchiveMaxSize));
        builder.setItems(labels, (d, which) -> {
            HelixConfig.archiveMaxFileMb.setConfigInt(values[which]);
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(archiveMaxFileMbRow);
            }
        });
        showDialog(builder.create());
    }

    private void showVaultPinDialog() {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(getString(R.string.HelixVaultPinTitle));
        builder.setMessage(getString(R.string.HelixVaultPinDesc));

        FrameLayout container = new FrameLayout(ctx);
        EditText editText = new EditText(ctx);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        editText.setHint(getString(R.string.HelixVaultPinHint));
        editText.setText(HelixConfig.hiddenVaultPin.String());
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        container.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 8, 24, 8));
        builder.setView(container);

        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            String pin = editText.getText() != null ? editText.getText().toString().trim() : "";
            HelixConfig.hiddenVaultPin.setConfigString(pin);
            if (listAdapter != null) {
                listAdapter.notifyItemChanged(hiddenVaultPinRow);
            }
            Toast.makeText(ctx, TextUtils.isEmpty(pin)
                    ? getString(R.string.HelixVaultPinCleared)
                    : getString(R.string.HelixVaultPinSaved), Toast.LENGTH_SHORT).show();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            int type = holder.getItemViewType();
            if (type == TYPE_HEADER) {
                HeaderCell cell = (HeaderCell) holder.itemView;
                if (position == freedomHeaderRow) {
                    cell.setText(getString(R.string.HelixSectionFreedom));
                } else if (position == archiveHeaderRow) {
                    cell.setText(getString(R.string.HelixSectionArchive));
                } else if (position == aiHeaderRow) {
                    cell.setText(getString(R.string.HelixSectionAi));
                } else if (position == privacyHeaderRow) {
                    cell.setText(getString(R.string.HelixSectionPrivacy));
                } else if (position == guardsHeaderRow) {
                    cell.setText(getString(R.string.HelixSectionGuards));
                } else if (position == qolHeaderRow) {
                    cell.setText(getString(R.string.HelixSectionQol));
                } else if (position == updatesHeaderRow) {
                    cell.setText(getString(R.string.HelixSectionUpdates));
                }
            } else if (type == TYPE_CHECK) {
                TextCheckCell cell = (TextCheckCell) holder.itemView;
                if (position == allowSaveRestrictedRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAllowSaveRestricted), getString(R.string.HelixAllowSaveRestrictedDesc), HelixConfig.allowSaveRestricted.Bool(), true, true);
                } else if (position == smartReuploadForwardRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixSmartForward), getString(R.string.HelixSmartForwardDesc), HelixConfig.smartReuploadForward.Bool(), true, true);
                } else if (position == smartForwardIncludeSourceRow) {
                    cell.setTextAndCheck(getString(R.string.HelixSmartForwardIncludeSource), HelixConfig.smartForwardIncludeSource.Bool(), true);
                } else if (position == allowScreenshotsRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAllowScreenshots), getString(R.string.HelixAllowScreenshotsDesc), HelixConfig.allowScreenshotsEverywhere.Bool(), true, true);
                } else if (position == blockScreenshotNotifyRow) {
                    cell.setTextAndCheck(getString(R.string.HelixBlockScreenshotNotify), HelixConfig.blockScreenshotNotifications.Bool(), true);
                } else if (position == allowSaveTtlRow) {
                    cell.setTextAndCheck(getString(R.string.HelixAllowSaveTtl), HelixConfig.allowSaveTtlMedia.Bool(), true);
                } else if (position == autoSaveTtlRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAutoSaveTtl), getString(R.string.HelixAutoSaveTtlDesc), HelixConfig.autoSaveTtlMedia.Bool(), true, false);
                } else if (position == archiveIncludeDeletedRow) {
                    cell.setTextAndCheck(getString(R.string.HelixArchiveIncludeDeleted), HelixConfig.archiveIncludeDeleted.Bool(), true);
                } else if (position == whisperTranscribeRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixWhisperTranscribe), getString(R.string.HelixWhisperTranscribeDesc), HelixConfig.whisperTranscribeEnabled.Bool(), true, true);
                } else if (position == skipSilenceRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixSkipSilence), getString(R.string.HelixSkipSilenceDesc), SkipSilenceController.isEnabled(), true, true);
                } else if (position == aiFolderDigestRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixFolderDigest), getString(R.string.HelixFolderDigestDesc), HelixConfig.aiFolderDigestEnabled.Bool(), true, true);
                } else if (position == aiLiveTranslateRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixLiveTranslate), getString(R.string.HelixLiveTranslateDesc), HelixConfig.aiLiveTranslateEnabled.Bool(), true, true);
                } else if (position == aiSummaryRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAiSummary), getString(R.string.HelixAiSummaryDesc), HelixConfig.aiSummaryEnabled.Bool(), true, true);
                } else if (position == aiComposeRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAiCompose), getString(R.string.HelixAiComposeDesc), HelixConfig.aiComposeEnabled.Bool(), true, true);
                } else if (position == aiVoiceSummaryRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAiVoiceSummary), getString(R.string.HelixAiVoiceSummaryDesc), HelixConfig.aiVoiceSummaryEnabled.Bool(), true, false);
                } else if (position == blockAllAdsRow) {
                    cell.setTextAndCheck(getString(R.string.HelixBlockAllAds), HelixConfig.blockAllAds.Bool(), true);
                } else if (position == privacyBlurRecentRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixPrivacyBlurRecent), getString(R.string.HelixPrivacyBlurRecentDesc), HelixConfig.privacyBlurRecentApps.Bool(), true, true);
                } else if (position == privacyBlurMetroRow) {
                    cell.setTextAndCheck(getString(R.string.HelixPrivacyBlurMetro), PrivacyBlurController.isMetroBlurActive(), true);
                } else if (position == stripExifRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixStripExif), getString(R.string.HelixStripExifDesc), HelixConfig.stripExifOnSend.Bool(), true, true);
                } else if (position == cleanUrlTrackersRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixCleanUrls), getString(R.string.HelixCleanUrlsDesc), HelixConfig.cleanUrlTrackers.Bool(), true, false);
                } else if (position == guardCallsRow) {
                    cell.setTextAndCheck(getString(R.string.HelixGuardCalls), HelixConfig.guardConfirmCalls.Bool(), true);
                } else if (position == guardShortVoiceRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixGuardShortVoice), getString(R.string.HelixGuardShortVoiceDesc), HelixConfig.guardShortVoiceMs.Int() > 0, true, true);
                } else if (position == guardMarkAllReadRow) {
                    cell.setTextAndCheck(getString(R.string.HelixGuardMarkAllRead), HelixConfig.guardConfirmMarkAllRead.Bool(), true);
                } else if (position == guardLeaveGroupRow) {
                    cell.setTextAndCheck(getString(R.string.HelixGuardLeaveGroup), HelixConfig.guardConfirmLeaveGroup.Bool(), false);
                } else if (position == editDiffRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixEditDiff), getString(R.string.HelixEditDiffDesc), HelixConfig.enableEditDiff.Bool(), true, true);
                } else if (position == contactNotesRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixContactNotes), getString(R.string.HelixContactNotesDesc), HelixConfig.enableContactNotes.Bool(), true, true);
                } else if (position == profileHistoryRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixProfileHistory), getString(R.string.HelixProfileHistoryDesc), HelixConfig.enableProfileHistory.Bool(), true, false);
                }
            } else if (type == TYPE_SETTINGS) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                if (position == archiveViewerRow) {
                    cell.setTextAndValue(getString(R.string.HelixArchiveViewer), "", true);
                } else if (position == archiveScheduleRow) {
                    int count = ArchiveScheduleStore.getEntries().size();
                    cell.setTextAndValue(getString(R.string.HelixArchiveSchedule), count > 0 ? String.valueOf(count) : "", true);
                } else if (position == archiveMaxFileMbRow) {
                    int mb = HelixConfig.archiveMaxFileMb.Int();
                    String val = mb <= 0 ? getString(R.string.HelixArchiveMaxSizeUnlimited) : (mb + " MB");
                    cell.setTextAndValue(getString(R.string.HelixArchiveMaxSize), val, false);
                } else if (position == whisperSettingsRow) {
                    String model = HelixConfig.whisperModel.String();
                    cell.setTextAndValue(getString(R.string.HelixWhisperSettings), !TextUtils.isEmpty(model) ? model : "", true);
                } else if (position == aiLiveTranslateClearRow) {
                    cell.setTextAndValue(getString(R.string.HelixLiveTranslateClearCache), "", true);
                } else if (position == globalDeletedRow) {
                    cell.setTextAndValue(getString(R.string.HelixGlobalDeletedFeed), "", true);
                } else if (position == hiddenVaultPinRow) {
                    String pin = HelixConfig.hiddenVaultPin.String();
                    int count = HelixConfig.getHiddenDialogIds().size();
                    String val = TextUtils.isEmpty(pin)
                            ? getString(R.string.HelixVaultPinNotSet)
                            : LocaleController.formatString(R.string.HelixVaultPinActiveCount, count);
                    cell.setTextAndValue(getString(R.string.HelixVaultPinTitle), val, true);
                } else if (position == duressPinRow) {
                    String val = DuressPinManager.isConfigured()
                            ? getString(R.string.HelixDuressPinConfigured)
                            : getString(R.string.HelixDuressPinNotSet);
                    cell.setTextAndValue(getString(R.string.HelixDuressPin), val, true);
                } else if (position == channelAdFilterRulesRow) {
                    int rulesCount = ChannelAdFilter.getRules().size();
                    String val = HelixConfig.channelAdFilterEnabled.Bool() ? String.valueOf(rulesCount) : getString(R.string.AutoCheckUpdateOFF);
                    cell.setTextAndValue(getString(R.string.HelixChannelAdFilterRules), val, true);
                } else if (position == quickRepliesRow) {
                    int count = QuickReplyStore.getAll().size();
                    cell.setTextAndValue(getString(R.string.HelixQuickReplies), count > 0 ? String.valueOf(count) : "", true);
                } else if (position == bookmarksRow) {
                    cell.setTextAndValue(getString(R.string.HelixBookmarks), "", true);
                } else if (position == backupRow) {
                    cell.setTextAndValue(getString(R.string.HelixBackupTitle), ".helixbackup", true);
                } else if (position == checkUpdatesRow) {
                    String ver = "v" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")";
                    cell.setTextAndValue(getString(R.string.HelixCheckUpdatesNow), ver, true);
                } else if (position == updateChannelRow) {
                    cell.setTextAndValue(
                            getString(R.string.AutoCheckUpdateSwitch),
                            getUpdateChannelLabel(NaConfig.INSTANCE.getAutoUpdateChannel().Int()),
                            false
                    );
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == freedomHeaderRow
                    || position == archiveHeaderRow
                    || position == aiHeaderRow
                    || position == privacyHeaderRow
                    || position == guardsHeaderRow
                    || position == qolHeaderRow
                    || position == updatesHeaderRow) {
                return TYPE_HEADER;
            }
            if (position == freedomDividerRow
                    || position == archiveDividerRow
                    || position == aiDividerRow
                    || position == privacyDividerRow
                    || position == guardsDividerRow
                    || position == qolDividerRow
                    || position == updatesDividerRow) {
                return TYPE_SHADOW;
            }
            if (position == archiveViewerRow
                    || position == archiveScheduleRow
                    || position == archiveMaxFileMbRow
                    || position == whisperSettingsRow
                    || position == aiLiveTranslateClearRow
                    || position == globalDeletedRow
                    || position == hiddenVaultPinRow
                    || position == duressPinRow
                    || position == channelAdFilterRulesRow
                    || position == quickRepliesRow
                    || position == bookmarksRow
                    || position == backupRow
                    || position == checkUpdatesRow
                    || position == updateChannelRow) {
                return TYPE_SETTINGS;
            }
            return TYPE_CHECK;
        }
    }
}
