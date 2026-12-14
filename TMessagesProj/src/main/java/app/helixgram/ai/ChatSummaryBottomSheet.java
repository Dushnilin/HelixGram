package app.helixgram.ai;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RadialProgressView;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ChatSummaryBottomSheet extends BottomSheet {

    private static final Pattern MSG_REF_PATTERN = Pattern.compile("\\[#(\\d+)]");
    private static final Pattern BOLD_PATTERN = Pattern.compile("\\*\\*(.+?)\\*\\*");

    private final Utilities.Callback<Integer> onJumpToMessage;
    private final LinearLayout loadingContainer;
    private final ScrollView scrollView;
    private final TextView contentTextView;
    private final TextView subtitleView;
    private final TextView copyButton;

    private String rawSummaryText = "";

    public ChatSummaryBottomSheet(
            Context context,
            Theme.ResourcesProvider resourcesProvider,
            Utilities.Callback<Integer> onJumpToMessage
    ) {
        super(context, false, resourcesProvider);
        this.onJumpToMessage = onJumpToMessage;
        setApplyBottomPadding(false);
        setApplyTopPadding(false);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, dp(10), 0, dp(14));

        TextView titleView = new TextView(context);
        titleView.setText(LocaleController.getString(R.string.HelixAiSummaryTitle));
        titleView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setPadding(dp(21), dp(8), dp(21), dp(2));
        root.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        subtitleView = new TextView(context);
        subtitleView.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        subtitleView.setPadding(dp(21), 0, dp(21), dp(8));
        subtitleView.setVisibility(View.GONE);
        root.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        loadingContainer = new LinearLayout(context);
        loadingContainer.setOrientation(LinearLayout.HORIZONTAL);
        loadingContainer.setGravity(Gravity.CENTER_VERTICAL);
        loadingContainer.setPadding(dp(21), dp(20), dp(21), dp(24));

        RadialProgressView progressView = new RadialProgressView(context, resourcesProvider);
        progressView.setSize(dp(26));
        progressView.setProgressColor(Theme.getColor(Theme.key_dialogTextBlue2, resourcesProvider));
        loadingContainer.addView(progressView, LayoutHelper.createLinear(30, 30, Gravity.CENTER_VERTICAL, 0, 0, 14, 0));

        TextView loadingText = new TextView(context);
        loadingText.setText(LocaleController.getString(R.string.HelixAiLoading));
        loadingText.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
        loadingText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        loadingContainer.addView(loadingText, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        root.addView(loadingContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(true);
        scrollView.setVisibility(View.GONE);

        contentTextView = new TextView(context);
        contentTextView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        contentTextView.setLinkTextColor(Theme.getColor(Theme.key_dialogTextLink, resourcesProvider));
        contentTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        contentTextView.setLineSpacing(dp(3), 1.0f);
        contentTextView.setPadding(dp(21), dp(8), dp(21), dp(12));
        contentTextView.setMovementMethod(LinkMovementMethod.getInstance());
        scrollView.addView(contentTextView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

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

        copyButton = new TextView(context);
        copyButton.setText(LocaleController.getString(R.string.Copy));
        copyButton.setTextColor(Theme.getColor(Theme.key_dialogButton, resourcesProvider));
        copyButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        copyButton.setTypeface(AndroidUtilities.bold());
        copyButton.setGravity(Gravity.CENTER);
        copyButton.setPadding(dp(14), dp(8), dp(14), dp(8));
        copyButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider), 2));
        copyButton.setVisibility(View.GONE);
        copyButton.setOnClickListener(v -> {
            if (!TextUtils.isEmpty(rawSummaryText)) {
                AndroidUtilities.addToClipboard(rawSummaryText);
                Toast.makeText(getContext(), LocaleController.getString(R.string.HelixAiSummaryCopied), Toast.LENGTH_SHORT).show();
            }
        });
        actionsRow.addView(copyButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 38, 0, 0, 8, 0));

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
        closeButton.setOnClickListener(v -> dismiss());
        actionsRow.addView(closeButton, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 38));

        root.addView(actionsRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        setCustomView(root);
    }

    public void setSubtitle(String subtitle) {
        if (TextUtils.isEmpty(subtitle)) {
            subtitleView.setVisibility(View.GONE);
        } else {
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(View.VISIBLE);
        }
    }

    public void setLoading(boolean loading) {
        loadingContainer.setVisibility(loading ? View.VISIBLE : View.GONE);
        scrollView.setVisibility(loading ? View.GONE : View.VISIBLE);
        if (loading) {
            copyButton.setVisibility(View.GONE);
        }
    }

    public void setSummary(String summaryText) {
        setLoading(false);
        rawSummaryText = summaryText != null ? summaryText.trim() : "";
        contentTextView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        contentTextView.setText(formatSummarySpannable(rawSummaryText));
        copyButton.setVisibility(TextUtils.isEmpty(rawSummaryText) ? View.GONE : View.VISIBLE);
    }

    public void setError(String errorText) {
        setLoading(false);
        rawSummaryText = "";
        copyButton.setVisibility(View.GONE);
        contentTextView.setTextColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
        contentTextView.setText(!TextUtils.isEmpty(errorText)
                ? errorText
                : LocaleController.formatString(R.string.HelixAiRequestFailed, "Unknown error"));
    }

    private CharSequence formatSummarySpannable(String text) {
        if (TextUtils.isEmpty(text)) {
            return "";
        }

        // Convert simple **bold** segments while preserving character offsets for [#id] references
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        Matcher boldMatcher = BOLD_PATTERN.matcher(text);
        int lastEnd = 0;
        while (boldMatcher.find()) {
            ssb.append(text, lastEnd, boldMatcher.start());
            int spanStart = ssb.length();
            String inner = boldMatcher.group(1);
            if (inner != null) {
                ssb.append(inner);
                ssb.setSpan(new StyleSpan(Typeface.BOLD), spanStart, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            lastEnd = boldMatcher.end();
        }
        if (lastEnd < text.length()) {
            ssb.append(text, lastEnd, text.length());
        }

        Matcher refMatcher = MSG_REF_PATTERN.matcher(ssb);
        while (refMatcher.find()) {
            String idStr = refMatcher.group(1);
            if (idStr == null) {
                continue;
            }
            final int msgId;
            try {
                msgId = Integer.parseInt(idStr);
            } catch (NumberFormatException ignored) {
                continue;
            }
            int start = refMatcher.start();
            int end = refMatcher.end();
            ssb.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    dismiss();
                    if (onJumpToMessage != null) {
                        onJumpToMessage.run(msgId);
                    }
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    super.updateDrawState(ds);
                    ds.setColor(Theme.getColor(Theme.key_dialogTextLink, resourcesProvider));
                    ds.setUnderlineText(false);
                    ds.setTypeface(AndroidUtilities.bold());
                }
            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return ssb;
    }
}
