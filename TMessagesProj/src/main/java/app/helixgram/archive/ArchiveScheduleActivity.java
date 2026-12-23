package app.helixgram.archive;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;

import java.util.ArrayList;
import java.util.List;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public class ArchiveScheduleActivity extends BaseNekoSettingsActivity {

    private final List<ArchiveScheduleStore.ScheduleEntry> entries = new ArrayList<>();

    private int emptyRow = -1;
    private int entriesStartRow = -1;
    private int entriesEndRow = -1;
    private int footerShadowRow = -1;

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.HelixArchiveSchedule);
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        emptyRow = -1;
        entriesStartRow = -1;
        entriesEndRow = -1;
        footerShadowRow = -1;

        entries.clear();
        entries.addAll(ArchiveScheduleStore.getEntries());

        if (entries.isEmpty()) {
            emptyRow = addRow();
        } else {
            entriesStartRow = rowCount;
            for (int i = 0; i < entries.size(); i++) {
                addRow();
            }
            entriesEndRow = rowCount;
            footerShadowRow = addRow();
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    public void onResume() {
        updateRows();
        super.onResume();
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position < entriesStartRow || position >= entriesEndRow) {
            return;
        }
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        ArchiveScheduleStore.ScheduleEntry entry = entries.get(position - entriesStartRow);
        String intervalAction = entry.intervalDays == 1
                ? getString(R.string.HelixArchiveScheduleWeekly)
                : getString(R.string.HelixArchiveScheduleDaily);
        String toggleAction = entry.enabled ? getString(R.string.Disable) : getString(R.string.Enable);
        String runNowAction = getString(R.string.HelixArchiveScheduleRunNow);
        String deleteAction = getString(R.string.Delete);

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(resolveTitle(entry));
        builder.setItems(new CharSequence[]{intervalAction, toggleAction, runNowAction, deleteAction}, (dialog, which) -> {
            if (which == 0) {
                entry.intervalDays = entry.intervalDays == 1 ? 7 : 1;
                ArchiveScheduleStore.upsert(entry);
                ArchiveScheduleJobService.syncSchedule(ctx);
            } else if (which == 1) {
                entry.enabled = !entry.enabled;
                ArchiveScheduleStore.upsert(entry);
                ArchiveScheduleJobService.syncSchedule(ctx);
            } else if (which == 2) {
                ArchiveScheduleJobService.runEntryNow(ctx, entry);
                Toast.makeText(ctx, getString(R.string.HelixArchiveStarted), Toast.LENGTH_SHORT).show();
            } else if (which == 3) {
                ArchiveScheduleStore.remove(entry.dialogId, entry.topicId);
                ArchiveScheduleJobService.syncSchedule(ctx);
            }
            updateRows();
            if (listAdapter != null) {
                listAdapter.notifyDataSetChanged();
            }
        });
        showDialog(builder.create());
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private String resolveTitle(ArchiveScheduleStore.ScheduleEntry entry) {
        if (!TextUtils.isEmpty(entry.title)) {
            return entry.topicId != 0 ? (entry.title + " (#" + entry.topicId + ")") : entry.title;
        }
        MessagesController mc = MessagesController.getInstance(entry.account);
        if (DialogObject.isEncryptedDialog(entry.dialogId)) {
            return "Secret #" + DialogObject.getEncryptedChatId(entry.dialogId);
        }
        if (entry.dialogId > 0) {
            TLRPC.User user = mc.getUser(entry.dialogId);
            if (user != null) {
                String name = UserObject.getUserName(user);
                if (!TextUtils.isEmpty(name)) {
                    return name;
                }
            }
            return "User " + entry.dialogId;
        }
        TLRPC.Chat chat = mc.getChat(-entry.dialogId);
        if (chat != null && !TextUtils.isEmpty(chat.title)) {
            return chat.title;
        }
        return "Chat " + entry.dialogId;
    }

    private String buildSubtitle(ArchiveScheduleStore.ScheduleEntry entry) {
        String intervalLabel = entry.intervalDays == 1
                ? getString(R.string.HelixArchiveScheduleDaily)
                : (entry.intervalDays == 7
                ? getString(R.string.HelixArchiveScheduleWeekly)
                : (entry.intervalDays + "d"));
        String stateLabel = entry.enabled ? getString(R.string.Enable) : getString(R.string.Disable);
        String lastRunLabel = entry.lastRunMs > 0L
                ? LocaleController.formatDateTime(entry.lastRunMs / 1000L, true)
                : "—";
        StringBuilder sb = new StringBuilder();
        sb.append(intervalLabel).append(" • ").append(stateLabel);
        if (entry.incremental) {
            sb.append(" • Δ");
        }
        sb.append(" • ").append(lastRunLabel);
        return sb.toString();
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
                ArchiveScheduleStore.ScheduleEntry entry = entries.get(position - entriesStartRow);
                boolean divider = position < entriesEndRow - 1;
                cell.setTextAndValue(resolveTitle(entry), buildSubtitle(entry), divider);
            } else if (type == TYPE_INFO_PRIVACY && position == emptyRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText(getString(R.string.HelixArchiveScheduleEmpty));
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
            if (position == footerShadowRow) {
                return TYPE_SHADOW;
            }
            return TYPE_SHADOW;
        }
    }
}
