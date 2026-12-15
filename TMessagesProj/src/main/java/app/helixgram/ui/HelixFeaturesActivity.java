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

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;

import app.helixgram.HelixConfig;
import app.helixgram.updater.GitHubUpdateManager;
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
    private int freedomDividerRow;

    private int archiveHeaderRow;
    private int archiveIncludeDeletedRow;
    private int archiveMaxFileMbRow;
    private int archiveDividerRow;

    private int aiHeaderRow;
    private int aiSummaryRow;
    private int aiComposeRow;
    private int aiVoiceSummaryRow;
    private int aiDividerRow;

    private int privacyHeaderRow;
    private int globalDeletedRow;
    private int hiddenVaultPinRow;
    private int blockAllAdsRow;
    private int stripExifRow;
    private int cleanUrlTrackersRow;
    private int privacyDividerRow;

    private int qolHeaderRow;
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
        freedomDividerRow = addRow();

        archiveHeaderRow = addRow();
        archiveIncludeDeletedRow = addRow();
        archiveMaxFileMbRow = addRow();
        archiveDividerRow = addRow();

        aiHeaderRow = addRow();
        aiSummaryRow = addRow();
        aiComposeRow = addRow();
        aiVoiceSummaryRow = addRow();
        aiDividerRow = addRow();

        privacyHeaderRow = addRow();
        globalDeletedRow = addRow();
        hiddenVaultPinRow = addRow();
        blockAllAdsRow = addRow();
        stripExifRow = addRow();
        cleanUrlTrackersRow = addRow();
        privacyDividerRow = addRow();

        qolHeaderRow = addRow();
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
        } else if (position == archiveIncludeDeletedRow) {
            toggle(view, HelixConfig.archiveIncludeDeleted);
        } else if (position == archiveMaxFileMbRow) {
            showMaxFileSizePicker();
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
        } else if (position == blockAllAdsRow) {
            toggle(view, HelixConfig.blockAllAds);
        } else if (position == stripExifRow) {
            toggle(view, HelixConfig.stripExifOnSend);
        } else if (position == cleanUrlTrackersRow) {
            toggle(view, HelixConfig.cleanUrlTrackers);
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
        presentFragment(new app.helixgram.privacy.GlobalDeletedHistoryActivity());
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
                    cell.setTextAndCheck(getString(R.string.HelixAllowSaveTtl), HelixConfig.allowSaveTtlMedia.Bool(), false);
                } else if (position == archiveIncludeDeletedRow) {
                    cell.setTextAndCheck(getString(R.string.HelixArchiveIncludeDeleted), HelixConfig.archiveIncludeDeleted.Bool(), true);
                } else if (position == aiSummaryRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAiSummary), getString(R.string.HelixAiSummaryDesc), HelixConfig.aiSummaryEnabled.Bool(), true, true);
                } else if (position == aiComposeRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAiCompose), getString(R.string.HelixAiComposeDesc), HelixConfig.aiComposeEnabled.Bool(), true, true);
                } else if (position == aiVoiceSummaryRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixAiVoiceSummary), getString(R.string.HelixAiVoiceSummaryDesc), HelixConfig.aiVoiceSummaryEnabled.Bool(), true, false);
                } else if (position == blockAllAdsRow) {
                    cell.setTextAndCheck(getString(R.string.HelixBlockAllAds), HelixConfig.blockAllAds.Bool(), true);
                } else if (position == stripExifRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixStripExif), getString(R.string.HelixStripExifDesc), HelixConfig.stripExifOnSend.Bool(), true, true);
                } else if (position == cleanUrlTrackersRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixCleanUrls), getString(R.string.HelixCleanUrlsDesc), HelixConfig.cleanUrlTrackers.Bool(), true, false);
                } else if (position == contactNotesRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixContactNotes), getString(R.string.HelixContactNotesDesc), HelixConfig.enableContactNotes.Bool(), true, true);
                } else if (position == profileHistoryRow) {
                    cell.setTextAndValueAndCheck(getString(R.string.HelixProfileHistory), getString(R.string.HelixProfileHistoryDesc), HelixConfig.enableProfileHistory.Bool(), true, false);
                }
            } else if (type == TYPE_SETTINGS) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                if (position == archiveMaxFileMbRow) {
                    int mb = HelixConfig.archiveMaxFileMb.Int();
                    String val = mb <= 0 ? getString(R.string.HelixArchiveMaxSizeUnlimited) : (mb + " MB");
                    cell.setTextAndValue(getString(R.string.HelixArchiveMaxSize), val, false);
                } else if (position == globalDeletedRow) {
                    cell.setTextAndValue(getString(R.string.HelixGlobalDeletedFeed), "", true);
                } else if (position == hiddenVaultPinRow) {
                    String pin = HelixConfig.hiddenVaultPin.String();
                    int count = HelixConfig.getHiddenDialogIds().size();
                    String val = TextUtils.isEmpty(pin)
                            ? getString(R.string.HelixVaultPinNotSet)
                            : LocaleController.formatString(R.string.HelixVaultPinActiveCount, count);
                    cell.setTextAndValue(getString(R.string.HelixVaultPinTitle), val, true);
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
            if (position == freedomHeaderRow || position == archiveHeaderRow || position == aiHeaderRow || position == privacyHeaderRow || position == qolHeaderRow || position == updatesHeaderRow) {
                return TYPE_HEADER;
            }
            if (position == freedomDividerRow || position == archiveDividerRow || position == aiDividerRow || position == privacyDividerRow || position == qolDividerRow || position == updatesDividerRow) {
                return TYPE_SHADOW;
            }
            if (position == archiveMaxFileMbRow || position == globalDeletedRow || position == hiddenVaultPinRow || position == checkUpdatesRow || position == updateChannelRow) {
                return TYPE_SETTINGS;
            }
            return TYPE_CHECK;
        }
    }
}
