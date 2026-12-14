package app.helixgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ProfileHistoryDialog {

    private ProfileHistoryDialog() {
    }

    public static void show(
            Context context,
            long userId,
            String userName,
            Theme.ResourcesProvider resourcesProvider
    ) {
        if (context == null || userId <= 0) {
            return;
        }

        BottomSheet sheet = new BottomSheet(context, false, resourcesProvider);
        sheet.setApplyBottomPadding(false);
        sheet.setApplyTopPadding(false);

        AtomicBoolean dismissed = new AtomicBoolean(false);
        sheet.setOnDismissListener(d -> dismissed.set(true));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, dp(10), 0, dp(14));

        TextView titleView = new TextView(context);
        titleView.setText(LocaleController.getString(R.string.HelixProfileHistoryTitle));
        titleView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setPadding(dp(21), dp(8), dp(21), dp(2));
        root.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (!TextUtils.isEmpty(userName)) {
            TextView subtitleView = new TextView(context);
            subtitleView.setText(userName);
            subtitleView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            subtitleView.setSingleLine(true);
            subtitleView.setEllipsize(TextUtils.TruncateAt.END);
            subtitleView.setPadding(dp(21), 0, dp(21), dp(8));
            root.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }

        LinearLayout loadingContainer = new LinearLayout(context);
        loadingContainer.setOrientation(LinearLayout.HORIZONTAL);
        loadingContainer.setGravity(Gravity.CENTER);
        loadingContainer.setPadding(dp(21), dp(28), dp(21), dp(28));
        RadialProgressView progressView = new RadialProgressView(context, resourcesProvider);
        progressView.setSize(dp(28));
        progressView.setProgressColor(Theme.getColor(Theme.key_dialogTextBlue2, resourcesProvider));
        loadingContainer.addView(progressView, LayoutHelper.createLinear(32, 32));
        root.addView(loadingContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView emptyView = new TextView(context);
        emptyView.setText(LocaleController.getString(R.string.HelixProfileHistoryEmpty));
        emptyView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(24), dp(28), dp(24), dp(28));
        emptyView.setVisibility(View.GONE);
        root.addView(emptyView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        ScrollView scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(true);
        scrollView.setVisibility(View.GONE);

        LinearLayout listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(dp(16), dp(4), dp(16), dp(8));
        scrollView.addView(listContainer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LayoutHelper.MATCH_PARENT,
                0,
                1.0f
        );
        scrollView.setLayoutParams(scrollParams);
        root.addView(scrollView);

        LinearLayout actionsRow = new LinearLayout(context);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actionsRow.setPadding(dp(16), dp(8), dp(16), 0);

        TextView clearButton = new TextView(context);
        clearButton.setText(LocaleController.getString(R.string.Clear));
        clearButton.setTextColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
        clearButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        clearButton.setTypeface(AndroidUtilities.bold());
        clearButton.setGravity(Gravity.CENTER);
        clearButton.setPadding(dp(14), dp(8), dp(14), dp(8));
        clearButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider), 2));
        clearButton.setVisibility(View.GONE);
        actionsRow.addView(clearButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 38, 0, 0, 8, 0));

        TextView closeButton = new TextView(context);
        closeButton.setText(LocaleController.getString(R.string.Close));
        closeButton.setTextColor(Theme.getColor(Theme.key_featuredStickers_buttonText, resourcesProvider));
        closeButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        closeButton.setTypeface(AndroidUtilities.bold());
        closeButton.setGravity(Gravity.CENTER);
        closeButton.setPadding(dp(18), dp(8), dp(18), dp(8));
        closeButton.setBackground(Theme.createSimpleSelectorRoundRectDrawable(
                dp(8),
                Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider),
                Theme.getColor(Theme.key_featuredStickers_addButtonPressed, resourcesProvider)
        ));
        closeButton.setOnClickListener(v -> sheet.dismiss());
        actionsRow.addView(closeButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 38));

        root.addView(actionsRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        sheet.setCustomView(root);

        clearButton.setOnClickListener(v -> {
            AlertDialog.Builder confirm = new AlertDialog.Builder(context, resourcesProvider);
            confirm.setTitle(LocaleController.getString(R.string.HelixProfileHistoryTitle));
            confirm.setMessage(LocaleController.getString(R.string.Clear) + "?");
            confirm.setPositiveButton(LocaleController.getString(R.string.Clear), (d, w) -> {
                clearButton.setEnabled(false);
                Utilities.globalQueue.postRunnable(() -> {
                    ProfileHistoryDb.clearHistory(userId);
                    AndroidUtilities.runOnUIThread(() -> {
                        if (dismissed.get()) {
                            return;
                        }
                        listContainer.removeAllViews();
                        scrollView.setVisibility(View.GONE);
                        emptyView.setVisibility(View.VISIBLE);
                        clearButton.setVisibility(View.GONE);
                        Toast.makeText(
                                context,
                                LocaleController.getString(R.string.HelixProfileHistoryCleared),
                                Toast.LENGTH_SHORT
                        ).show();
                    });
                });
            });
            confirm.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
            confirm.show();
        });

        sheet.show();

        Utilities.globalQueue.postRunnable(() -> {
            List<ProfileHistoryDb.ChangeEntry> entries = ProfileHistoryDb.getHistory(userId);
            AndroidUtilities.runOnUIThread(() -> {
                if (dismissed.get()) {
                    return;
                }
                loadingContainer.setVisibility(View.GONE);
                if (entries.isEmpty()) {
                    emptyView.setVisibility(View.VISIBLE);
                    scrollView.setVisibility(View.GONE);
                    clearButton.setVisibility(View.GONE);
                    return;
                }

                SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault());
                listContainer.removeAllViews();
                for (int i = 0; i < entries.size(); i++) {
                    View card = buildChangeRow(context, entries.get(i), dateFormat, resourcesProvider);
                    listContainer.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));
                }
                emptyView.setVisibility(View.GONE);
                scrollView.setVisibility(View.VISIBLE);
                clearButton.setVisibility(View.VISIBLE);
            });
        });
    }

    private static View buildChangeRow(
            Context context,
            ProfileHistoryDb.ChangeEntry entry,
            SimpleDateFormat dateFormat,
            Theme.ResourcesProvider resourcesProvider
    ) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dp(10));
        cardBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 10));
        card.setBackground(cardBg);

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView fieldView = new TextView(context);
        fieldView.setText(resolveFieldLabel(entry.field));
        fieldView.setTextColor(Theme.getColor(Theme.key_dialogTextBlue2, resourcesProvider));
        fieldView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        fieldView.setTypeface(AndroidUtilities.bold());
        headerRow.addView(fieldView, new LinearLayout.LayoutParams(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        TextView dateView = new TextView(context);
        dateView.setText(dateFormat.format(new Date(entry.changedAt)));
        dateView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        headerRow.addView(dateView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        card.addView(headerRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 4));

        TextView diffView = new TextView(context);
        diffView.setText(formatDiffText(entry));
        diffView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        diffView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        diffView.setLineSpacing(dp(2), 1.0f);
        card.addView(diffView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        return card;
    }

    private static String resolveFieldLabel(String field) {
        if (ProfileHistoryDb.FIELD_NAME.equals(field)) {
            return LocaleController.getString(R.string.HelixProfileFieldName);
        }
        if (ProfileHistoryDb.FIELD_USERNAME.equals(field)) {
            return LocaleController.getString(R.string.HelixProfileFieldUsername);
        }
        if (ProfileHistoryDb.FIELD_BIO.equals(field)) {
            return LocaleController.getString(R.string.HelixProfileFieldBio);
        }
        if (ProfileHistoryDb.FIELD_PHOTO.equals(field)) {
            return LocaleController.getString(R.string.HelixProfileFieldPhoto);
        }
        return field != null ? field : "";
    }

    private static String formatDiffText(ProfileHistoryDb.ChangeEntry entry) {
        if (ProfileHistoryDb.FIELD_PHOTO.equals(entry.field)) {
            return LocaleController.getString(R.string.HelixProfilePhotoChanged);
        }
        String oldVal = TextUtils.isEmpty(entry.oldValue) ? "—" : entry.oldValue;
        String newVal = TextUtils.isEmpty(entry.newValue) ? "—" : entry.newValue;
        return oldVal + " → " + newVal;
    }
}
