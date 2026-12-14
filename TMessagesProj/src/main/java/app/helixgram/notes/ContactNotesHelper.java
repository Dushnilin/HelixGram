package app.helixgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import app.helixgram.HelixConfig;

public final class ContactNotesHelper {

    private ContactNotesHelper() {
    }

    public static void showEditNoteDialog(
            Context context,
            long dialogId,
            String peerTitle,
            Theme.ResourcesProvider resourcesProvider,
            Runnable onSaved
    ) {
        if (context == null) {
            return;
        }
        HelixConfig.ensureLoaded();
        String existingNote = HelixConfig.getNote(dialogId);

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.HelixNoteTitle));
        if (!TextUtils.isEmpty(peerTitle)) {
            builder.setSubtitle(peerTitle);
        }

        FrameLayout container = new FrameLayout(context);
        EditText editText = new EditText(context);
        editText.setText(existingNote);
        if (!TextUtils.isEmpty(existingNote)) {
            editText.setSelection(existingNote.length());
        }
        editText.setHint(LocaleController.getString(R.string.HelixNoteInputHint));
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        editText.setSingleLine(false);
        editText.setMinLines(3);
        editText.setMaxLines(8);
        editText.setGravity(Gravity.TOP | Gravity.START);
        editText.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editText.setPadding(dp(12), dp(10), dp(12), dp(10));

        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setCornerRadius(dp(10));
        inputBg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 12));
        inputBg.setStroke(dp(1), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider), 64));
        editText.setBackground(inputBg);

        container.addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 22, 8, 22, 8));
        builder.setView(container);

        builder.setPositiveButton(LocaleController.getString(R.string.Save), (dialog, which) -> {
            String raw = editText.getText() != null ? editText.getText().toString() : "";
            String trimmed = raw.trim();
            HelixConfig.setNote(dialogId, trimmed);
            Toast.makeText(
                    context,
                    LocaleController.getString(trimmed.isEmpty() ? R.string.HelixNoteCleared : R.string.HelixNoteSaved),
                    Toast.LENGTH_SHORT
            ).show();
            if (onSaved != null) {
                onSaved.run();
            }
        });

        if (!TextUtils.isEmpty(existingNote)) {
            builder.setNeutralButton(LocaleController.getString(R.string.Clear), (dialog, which) -> {
                HelixConfig.setNote(dialogId, "");
                Toast.makeText(context, LocaleController.getString(R.string.HelixNoteCleared), Toast.LENGTH_SHORT).show();
                if (onSaved != null) {
                    onSaved.run();
                }
            });
        }

        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            View neutralButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neutralButton instanceof android.widget.TextView) {
                ((android.widget.TextView) neutralButton).setTextColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
            }
            editText.requestFocus();
            AndroidUtilities.showKeyboard(editText);
        });
        dialog.show();
    }
}
