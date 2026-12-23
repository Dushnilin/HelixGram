package app.helixgram.privacy;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.AyuDatabase;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.Locale;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public class GlobalDeletedHistoryActivity extends BaseNekoSettingsActivity {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_FILTER = 2;

    private static final int FILTER_ALL = 0;
    private static final int FILTER_DELETED = 1;
    private static final int FILTER_EDITED = 2;

    private static final int QUERY_LIMIT = 300;

    private final ArrayList<FeedEntry> allEntries = new ArrayList<>();
    private final ArrayList<FeedEntry> filteredEntries = new ArrayList<>();

    private ActionBarMenuItem filterItem;
    private String searchQuery = "";
    private int filterMode = FILTER_ALL;
    private boolean loading = true;

    private int emptyRow = -1;
    private int entriesStartRow = -1;
    private int entriesEndRow = -1;

    private static final class FeedEntry {
        final boolean isEdited;
        final long dialogId;
        final long fromId;
        final int messageId;
        final int date;
        final int entityCreateDate;
        final String text;
        final String mimeType;
        String chatTitle;
        String senderName;

        FeedEntry(boolean isEdited, long dialogId, long fromId, int messageId, int date, int entityCreateDate, String text, String mimeType) {
            this.isEdited = isEdited;
            this.dialogId = dialogId;
            this.fromId = fromId;
            this.messageId = messageId;
            this.date = date;
            this.entityCreateDate = entityCreateDate;
            this.text = text;
            this.mimeType = mimeType;
        }
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        loadHistoryAsync();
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
                        applyFilterAndRefresh();
                    }

                    @Override
                    public void onTextChanged(EditText editText) {
                        searchQuery = editText.getText() != null ? editText.getText().toString() : "";
                        applyFilterAndRefresh();
                    }

                    @Override
                    public void onSearchPressed(EditText editText) {
                        searchQuery = editText.getText() != null ? editText.getText().toString() : "";
                        applyFilterAndRefresh();
                    }
                });
        searchItem.setSearchFieldHint(getString(R.string.HelixGlobalDeletedSearchHint));

        filterItem = menu.addItem(MENU_FILTER, getFilterLabel());

        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_FILTER) {
                    cycleFilterMode();
                }
            }
        });
        return actionBar;
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.HelixGlobalDeletedTitle);
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        emptyRow = -1;
        entriesStartRow = -1;
        entriesEndRow = -1;

        if (filteredEntries.isEmpty()) {
            if (!loading) {
                emptyRow = addRow();
            }
        } else {
            entriesStartRow = rowCount;
            for (int i = 0; i < filteredEntries.size(); i++) {
                addRow();
            }
            entriesEndRow = rowCount;
        }
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position < entriesStartRow || position >= entriesEndRow) {
            return;
        }
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        FeedEntry entry = filteredEntries.get(position - entriesStartRow);
        String body = buildEntryBody(entry);

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(buildEntryHeader(entry));
        builder.setMessage(body);
        builder.setPositiveButton(getString(R.string.HelixGlobalDeletedOpenChat), (dialog, which) -> openEntryChat(entry));
        if (entry.isEdited && app.helixgram.HelixConfig.enableEditDiff.Bool()) {
            builder.setNeutralButton(getString(R.string.HelixEditDiffTitle), (dialog, which) -> showEditDiffForEntry(ctx, entry));
        } else if (!TextUtils.isEmpty(entry.text)) {
            builder.setNeutralButton(getString(R.string.HelixGlobalDeletedCopyText), (dialog, which) -> {
                AndroidUtilities.addToClipboard(entry.text);
                BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
            });
        }
        builder.setNegativeButton(getString(R.string.Close), null);
        showDialog(builder.create());
    }

    private void showEditDiffForEntry(Context ctx, FeedEntry entry) {
        final long clientUserId = UserConfig.getInstance(currentAccount).getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            String newerText = null;
            try {
                AyuDatabase db = AyuData.getDatabase();
                if (db != null) {
                    SupportSQLiteDatabase readable = db.getOpenHelper().getReadableDatabase();
                    String sql = "SELECT text FROM editedmessage WHERE userId = ? AND dialogId = ? AND messageId = ? AND entityCreateDate > ? ORDER BY entityCreateDate ASC LIMIT 1";
                    try (Cursor c = readable.query(sql, new Object[]{clientUserId, entry.dialogId, entry.messageId, entry.entityCreateDate})) {
                        if (c.moveToFirst() && !c.isNull(0)) {
                            newerText = c.getString(0);
                        }
                    }
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }
            if (newerText == null) {
                org.telegram.messenger.MessageObject live = getMessagesController().dialogMessagesByIds.get(entry.messageId);
                if (live != null && live.getDialogId() == entry.dialogId && live.messageOwner != null && live.messageOwner.message != null) {
                    newerText = live.messageOwner.message;
                }
            }
            final String finalNew = newerText != null ? newerText : "";
            final String finalOld = entry.text != null ? entry.text : "";
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished) {
                    return;
                }
                app.helixgram.qol.WordDiffFormatter.showDiffDialog(
                        ctx,
                        buildEntryHeader(entry),
                        finalOld,
                        finalNew.isEmpty() ? finalOld : finalNew,
                        resourcesProvider
                );
            });
        });
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private void loadHistoryAsync() {
        if (DuressPinManager.isDuressActive()) {
            loading = false;
            allEntries.clear();
            applyFilterAndRefresh();
            return;
        }
        loading = true;
        final long clientUserId = UserConfig.getInstance(currentAccount).getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            ArrayList<FeedEntry> loaded = new ArrayList<>();
            try {
                AyuDatabase db = AyuData.getDatabase();
                if (db != null) {
                    SupportSQLiteDatabase readable = db.getOpenHelper().getReadableDatabase();
                    String sql = "SELECT 0 AS isEdit, dialogId, fromId, messageId, date, entityCreateDate, text, mimeType "
                            + "FROM deletedmessage WHERE userId = ? "
                            + "UNION ALL "
                            + "SELECT 1 AS isEdit, dialogId, fromId, messageId, date, entityCreateDate, text, mimeType "
                            + "FROM editedmessage WHERE userId = ? "
                            + "ORDER BY entityCreateDate DESC, date DESC LIMIT " + QUERY_LIMIT;
                    try (Cursor cursor = readable.query(sql, new Object[]{clientUserId, clientUserId})) {
                        while (cursor.moveToNext()) {
                            boolean isEdited = cursor.getInt(0) != 0;
                            long dialogId = cursor.getLong(1);
                            long fromId = cursor.getLong(2);
                            int messageId = cursor.getInt(3);
                            int date = cursor.getInt(4);
                            int entityCreateDate = cursor.getInt(5);
                            String text = cursor.isNull(6) ? "" : cursor.getString(6);
                            String mimeType = cursor.isNull(7) ? "" : cursor.getString(7);
                            loaded.add(new FeedEntry(isEdited, dialogId, fromId, messageId, date, entityCreateDate, text, mimeType));
                        }
                    }
                }
            } catch (Throwable t) {
                FileLog.e(t);
            }

            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished) {
                    return;
                }
                loading = false;
                allEntries.clear();
                for (FeedEntry entry : loaded) {
                    entry.chatTitle = resolveDialogTitle(entry.dialogId);
                    entry.senderName = resolveSenderName(entry.fromId);
                    allEntries.add(entry);
                }
                applyFilterAndRefresh();
            });
        });
    }

    private void cycleFilterMode() {
        filterMode = (filterMode + 1) % 3;
        if (filterItem != null) {
            filterItem.setText(getFilterLabel());
        }
        applyFilterAndRefresh();
    }

    private String getFilterLabel() {
        if (filterMode == FILTER_DELETED) {
            return getString(R.string.HelixGlobalDeletedTabDeleted);
        }
        if (filterMode == FILTER_EDITED) {
            return getString(R.string.HelixGlobalDeletedTabEdited);
        }
        return getString(R.string.HelixGlobalDeletedTabAll);
    }

    @SuppressLint("NotifyDataSetChanged")
    private void applyFilterAndRefresh() {
        filteredEntries.clear();
        String needle = searchQuery == null ? "" : searchQuery.trim().toLowerCase(Locale.ROOT);
        for (FeedEntry entry : allEntries) {
            if (filterMode == FILTER_DELETED && entry.isEdited) {
                continue;
            }
            if (filterMode == FILTER_EDITED && !entry.isEdited) {
                continue;
            }
            if (!needle.isEmpty() && !matchesQuery(entry, needle)) {
                continue;
            }
            filteredEntries.add(entry);
        }
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private boolean matchesQuery(FeedEntry entry, String needle) {
        if (entry.chatTitle != null && entry.chatTitle.toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        if (entry.senderName != null && entry.senderName.toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        return entry.text != null && entry.text.toLowerCase(Locale.ROOT).contains(needle);
    }

    private void openEntryChat(FeedEntry entry) {
        Bundle args = new Bundle();
        long dialogId = entry.dialogId;
        if (DialogObject.isEncryptedDialog(dialogId)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        } else if (dialogId > 0) {
            args.putLong("user_id", dialogId);
        } else {
            args.putLong("chat_id", -dialogId);
        }
        if (entry.isEdited && entry.messageId > 0) {
            args.putInt("message_id", entry.messageId);
        }
        presentFragment(new ChatActivity(args));
    }

    private String buildEntryHeader(FeedEntry entry) {
        String tag = getString(entry.isEdited ? R.string.HelixGlobalDeletedTagEdited : R.string.HelixGlobalDeletedTagDeleted);
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(tag).append("] ");
        sb.append(!TextUtils.isEmpty(entry.chatTitle) ? entry.chatTitle : String.valueOf(entry.dialogId));
        if (!TextUtils.isEmpty(entry.senderName) && !TextUtils.equals(entry.senderName, entry.chatTitle)) {
            sb.append(" • ").append(entry.senderName);
        }
        int timestamp = entry.entityCreateDate > 0 ? entry.entityCreateDate : entry.date;
        if (timestamp > 0) {
            String formattedDate = LocaleController.formatDate(timestamp)
                    + " " + LocaleController.getInstance().getFormatterDay().format(timestamp * 1000L);
            sb.append(" • ").append(formattedDate);
        }
        return sb.toString();
    }

    private String buildEntryBody(FeedEntry entry) {
        if (!TextUtils.isEmpty(entry.text)) {
            return entry.text;
        }
        if (!TextUtils.isEmpty(entry.mimeType)) {
            return "[media: " + entry.mimeType + "]";
        }
        return "[media]";
    }

    private String resolveDialogTitle(long dialogId) {
        MessagesController mc = getMessagesController();
        if (DialogObject.isEncryptedDialog(dialogId)) {
            TLRPC.EncryptedChat encryptedChat = mc.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            if (encryptedChat != null) {
                TLRPC.User user = mc.getUser(encryptedChat.user_id);
                if (user != null) {
                    return UserObject.getUserName(user);
                }
            }
            return "Secret #" + DialogObject.getEncryptedChatId(dialogId);
        }
        if (dialogId > 0) {
            TLRPC.User user = mc.getUser(dialogId);
            if (user != null) {
                String name = UserObject.getUserName(user);
                if (!TextUtils.isEmpty(name)) {
                    return name;
                }
            }
            return "User " + dialogId;
        }
        TLRPC.Chat chat = mc.getChat(-dialogId);
        if (chat != null && !TextUtils.isEmpty(chat.title)) {
            return chat.title;
        }
        return "Chat " + dialogId;
    }

    private String resolveSenderName(long fromId) {
        if (fromId == 0) {
            return "";
        }
        MessagesController mc = getMessagesController();
        if (fromId > 0) {
            TLRPC.User user = mc.getUser(fromId);
            if (user != null) {
                String name = UserObject.getUserName(user);
                if (!TextUtils.isEmpty(name)) {
                    return name;
                }
            }
            return "ID " + fromId;
        }
        TLRPC.Chat chat = mc.getChat(-fromId);
        if (chat != null && !TextUtils.isEmpty(chat.title)) {
            return chat.title;
        }
        return "ID " + fromId;
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            int type = holder.getItemViewType();
            if (type == TYPE_DETAIL_SETTINGS && position >= entriesStartRow && position < entriesEndRow) {
                TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                FeedEntry entry = filteredEntries.get(position - entriesStartRow);
                boolean divider = position < entriesEndRow - 1;
                cell.setTextAndValue(buildEntryHeader(entry), buildEntryBody(entry), divider);
            } else if (type == TYPE_INFO_PRIVACY && position == emptyRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText(getString(R.string.HelixGlobalDeletedEmpty));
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
            if (position >= entriesStartRow && position < entriesEndRow) {
                return TYPE_DETAIL_SETTINGS;
            }
            return TYPE_SHADOW;
        }
    }
}
