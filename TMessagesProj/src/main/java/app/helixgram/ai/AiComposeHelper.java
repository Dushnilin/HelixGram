package app.helixgram.ai;

import android.content.Context;
import android.text.TextUtils;
import android.widget.Toast;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.concurrent.atomic.AtomicBoolean;

public final class AiComposeHelper {

    private static final int ACTION_FIX_GRAMMAR = 0;
    private static final int ACTION_SHORTEN = 1;
    private static final int ACTION_FORMAL = 2;
    private static final int ACTION_FRIENDLY = 3;
    private static final int ACTION_TRANSLATE_EN = 4;
    private static final int ACTION_TRANSLATE_RU = 5;

    private AiComposeHelper() {
    }

    public static void showComposeDialog(
            Context context,
            String draftText,
            Theme.ResourcesProvider resourcesProvider,
            Utilities.Callback<String> onResult
    ) {
        if (context == null || TextUtils.isEmpty(draftText) || draftText.trim().isEmpty() || onResult == null) {
            return;
        }

        CharSequence[] items = new CharSequence[]{
                LocaleController.getString(R.string.HelixAiActionFixGrammar),
                LocaleController.getString(R.string.HelixAiActionShorten),
                LocaleController.getString(R.string.HelixAiActionFormal),
                LocaleController.getString(R.string.HelixAiActionFriendly),
                LocaleController.getString(R.string.HelixAiActionTranslateEn),
                LocaleController.getString(R.string.HelixAiActionTranslateRu)
        };

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.HelixAiComposeTitle));
        builder.setItems(items, (dialog, which) -> executeAction(context, draftText, which, resourcesProvider, onResult));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.show();
    }

    private static void executeAction(
            Context context,
            String draftText,
            int action,
            Theme.ResourcesProvider resourcesProvider,
            Utilities.Callback<String> onResult
    ) {
        if (!HelixAiClient.isConfigured()) {
            Toast.makeText(context, LocaleController.getString(R.string.HelixAiNotConfigured), Toast.LENGTH_SHORT).show();
            return;
        }

        AlertDialog progressDialog = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER, resourcesProvider);
        progressDialog.setMessage(LocaleController.getString(R.string.HelixAiLoading));
        progressDialog.setCanCancel(true);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        progressDialog.setOnCancelListener(d -> cancelled.set(true));
        progressDialog.show();

        String systemPrompt = buildSystemPrompt(action);
        HelixAiClient.completeAsync(systemPrompt, draftText, (result, error) -> {
            if (cancelled.get()) {
                return;
            }
            try {
                if (progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
            } catch (Exception ignored) {
            }

            if (!TextUtils.isEmpty(error)) {
                Toast.makeText(context, error, Toast.LENGTH_LONG).show();
                return;
            }

            String cleaned = cleanRewrittenText(result, draftText);
            if (TextUtils.isEmpty(cleaned)) {
                Toast.makeText(
                        context,
                        LocaleController.formatString(R.string.HelixAiRequestFailed, "Empty response"),
                        Toast.LENGTH_SHORT
                ).show();
                return;
            }
            onResult.run(cleaned);
        });
    }

    private static String buildSystemPrompt(int action) {
        String task;
        switch (action) {
            case ACTION_FIX_GRAMMAR:
                task = "Fix all grammar, spelling, and punctuation errors in the user's message while keeping the original meaning, tone, and language.";
                break;
            case ACTION_SHORTEN:
                task = "Rewrite the user's message to be shorter, clearer, and more concise in the same language without losing key information.";
                break;
            case ACTION_FORMAL:
                task = "Rewrite the user's message in a polite, clear, professional tone in the same language.";
                break;
            case ACTION_FRIENDLY:
                task = "Rewrite the user's message in a warm, natural, friendly tone in the same language.";
                break;
            case ACTION_TRANSLATE_EN:
                task = "Translate the user's message naturally and accurately into English.";
                break;
            case ACTION_TRANSLATE_RU:
                task = "Translate the user's message naturally and accurately into Russian.";
                break;
            default:
                task = "Improve the clarity of the user's message in the same language.";
                break;
        }
        return task + " Return ONLY the final message text. "
                + "Preserve @mentions, URLs, and line breaks where appropriate. "
                + "Do not add explanations, preambles, markdown code fences, or surrounding quotation marks.";
    }

    private static String cleanRewrittenText(String rawResult, String originalDraft) {
        if (rawResult == null) {
            return "";
        }
        String text = rawResult.trim();
        if (text.isEmpty()) {
            return "";
        }

        // Strip accidental markdown code fences
        if (text.startsWith("```") && text.endsWith("```") && text.length() > 6) {
            int firstNewline = text.indexOf('\n');
            if (firstNewline > 0 && firstNewline < text.length() - 3) {
                text = text.substring(firstNewline + 1, text.length() - 3).trim();
            } else {
                text = text.substring(3, text.length() - 3).trim();
            }
        }

        // Strip accidental surrounding quotes only if the original draft didn't have them
        String trimmedDraft = originalDraft != null ? originalDraft.trim() : "";
        if (text.length() >= 2) {
            char first = text.charAt(0);
            char last = text.charAt(text.length() - 1);
            boolean wrappedDouble = first == '"' && last == '"'
                    && !(trimmedDraft.startsWith("\"") && trimmedDraft.endsWith("\""));
            boolean wrappedGuillemet = first == '«' && last == '»'
                    && !(trimmedDraft.startsWith("«") && trimmedDraft.endsWith("»"));
            if (wrappedDouble || wrappedGuillemet) {
                text = text.substring(1, text.length() - 1).trim();
            }
        }
        return text;
    }
}
