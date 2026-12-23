package app.helixgram.qol;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public class QuickRepliesActivity extends BaseNekoSettingsActivity {

    private static final int MENU_ADD = 1;

    private final ArrayList<QuickReplyStore.Snippet> snippets = new ArrayList<>();

    private int emptyRow = -1;
    private int itemsStartRow = -1;
    private int itemsEndRow = -1;
    private int hintRow = -1;

    @Override
    public ActionBar createActionBar(Context context) {
        ActionBar actionBar = super.createActionBar(context);
        ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_ADD, R.drawable.baseline_add_24);

        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_ADD) {
                    showEditDialog(null);
                }
            }
        });
        return actionBar;
    }

    @Override
    protected String getActionBarTitle() {
        return "Быстрые ответы";
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        snippets.clear();
        snippets.addAll(QuickReplyStore.getAll());

        emptyRow = -1;
        itemsStartRow = -1;
        itemsEndRow = -1;
        hintRow = -1;

        if (snippets.isEmpty()) {
            emptyRow = addRow();
        } else {
            itemsStartRow = rowCount;
            for (int i = 0; i < snippets.size(); i++) {
                addRow();
            }
            itemsEndRow = rowCount;
            hintRow = addRow();
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    public void onResume() {
        updateRows();
        super.onResume();
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position < itemsStartRow || position >= itemsEndRow) {
            return;
        }
        QuickReplyStore.Snippet snippet = snippets.get(position - itemsStartRow);
        showEditDialog(snippet);
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        if (position < itemsStartRow || position >= itemsEndRow) {
            return false;
        }
        Context ctx = getParentActivity();
        if (ctx == null) {
            return false;
        }
        QuickReplyStore.Snippet snippet = snippets.get(position - itemsStartRow);
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle("/" + snippet.shortcut);
        builder.setItems(new CharSequence[]{"Редактировать", "Удалить"}, (dialog, which) -> {
            if (which == 0) {
                showEditDialog(snippet);
            } else if (which == 1) {
                confirmDelete(snippet);
            }
        });
        showDialog(builder.create());
        return true;
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private void showEditDialog(QuickReplyStore.Snippet existing) {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        boolean isEdit = existing != null;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(8), dp(22), dp(4));

        EditText shortcutInput = createStyledInput(ctx, "Команда (например: hi)", true);
        if (isEdit && existing.shortcut != null) {
            shortcutInput.setText(existing.shortcut);
        }
        container.addView(shortcutInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        EditText titleInput = createStyledInput(ctx, "Название (необязательно)", false);
        titleInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (isEdit && existing.title != null) {
            titleInput.setText(existing.title);
        }
        container.addView(titleInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        EditText bodyInput = createStyledInput(ctx, "Текст шаблона", false);
        bodyInput.setSingleLine(false);
        bodyInput.setMinLines(3);
        bodyInput.setMaxLines(7);
        bodyInput.setGravity(Gravity.TOP | Gravity.START);
        bodyInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (isEdit && existing.body != null) {
            bodyInput.setText(existing.body);
        }
        container.addView(bodyInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 8));

        TextView varsHint = new TextView(ctx);
        varsHint.setText("Переменные: {date}, {time}, {name}, {chat}, {me}");
        varsHint.setTextColor(Theme.getColor(Theme.key_dialogTextGray2, resourcesProvider));
        varsHint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        container.addView(varsHint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(isEdit ? "Редактировать шаблон" : "Новый шаблон");
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), null);
        if (isEdit) {
            builder.setNeutralButton("Удалить", (d, w) -> confirmDelete(existing));
        }
        builder.setNegativeButton(getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            View neutralBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neutralBtn instanceof TextView) {
                ((TextView) neutralBtn).setTextColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
            }
            View positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (positiveBtn != null) {
                positiveBtn.setOnClickListener(v -> {
                    String rawShortcut = shortcutInput.getText() != null ? shortcutInput.getText().toString() : "";
                    String normalizedShortcut = QuickReplyStore.normalizeShortcut(rawShortcut);
                    String title = titleInput.getText() != null ? titleInput.getText().toString().trim() : "";
                    String body = bodyInput.getText() != null ? bodyInput.getText().toString() : "";

                    if (normalizedShortcut.isEmpty()) {
                        AndroidUtilities.shakeView(shortcutInput);
                        Toast.makeText(ctx, "Введите команду (например, hi)", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (body.trim().isEmpty()) {
                        AndroidUtilities.shakeView(bodyInput);
                        Toast.makeText(ctx, "Введите текст шаблона", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    if (isEdit && existing.shortcut != null && !existing.shortcut.equalsIgnoreCase(normalizedShortcut)) {
                        QuickReplyStore.remove(existing.shortcut);
                    }
                    QuickReplyStore.upsert(new QuickReplyStore.Snippet(normalizedShortcut, title, body));
                    refreshList();
                    dialog.dismiss();
                });
            }
            shortcutInput.requestFocus();
            AndroidUtilities.showKeyboard(shortcutInput);
        });
        showDialog(dialog);
    }

    private void confirmDelete(QuickReplyStore.Snippet snippet) {
        Context ctx = getParentActivity();
        if (ctx == null || snippet == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle("Удалить шаблон");
        builder.setMessage("Удалить /" + snippet.shortcut + "?");
        builder.setPositiveButton("Удалить", (d, w) -> {
            QuickReplyStore.remove(snippet.shortcut);
            refreshList();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            View positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (positiveBtn instanceof TextView) {
                ((TextView) positiveBtn).setTextColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
            }
        });
        showDialog(dialog);
    }

    @SuppressLint("NotifyDataSetChanged")
    private void refreshList() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private EditText createStyledInput(Context ctx, String hint, boolean singleLine) {
        EditText editText = new EditText(ctx);
        editText.setHint(hint);
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        editText.setSingleLine(singleLine);
        if (singleLine) {
            editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        editText.setPadding(dp(12), dp(10), dp(12), dp(10));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider), 12));
        bg.setStroke(dp(1), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextGray3, resourcesProvider), 64));
        editText.setBackground(bg);
        return editText;
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            int type = holder.getItemViewType();
            if (type == TYPE_DETAIL_SETTINGS && position >= itemsStartRow && position < itemsEndRow) {
                TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                cell.setMultilineDetail(true);
                QuickReplyStore.Snippet snippet = snippets.get(position - itemsStartRow);
                String header = "/" + snippet.shortcut;
                if (!TextUtils.isEmpty(snippet.title)) {
                    header = header + " • " + snippet.title;
                }
                boolean divider = position < itemsEndRow - 1;
                cell.setTextAndValue(header, snippet.body, divider);
            } else if (type == TYPE_INFO_PRIVACY) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                if (position == emptyRow) {
                    cell.setText("Нет шаблонов быстрых ответов. Нажмите + вверху, чтобы создать первый шаблон.\n\nПеременные: {date}, {time}, {name}, {chat}, {me}");
                } else if (position == hintRow) {
                    cell.setText("Введите /команда в поле ввода сообщения, чтобы подставить шаблон. Поддерживаются переменные: {date}, {time}, {name}, {chat}, {me}.");
                }
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == TYPE_DETAIL_SETTINGS;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == emptyRow || position == hintRow) {
                return TYPE_INFO_PRIVACY;
            }
            if (position >= itemsStartRow && position < itemsEndRow) {
                return TYPE_DETAIL_SETTINGS;
            }
            return TYPE_SHADOW;
        }
    }
}
