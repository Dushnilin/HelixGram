package app.helixgram.privacy;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Set;

import app.helixgram.HelixConfig;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public class HiddenChatsVaultActivity extends BaseNekoSettingsActivity {

    private static final int MENU_CHANGE_PIN = 1;

    private final ArrayList<Long> dialogIds = new ArrayList<>();
    private int emptyRow = -1;
    private int chatsStartRow = -1;
    private int chatsEndRow = -1;
    private int footerShadowRow = -1;

    @Override
    public ActionBar createActionBar(Context context) {
        ActionBar actionBar = super.createActionBar(context);
        ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_CHANGE_PIN, R.drawable.outline_header_lock_24);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_CHANGE_PIN) {
                    showVaultPinDialog();
                }
            }
        });
        return actionBar;
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.HelixVaultTitle);
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        emptyRow = -1;
        chatsStartRow = -1;
        chatsEndRow = -1;
        footerShadowRow = -1;
        dialogIds.clear();

        Set<Long> hidden = HelixConfig.getHiddenDialogIds();
        dialogIds.addAll(hidden);
        Collections.sort(dialogIds, Comparator.comparing(this::resolveDialogTitle, String.CASE_INSENSITIVE_ORDER));

        if (dialogIds.isEmpty()) {
            emptyRow = addRow();
        } else {
            chatsStartRow = rowCount;
            for (int i = 0; i < dialogIds.size(); i++) {
                addRow();
            }
            chatsEndRow = rowCount;
            footerShadowRow = addRow();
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
        if (position < chatsStartRow || position >= chatsEndRow) {
            return;
        }
        long dialogId = dialogIds.get(position - chatsStartRow);
        Bundle args = buildChatArgs(dialogId);
        presentFragment(new ChatActivity(args));
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        if (position < chatsStartRow || position >= chatsEndRow) {
            return false;
        }
        Context ctx = getParentActivity();
        if (ctx == null) {
            return false;
        }
        long dialogId = dialogIds.get(position - chatsStartRow);
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(resolveDialogTitle(dialogId));
        builder.setItems(new CharSequence[]{getString(R.string.HelixVaultUnhideChat)}, (d, which) -> {
            HiddenChatsVault.unhideDialog(ctx, dialogId);
            updateRows();
            if (listAdapter != null) {
                listAdapter.notifyDataSetChanged();
            }
        });
        showDialog(builder.create());
        return true;
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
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
            Toast.makeText(ctx, TextUtils.isEmpty(pin)
                    ? getString(R.string.HelixVaultPinCleared)
                    : getString(R.string.HelixVaultPinSaved), Toast.LENGTH_SHORT).show();
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private Bundle buildChatArgs(long dialogId) {
        Bundle args = new Bundle();
        if (DialogObject.isEncryptedDialog(dialogId)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        } else if (dialogId > 0) {
            args.putLong("user_id", dialogId);
        } else {
            args.putLong("chat_id", -dialogId);
        }
        return args;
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

    private String resolveDialogSubtitle(long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return "Secret chat • ID " + DialogObject.getEncryptedChatId(dialogId);
        }
        if (dialogId > 0) {
            return "User • ID " + dialogId;
        }
        TLRPC.Chat chat = getMessagesController().getChat(-dialogId);
        if (chat != null && chat.broadcast) {
            return "Channel • ID " + (-dialogId);
        }
        return "Group • ID " + (-dialogId);
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            int type = holder.getItemViewType();
            if (type == TYPE_DETAIL_SETTINGS && position >= chatsStartRow && position < chatsEndRow) {
                TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                long dialogId = dialogIds.get(position - chatsStartRow);
                boolean divider = position < chatsEndRow - 1;
                cell.setTextAndValue(resolveDialogTitle(dialogId), resolveDialogSubtitle(dialogId), divider);
            } else if (type == TYPE_INFO_PRIVACY && position == emptyRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText(getString(R.string.HelixVaultEmpty));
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
            if (position >= chatsStartRow && position < chatsEndRow) {
                return TYPE_DETAIL_SETTINGS;
            }
            if (position == footerShadowRow) {
                return TYPE_SHADOW;
            }
            return TYPE_SHADOW;
        }
    }
}
