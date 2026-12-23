package app.helixgram.qol;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public class HelixBookmarksActivity extends BaseNekoSettingsActivity {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_TAG_FILTER = 2;

    private final ArrayList<HelixBookmarkStore.Bookmark> bookmarks = new ArrayList<>();

    private ActionBarMenuItem tagFilterItem;
    private String searchQuery = "";
    private String selectedTag = "";
    private boolean loading = true;

    private int emptyRow = -1;
    private int itemsStartRow = -1;
    private int itemsEndRow = -1;

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        reloadBookmarksAsync();
        return true;
    }

    @Override
    public ActionBar createActionBar(Context context) {
        ActionBar actionBar = super.createActionBar(context);
        ActionBarMenu menu = actionBar.createMenu();

        ActionBarMenuItem searchItem = menu.addItem(MENU_SEARCH, R.drawable.outline_header_search)
                .setIsSearchField(true)
                .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                    @Override
                    public void onSearchCollapse() {
                        searchQuery = "";
                        reloadBookmarksAsync();
                    }

                    @Override
                    public void onTextChanged(EditText editText) {
                        searchQuery = editText.getText() != null ? editText.getText().toString() : "";
                        reloadBookmarksAsync();
                    }

                    @Override
                    public void onSearchPressed(EditText editText) {
                        searchQuery = editText.getText() != null ? editText.getText().toString() : "";
                        reloadBookmarksAsync();
                    }
                });
        searchItem.setSearchFieldHint("Поиск по закладкам");

        tagFilterItem = menu.addItem(MENU_TAG_FILTER, getTagFilterLabel());

        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_TAG_FILTER) {
                    showTagFilterDialog();
                }
            }
        });
        return actionBar;
    }

    @Override
    protected String getActionBarTitle() {
        return "Закладки";
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        emptyRow = -1;
        itemsStartRow = -1;
        itemsEndRow = -1;

        if (bookmarks.isEmpty()) {
            if (!loading) {
                emptyRow = addRow();
            }
        } else {
            itemsStartRow = rowCount;
            for (int i = 0; i < bookmarks.size(); i++) {
                addRow();
            }
            itemsEndRow = rowCount;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        reloadBookmarksAsync();
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position < itemsStartRow || position >= itemsEndRow) {
            return;
        }
        HelixBookmarkStore.Bookmark bookmark = bookmarks.get(position - itemsStartRow);
        openBookmark(bookmark);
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
        HelixBookmarkStore.Bookmark bookmark = bookmarks.get(position - itemsStartRow);
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(!TextUtils.isEmpty(bookmark.chatTitle) ? bookmark.chatTitle : "Закладка");
        builder.setItems(new CharSequence[]{
                "Редактировать теги и заметку",
                "Копировать текст",
                "Удалить"
        }, (dialog, which) -> {
            if (which == 0) {
                showEditBookmarkDialog(bookmark);
            } else if (which == 1) {
                String copyText = !TextUtils.isEmpty(bookmark.snippet) ? bookmark.snippet : bookmark.note;
                if (!TextUtils.isEmpty(copyText)) {
                    AndroidUtilities.addToClipboard(copyText);
                    BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
                }
            } else if (which == 2) {
                Utilities.globalQueue.postRunnable(() -> {
                    HelixBookmarkStore.remove(bookmark.id);
                    AndroidUtilities.runOnUIThread(this::reloadBookmarksAsync);
                });
            }
        });
        showDialog(builder.create());
        return true;
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private void reloadBookmarksAsync() {
        if (isDuressActiveSafe()) {
            loading = false;
            bookmarks.clear();
            refreshListOnUi();
            return;
        }

        final String tagSnapshot = selectedTag;
        final String querySnapshot = searchQuery;
        loading = true;
        Utilities.globalQueue.postRunnable(() -> {
            List<HelixBookmarkStore.Bookmark> loaded = isDuressActiveSafe()
                    ? new ArrayList<>()
                    : HelixBookmarkStore.getAll(tagSnapshot, querySnapshot);
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished) {
                    return;
                }
                loading = false;
                bookmarks.clear();
                if (!isDuressActiveSafe()) {
                    bookmarks.addAll(loaded);
                }
                refreshListOnUi();
            });
        });
    }

    @SuppressLint("NotifyDataSetChanged")
    private void refreshListOnUi() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private void showTagFilterDialog() {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        if (isDuressActiveSafe()) {
            AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
            builder.setTitle("Фильтр по тегу");
            builder.setItems(new CharSequence[]{"Все"}, (d, which) -> {
                selectedTag = "";
                updateTagFilterLabel();
                reloadBookmarksAsync();
            });
            showDialog(builder.create());
            return;
        }

        Utilities.globalQueue.postRunnable(() -> {
            List<String> tags = HelixBookmarkStore.getAllTags();
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished || getParentActivity() == null) {
                    return;
                }
                ArrayList<String> labels = new ArrayList<>();
                ArrayList<String> values = new ArrayList<>();
                labels.add("Все");
                values.add("");
                for (int i = 0; i < tags.size(); i++) {
                    String tag = tags.get(i);
                    labels.add(tag);
                    values.add(tag);
                }

                AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), resourcesProvider);
                builder.setTitle("Фильтр по тегу");
                builder.setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> {
                    if (which >= 0 && which < values.size()) {
                        selectedTag = values.get(which);
                        updateTagFilterLabel();
                        reloadBookmarksAsync();
                    }
                });
                showDialog(builder.create());
            });
        });
    }

    private void updateTagFilterLabel() {
        if (tagFilterItem != null) {
            tagFilterItem.setText(getTagFilterLabel());
        }
    }

    private String getTagFilterLabel() {
        return TextUtils.isEmpty(selectedTag) ? "Все" : selectedTag;
    }

    private void openBookmark(HelixBookmarkStore.Bookmark b) {
        if (b == null || b.dialogId == 0) {
            return;
        }
        Bundle args = new Bundle();
        long dialogId = b.dialogId;
        if (DialogObject.isEncryptedDialog(dialogId)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        } else if (dialogId > 0) {
            args.putLong("user_id", dialogId);
        } else {
            args.putLong("chat_id", -dialogId);
        }
        if (b.messageId > 0) {
            args.putInt("message_id", b.messageId);
        }
        if (b.topicId != 0) {
            args.putLong("topic_id", b.topicId);
        }
        presentFragment(new ChatActivity(args));
    }

    private void showEditBookmarkDialog(HelixBookmarkStore.Bookmark bookmark) {
        Context ctx = getParentActivity();
        if (ctx == null || bookmark == null) {
            return;
        }
        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(8), dp(22), dp(4));

        EditText tagsInput = createStyledInput(ctx, "Теги (например: #работа #важно)", true);
        if (!TextUtils.isEmpty(bookmark.tags)) {
            tagsInput.setText(bookmark.tags);
            tagsInput.setSelection(bookmark.tags.length());
        }
        container.addView(tagsInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        EditText noteInput = createStyledInput(ctx, "Заметка (необязательно)", false);
        noteInput.setSingleLine(false);
        noteInput.setMinLines(2);
        noteInput.setMaxLines(5);
        noteInput.setGravity(Gravity.TOP | Gravity.START);
        noteInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (!TextUtils.isEmpty(bookmark.note)) {
            noteInput.setText(bookmark.note);
        }
        container.addView(noteInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle("Редактировать закладку");
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            bookmark.tags = HelixBookmarkStore.normalizeTags(
                    tagsInput.getText() != null ? tagsInput.getText().toString() : ""
            );
            bookmark.note = noteInput.getText() != null ? noteInput.getText().toString().trim() : "";
            Utilities.globalQueue.postRunnable(() -> {
                HelixBookmarkStore.upsert(bookmark);
                AndroidUtilities.runOnUIThread(() -> {
                    Toast.makeText(ctx.getApplicationContext(), "Закладка обновлена", Toast.LENGTH_SHORT).show();
                    reloadBookmarksAsync();
                });
            });
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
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

    private static boolean isDuressActiveSafe() {
        try {
            return app.helixgram.privacy.DuressPinManager.isDuressActive();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private String buildRowHeader(HelixBookmarkStore.Bookmark b) {
        StringBuilder sb = new StringBuilder();
        sb.append(!TextUtils.isEmpty(b.chatTitle) ? b.chatTitle : String.valueOf(b.dialogId));
        if (!TextUtils.isEmpty(b.senderName) && !TextUtils.equals(b.senderName, b.chatTitle)) {
            sb.append(" • ").append(b.senderName);
        }
        if (b.msgDate > 0) {
            String formatted = LocaleController.formatDate(b.msgDate)
                    + " " + LocaleController.getInstance().getFormatterDay().format(b.msgDate * 1000L);
            sb.append(" • ").append(formatted);
        }
        return sb.toString();
    }

    private String buildRowValue(HelixBookmarkStore.Bookmark b) {
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(b.tags)) {
            sb.append(b.tags);
        }
        if (!TextUtils.isEmpty(b.note)) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append("Заметка: ").append(b.note);
        }
        if (!TextUtils.isEmpty(b.snippet)) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(b.snippet);
        }
        return sb.length() > 0 ? sb.toString() : "[Сообщение #" + b.messageId + "]";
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
                HelixBookmarkStore.Bookmark b = bookmarks.get(position - itemsStartRow);
                boolean divider = position < itemsEndRow - 1;
                cell.setTextAndValue(buildRowHeader(b), buildRowValue(b), divider);
            } else if (type == TYPE_INFO_PRIVACY && position == emptyRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText("Список закладок пуст.");
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == TYPE_DETAIL_SETTINGS;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == emptyRow) {
                return TYPE_INFO_PRIVACY;
            }
            if (position >= itemsStartRow && position < itemsEndRow) {
                return TYPE_DETAIL_SETTINGS;
            }
            return TYPE_SHADOW;
        }
    }
}
