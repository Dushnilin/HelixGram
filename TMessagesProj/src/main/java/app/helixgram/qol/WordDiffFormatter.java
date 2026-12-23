package app.helixgram.qol;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.util.TypedValue;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.List;

public final class WordDiffFormatter {

    private static final int MAX_WORD_TOKENS = 1000;
    private static final long MAX_DP_CELLS = 1_500_000L;

    private static final int COLOR_DEL_FG = 0xFFE53935;
    private static final int COLOR_DEL_BG = 0x28E53935;
    private static final int COLOR_ADD_FG = 0xFF2E7D32;
    private static final int COLOR_ADD_BG = 0x282E7D32;

    private static final int OP_EQUAL = 0;
    private static final int OP_DELETE = 1;
    private static final int OP_INSERT = 2;

    private static final class DiffOp {
        final int type;
        final String text;

        DiffOp(int type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    private WordDiffFormatter() {
    }

    public static SpannableStringBuilder formatDiff(String oldText, String newText) {
        String oldSafe = oldText == null ? "" : oldText;
        String newSafe = newText == null ? "" : newText;

        SpannableStringBuilder builder = new SpannableStringBuilder();
        if (TextUtils.equals(oldSafe, newSafe)) {
            builder.append(newSafe);
            return builder;
        }
        if (oldSafe.isEmpty()) {
            appendStyled(builder, newSafe, OP_INSERT);
            return builder;
        }
        if (newSafe.isEmpty()) {
            appendStyled(builder, oldSafe, OP_DELETE);
            return builder;
        }

        List<String> oldTokens = tokenizeWords(oldSafe);
        List<String> newTokens = tokenizeWords(newSafe);

        List<DiffOp> ops;
        if (oldTokens.size() > MAX_WORD_TOKENS || newTokens.size() > MAX_WORD_TOKENS) {
            List<String> oldLines = tokenizeLines(oldSafe);
            List<String> newLines = tokenizeLines(newSafe);
            ops = diffTokenLists(oldLines, newLines);
        } else {
            ops = diffTokenLists(oldTokens, newTokens);
        }

        for (int i = 0; i < ops.size(); i++) {
            DiffOp op = ops.get(i);
            appendStyled(builder, op.text, op.type);
        }
        return builder;
    }

    public static void showDiffDialog(
            Context ctx,
            String title,
            String oldText,
            String newText,
            Theme.ResourcesProvider rp
    ) {
        if (ctx == null) {
            return;
        }
        String oldSafe = oldText == null ? "" : oldText;
        String newSafe = newText == null ? "" : newText;
        SpannableStringBuilder diff = formatDiff(oldSafe, newSafe);

        ScrollView scrollView = new ScrollView(ctx);
        scrollView.setVerticalScrollBarEnabled(true);

        TextView textView = new TextView(ctx);
        textView.setText(diff);
        textView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        textView.setLineSpacing(dp(2), 1.0f);
        textView.setTextIsSelectable(true);
        textView.setPadding(dp(22), dp(12), dp(22), dp(12));
        scrollView.addView(textView);

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(!TextUtils.isEmpty(title) ? title : "Сравнение изменений");
        builder.setView(scrollView);
        builder.setPositiveButton("Копировать новый", (dialog, which) -> {
            AndroidUtilities.addToClipboard(newSafe);
            Toast.makeText(ctx, LocaleController.getString(R.string.TextCopied), Toast.LENGTH_SHORT).show();
        });
        builder.setNeutralButton("Копировать старый", (dialog, which) -> {
            AndroidUtilities.addToClipboard(oldSafe);
            Toast.makeText(ctx, LocaleController.getString(R.string.TextCopied), Toast.LENGTH_SHORT).show();
        });
        builder.setNegativeButton("Закрыть", null);
        builder.create().show();
    }

    private static void appendStyled(SpannableStringBuilder builder, String text, int opType) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        int start = builder.length();
        builder.append(text);
        int end = builder.length();
        if (opType == OP_DELETE) {
            builder.setSpan(new StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            builder.setSpan(new ForegroundColorSpan(COLOR_DEL_FG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            builder.setSpan(new BackgroundColorSpan(COLOR_DEL_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } else if (opType == OP_INSERT) {
            builder.setSpan(new ForegroundColorSpan(COLOR_ADD_FG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            builder.setSpan(new BackgroundColorSpan(COLOR_ADD_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static List<String> tokenizeWords(String text) {
        List<String> tokens = new ArrayList<>();
        int len = text.length();
        int i = 0;
        while (i < len) {
            char c = text.charAt(i);
            if (c == '\r') {
                if (i + 1 < len && text.charAt(i + 1) == '\n') {
                    tokens.add("\r\n");
                    i += 2;
                } else {
                    tokens.add("\r");
                    i++;
                }
            } else if (c == '\n') {
                tokens.add("\n");
                i++;
            } else if (Character.isWhitespace(c)) {
                int start = i;
                i++;
                while (i < len) {
                    char next = text.charAt(i);
                    if (next == '\n' || next == '\r' || !Character.isWhitespace(next)) {
                        break;
                    }
                    i++;
                }
                tokens.add(text.substring(start, i));
            } else {
                int start = i;
                i++;
                while (i < len && !Character.isWhitespace(text.charAt(i))) {
                    i++;
                }
                tokens.add(text.substring(start, i));
            }
        }
        return tokens;
    }

    private static List<String> tokenizeLines(String text) {
        List<String> lines = new ArrayList<>();
        int len = text.length();
        int start = 0;
        for (int i = 0; i < len; i++) {
            if (text.charAt(i) == '\n') {
                lines.add(text.substring(start, i + 1));
                start = i + 1;
            }
        }
        if (start < len) {
            lines.add(text.substring(start));
        }
        return lines;
    }

    private static List<DiffOp> diffTokenLists(List<String> oldList, List<String> newList) {
        int oldSize = oldList.size();
        int newSize = newList.size();

        int prefix = 0;
        int minLen = Math.min(oldSize, newSize);
        while (prefix < minLen && oldList.get(prefix).equals(newList.get(prefix))) {
            prefix++;
        }

        int suffix = 0;
        while (suffix < (minLen - prefix)
                && oldList.get(oldSize - 1 - suffix).equals(newList.get(newSize - 1 - suffix))) {
            suffix++;
        }

        List<DiffOp> result = new ArrayList<>();
        if (prefix > 0) {
            addMerged(result, OP_EQUAL, joinRange(oldList, 0, prefix));
        }

        int midOldLen = oldSize - prefix - suffix;
        int midNewLen = newSize - prefix - suffix;

        if (midOldLen > 0 && midNewLen == 0) {
            addMerged(result, OP_DELETE, joinRange(oldList, prefix, oldSize - suffix));
        } else if (midNewLen > 0 && midOldLen == 0) {
            addMerged(result, OP_INSERT, joinRange(newList, prefix, newSize - suffix));
        } else if (midOldLen > 0 && midNewLen > 0) {
            long cells = (long) (midOldLen + 1) * (long) (midNewLen + 1);
            if (cells > MAX_DP_CELLS) {
                addMerged(result, OP_DELETE, joinRange(oldList, prefix, oldSize - suffix));
                addMerged(result, OP_INSERT, joinRange(newList, prefix, newSize - suffix));
            } else {
                List<String> midOld = oldList.subList(prefix, oldSize - suffix);
                List<String> midNew = newList.subList(prefix, newSize - suffix);
                List<DiffOp> midOps = computeLcsOps(midOld, midNew);
                for (int i = 0; i < midOps.size(); i++) {
                    DiffOp op = midOps.get(i);
                    addMerged(result, op.type, op.text);
                }
            }
        }

        if (suffix > 0) {
            addMerged(result, OP_EQUAL, joinRange(oldList, oldSize - suffix, oldSize));
        }
        return result;
    }

    private static List<DiffOp> computeLcsOps(List<String> a, List<String> b) {
        int m = a.size();
        int n = b.size();
        int[][] dp = new int[m + 1][n + 1];

        for (int i = m - 1; i >= 0; i--) {
            String ai = a.get(i);
            for (int j = n - 1; j >= 0; j--) {
                if (ai.equals(b.get(j))) {
                    dp[i][j] = dp[i + 1][j + 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
        }

        List<DiffOp> ops = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < m && j < n) {
            if (a.get(i).equals(b.get(j))) {
                addMerged(ops, OP_EQUAL, a.get(i));
                i++;
                j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                addMerged(ops, OP_DELETE, a.get(i));
                i++;
            } else {
                addMerged(ops, OP_INSERT, b.get(j));
                j++;
            }
        }
        while (i < m) {
            addMerged(ops, OP_DELETE, a.get(i));
            i++;
        }
        while (j < n) {
            addMerged(ops, OP_INSERT, b.get(j));
            j++;
        }
        return ops;
    }

    private static void addMerged(List<DiffOp> ops, int type, String text) {
        if (TextUtils.isEmpty(text)) {
            return;
        }
        if (!ops.isEmpty()) {
            DiffOp last = ops.get(ops.size() - 1);
            if (last.type == type) {
                ops.set(ops.size() - 1, new DiffOp(type, last.text + text));
                return;
            }
        }
        ops.add(new DiffOp(type, text));
    }

    private static String joinRange(List<String> list, int from, int to) {
        if (from >= to) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}
