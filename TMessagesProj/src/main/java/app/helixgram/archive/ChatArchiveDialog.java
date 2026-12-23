package app.helixgram.archive;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.LayoutHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.helixgram.HelixConfig;

public final class ChatArchiveDialog {

    private static final int DATE_ALL = 0;
    private static final int DATE_7D = 7;
    private static final int DATE_30D = 30;
    private static final int DATE_90D = 90;

    private ChatArchiveDialog() {
    }

    public static void show(
            Context context,
            int account,
            long dialogId,
            long topicId,
            String chatTitle,
            ArrayList<MessageObject> selectedMessages,
            Theme.ResourcesProvider resourcesProvider
    ) {
        if (context == null) {
            return;
        }
        HelixConfig.ensureLoaded();

        BottomSheet sheet = new BottomSheet(context, true, resourcesProvider);
        sheet.setApplyBottomPadding(false);
        sheet.setApplyTopPadding(false);

        ScrollView scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(false);

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(0, dp(8), 0, dp(20));

        // Title
        TextView titleView = new TextView(context);
        titleView.setText(LocaleController.getString(R.string.HelixArchiveTitle));
        titleView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setPadding(dp(21), dp(12), dp(21), dp(4));
        container.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (!TextUtils.isEmpty(chatTitle)) {
            TextView subtitleView = new TextView(context);
            subtitleView.setText(chatTitle);
            subtitleView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            subtitleView.setSingleLine(true);
            subtitleView.setEllipsize(TextUtils.TruncateAt.END);
            subtitleView.setPadding(dp(21), 0, dp(21), dp(6));
            container.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        // Formats section
        container.addView(createHeader(context, LocaleController.getString(R.string.HelixArchiveFormats), resourcesProvider),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        CheckBoxCell htmlCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveFormatHtml), true, true, resourcesProvider);
        CheckBoxCell jsonCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveFormatJson), true, true, resourcesProvider);
        CheckBoxCell mdCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveFormatMd), false, false, resourcesProvider);
        container.addView(htmlCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        container.addView(jsonCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        container.addView(mdCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        // Media section
        container.addView(createHeader(context, LocaleController.getString(R.string.HelixArchiveMediaHeader), resourcesProvider),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        CheckBoxCell photosCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchivePhotos), true, true, resourcesProvider);
        CheckBoxCell videosCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveVideos), true, true, resourcesProvider);
        CheckBoxCell roundsCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveRounds), true, true, resourcesProvider);
        CheckBoxCell voicesCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveVoices), true, true, resourcesProvider);
        CheckBoxCell filesCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveFiles), true, true, resourcesProvider);
        CheckBoxCell stickersCell = createCheckRow(context, LocaleController.getString(R.string.HelixArchiveStickers), false, false, resourcesProvider);

        container.addView(photosCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        container.addView(videosCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        container.addView(roundsCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        container.addView(voicesCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        container.addView(filesCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        container.addView(stickersCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        // Include deleted & edited history
        TextCheckCell includeDeletedCell = new TextCheckCell(context, 21, true, resourcesProvider);
        includeDeletedCell.setTextAndCheck(
                LocaleController.getString(R.string.HelixArchiveIncludeDeleted),
                HelixConfig.archiveIncludeDeleted.Bool(),
                false
        );
        includeDeletedCell.setBackground(Theme.getSelectorDrawable(false));
        includeDeletedCell.setOnClickListener(v -> includeDeletedCell.setChecked(!includeDeletedCell.isChecked()));
        container.addView(includeDeletedCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50));

        // Date range selector (only active when exporting chat history)
        final int[] selectedDays = {DATE_ALL};
        boolean hasSelection = selectedMessages != null && !selectedMessages.isEmpty();
        final int lastExportedMsgId = !hasSelection ? ArchiveIncrementalStore.getLastMessageId(dialogId, topicId) : 0;
        final CheckBoxCell incrementalCell = (!hasSelection && lastExportedMsgId > 0)
                ? createCheckRow(context, LocaleController.formatString(R.string.HelixArchiveIncremental, lastExportedMsgId), true, true, resourcesProvider)
                : null;
        final CheckBoxCell scheduleCell = !hasSelection
                ? createCheckRow(context, LocaleController.getString(R.string.HelixArchiveScheduleAuto), false, false, resourcesProvider)
                : null;
        if (!hasSelection) {
            if (incrementalCell != null) {
                container.addView(incrementalCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
            }
            if (scheduleCell != null) {
                container.addView(scheduleCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
            }
            container.addView(createHeader(context, LocaleController.getString(R.string.HelixArchiveDateRange), resourcesProvider),
                    LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            int[] dayOptions = {DATE_ALL, DATE_7D, DATE_30D, DATE_90D};
            String[] dayLabels = {
                    LocaleController.getString(R.string.HelixArchiveDateAll),
                    LocaleController.getString(R.string.HelixArchiveDate7d),
                    LocaleController.getString(R.string.HelixArchiveDate30d),
                    LocaleController.getString(R.string.HelixArchiveDate90d)
            };
            container.addView(
                    createChipRow(context, dayLabels, dayOptions, selectedDays, resourcesProvider),
                    LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 4)
            );
        }

        // Max file size selector
        container.addView(createHeader(context, LocaleController.getString(R.string.HelixArchiveMaxSize), resourcesProvider),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        int defaultMaxMb = HelixConfig.archiveMaxFileMb.Int();
        int initialMaxMb = (defaultMaxMb == 20 || defaultMaxMb == 50 || defaultMaxMb == 200 || defaultMaxMb <= 0)
                ? (defaultMaxMb <= 0 ? 0 : defaultMaxMb)
                : 50;
        final int[] selectedMaxMb = {initialMaxMb};
        int[] sizeOptions = {20, 50, 200, 0};
        String[] sizeLabels = {
                AndroidUtilities.formatFileSize(20L * 1024L * 1024L, true, false),
                AndroidUtilities.formatFileSize(50L * 1024L * 1024L, true, false),
                AndroidUtilities.formatFileSize(200L * 1024L * 1024L, true, false),
                LocaleController.getString(R.string.HelixArchiveMaxSizeUnlimited)
        };
        container.addView(
                createChipRow(context, sizeLabels, sizeOptions, selectedMaxMb, resourcesProvider),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 10)
        );

        // Editable archive file name
        String defaultBaseName = (!TextUtils.isEmpty(chatTitle) ? chatTitle : ("chat_" + dialogId))
                .replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_")
                .trim();
        if (defaultBaseName.length() > 48) {
            defaultBaseName = defaultBaseName.substring(0, 48).trim();
        }
        String defaultFileName = (defaultBaseName.isEmpty() ? ("chat_" + dialogId) : defaultBaseName)
                + "_" + new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());

        EditText fileNameInput = new EditText(context);
        fileNameInput.setHint(LocaleController.getString(R.string.HelixArchiveFileNameHint));
        fileNameInput.setText(defaultFileName);
        fileNameInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider));
        fileNameInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        fileNameInput.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        fileNameInput.setSingleLine(true);
        fileNameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        fileNameInput.setPadding(dp(14), dp(12), dp(14), dp(12));

        GradientDrawable nameInputBg = new GradientDrawable();
        nameInputBg.setCornerRadius(dp(10));
        nameInputBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 12));
        nameInputBg.setStroke(dp(1), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider), 64));
        fileNameInput.setBackground(nameInputBg);

        container.addView(fileNameInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 4, 21, 10));

        // Optional ZIP password
        EditText passwordInput = new EditText(context);
        passwordInput.setHint(LocaleController.getString(R.string.HelixArchivePasswordHint));
        passwordInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider));
        passwordInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        passwordInput.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        passwordInput.setSingleLine(true);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setPadding(dp(14), dp(12), dp(14), dp(12));

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setCornerRadius(dp(10));
        inputBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 12));
        inputBg.setStroke(dp(1), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider), 64));
        passwordInput.setBackground(inputBg);

        container.addView(passwordInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 21, 4, 21, 14));

        // Primary action button
        TextView exportBtn = new TextView(context);
        exportBtn.setText(LocaleController.getString(R.string.HelixArchiveStart));
        exportBtn.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider));
        exportBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        exportBtn.setTypeface(AndroidUtilities.bold());
        exportBtn.setGravity(Gravity.CENTER);
        exportBtn.setBackground(Theme.createSimpleSelectorRoundRectDrawable(
                dp(10),
                Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider),
                Theme.getColor(Theme.key_featuredStickers_addButtonPressed, resourcesProvider)
        ));
        exportBtn.setOnClickListener(v -> {
            boolean fmtHtml = htmlCell.isChecked();
            boolean fmtJson = jsonCell.isChecked();
            boolean fmtMd = mdCell.isChecked();
            if (!fmtHtml && !fmtJson && !fmtMd) {
                AndroidUtilities.shakeView(exportBtn);
                Toast.makeText(context, LocaleController.getString(R.string.HelixArchiveSelectFormat), Toast.LENGTH_SHORT).show();
                return;
            }

            ArchiveModels.ArchiveOptions opts = new ArchiveModels.ArchiveOptions();
            opts.account = account;
            opts.dialogId = dialogId;
            opts.topicId = topicId;
            opts.chatTitle = chatTitle;
            opts.selectedMessages = selectedMessages != null ? new ArrayList<>(selectedMessages) : null;
            opts.formatHtml = fmtHtml;
            opts.formatJson = fmtJson;
            opts.formatMarkdown = fmtMd;
            opts.includePhotos = photosCell.isChecked();
            opts.includeVideos = videosCell.isChecked();
            opts.includeRounds = roundsCell.isChecked();
            opts.includeVoices = voicesCell.isChecked();
            opts.includeFiles = filesCell.isChecked();
            opts.includeStickers = stickersCell.isChecked();
            opts.includeDeletedAndEdits = includeDeletedCell.isChecked();
            opts.maxFileMb = selectedMaxMb[0];
            opts.customFileName = fileNameInput.getText() != null ? fileNameInput.getText().toString().trim() : "";
            opts.password = passwordInput.getText() != null ? passwordInput.getText().toString() : "";
            if (incrementalCell != null && incrementalCell.isChecked() && lastExportedMsgId > 0) {
                opts.incremental = true;
                opts.minMessageId = lastExportedMsgId;
            }
            if (scheduleCell != null && scheduleCell.isChecked()) {
                ArchiveScheduleStore.ScheduleEntry entry = new ArchiveScheduleStore.ScheduleEntry();
                entry.account = account;
                entry.dialogId = dialogId;
                entry.topicId = topicId;
                entry.title = !TextUtils.isEmpty(chatTitle) ? chatTitle : ("Chat " + dialogId);
                entry.intervalDays = 7;
                entry.includeMedia = opts.includePhotos || opts.includeVideos || opts.includeVoices || opts.includeFiles;
                entry.incremental = true;
                entry.lastRunMs = System.currentTimeMillis();
                entry.enabled = true;
                ArchiveScheduleStore.upsert(entry);
                ArchiveScheduleJobService.syncSchedule(context);
            }

            if (selectedDays[0] > 0) {
                int nowSec = (int) (System.currentTimeMillis() / 1000L);
                opts.dateFromSec = nowSec - selectedDays[0] * 86400;
                opts.dateToSec = nowSec;
            }

            ChatArchiveService.startArchive(context, opts);
            Toast.makeText(context, LocaleController.getString(R.string.HelixArchiveStarted), Toast.LENGTH_SHORT).show();
            sheet.dismiss();
        });
        container.addView(exportBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 21, 2, 21, 0));

        scrollView.addView(container, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        sheet.setCustomView(scrollView);
        sheet.show();
    }

    private static HeaderCell createHeader(Context context, String text, Theme.ResourcesProvider resourcesProvider) {
        HeaderCell header = new HeaderCell(context, Theme.key_dialogTextBlue2, 21, 14, false, resourcesProvider);
        header.setText(text);
        return header;
    }

    private static CheckBoxCell createCheckRow(
            Context context,
            String text,
            boolean checked,
            boolean divider,
            Theme.ResourcesProvider resourcesProvider
    ) {
        CheckBoxCell cell = new CheckBoxCell(context, CheckBoxCell.TYPE_CHECK_BOX_DEFAULT, 21, resourcesProvider);
        cell.setText(text, "", checked, divider);
        cell.setBackground(Theme.getSelectorDrawable(false));
        cell.setOnClickListener(v -> cell.setChecked(!cell.isChecked(), true));
        return cell;
    }

    private static View createChipRow(
            Context context,
            String[] labels,
            int[] values,
            int[] selectedHolder,
            Theme.ResourcesProvider resourcesProvider
    ) {
        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(21), 0, dp(21), 0);

        List<TextView> chips = new ArrayList<>(labels.length);
        for (int i = 0; i < labels.length; i++) {
            final int val = values[i];
            TextView chip = new TextView(context);
            chip.setText(labels[i]);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            chip.setTypeface(AndroidUtilities.bold());
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            chip.setGravity(Gravity.CENTER);
            chips.add(chip);

            int rightMargin = (i == labels.length - 1) ? 0 : dp(8);
            LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
            lp.rightMargin = rightMargin;
            row.addView(chip, lp);

            chip.setOnClickListener(v -> {
                selectedHolder[0] = val;
                styleChips(chips, values, val, resourcesProvider);
            });
        }

        styleChips(chips, values, selectedHolder[0], resourcesProvider);
        hsv.addView(row);
        return hsv;
    }

    private static void styleChips(
            List<TextView> chips,
            int[] values,
            int selectedValue,
            Theme.ResourcesProvider resourcesProvider
    ) {
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider);
        int accentText = Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider);
        int textBlack = Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider);
        int inactiveBg = ColorUtils.setAlphaComponent(textBlack, 18);

        for (int i = 0; i < chips.size(); i++) {
            boolean selected = values[i] == selectedValue;
            TextView chip = chips.get(i);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(selected ? accent : inactiveBg);
            chip.setBackground(bg);
            chip.setTextColor(selected ? accentText : textBlack);
        }
    }
}
