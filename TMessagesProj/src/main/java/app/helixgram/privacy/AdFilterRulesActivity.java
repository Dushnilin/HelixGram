package app.helixgram.privacy;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import app.helixgram.HelixConfig;
import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.ui.cells.HeaderCell;

public class AdFilterRulesActivity extends BaseNekoSettingsActivity {

    private final List<ChannelAdFilter.FilterRule> rules = new ArrayList<>();

    private int generalHeaderRow = -1;
    private int enabledRow = -1;
    private int modeRow = -1;
    private int generalDividerRow = -1;

    private int rulesHeaderRow = -1;
    private int addRuleRow = -1;
    private int emptyRulesRow = -1;
    private int rulesStartRow = -1;
    private int rulesEndRow = -1;
    private int resetRow = -1;
    private int bottomDividerRow = -1;

    @Override
    protected void updateRows() {
        super.updateRows();
        HelixConfig.ensureLoaded();
        rules.clear();
        rules.addAll(ChannelAdFilter.getRules());

        generalHeaderRow = addRow();
        enabledRow = addRow();
        modeRow = addRow();
        generalDividerRow = addRow();

        rulesHeaderRow = addRow();
        addRuleRow = addRow();
        emptyRulesRow = -1;
        rulesStartRow = -1;
        rulesEndRow = -1;

        if (rules.isEmpty()) {
            emptyRulesRow = addRow();
        } else {
            rulesStartRow = rowCount;
            for (int i = 0; i < rules.size(); i++) {
                addRow();
            }
            rulesEndRow = rowCount;
        }
        resetRow = addRow();
        bottomDividerRow = addRow();
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.HelixChannelAdFilterRules);
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position == enabledRow) {
            boolean next = HelixConfig.channelAdFilterEnabled.toggleConfigBool();
            ChannelAdFilter.invalidateCache();
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(next);
            }
        } else if (position == modeRow) {
            showModePicker();
        } else if (position == addRuleRow) {
            showRuleDialog(null, -1);
        } else if (position >= rulesStartRow && position < rulesEndRow) {
            int idx = position - rulesStartRow;
            ChannelAdFilter.FilterRule rule = rules.get(idx);
            rule.enabled = !rule.enabled;
            ChannelAdFilter.saveRules(rules);
            if (view instanceof TextCheckCell) {
                ((TextCheckCell) view).setChecked(rule.enabled);
            }
        } else if (position == resetRow) {
            ChannelAdFilter.resetDefaults();
            refreshList();
        }
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        if (position < rulesStartRow || position >= rulesEndRow) {
            return false;
        }
        Context ctx = getParentActivity();
        if (ctx == null) {
            return false;
        }
        int idx = position - rulesStartRow;
        ChannelAdFilter.FilterRule rule = rules.get(idx);
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(rule.displayLabel());
        builder.setItems(new CharSequence[]{
                getString(R.string.Edit),
                getString(R.string.Delete)
        }, (d, which) -> {
            if (which == 0) {
                showRuleDialog(rule, idx);
            } else if (which == 1) {
                rules.remove(idx);
                ChannelAdFilter.saveRules(rules);
                refreshList();
            }
        });
        showDialog(builder.create());
        return true;
    }

    private void showModePicker() {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        final String[] options = new String[]{
                getString(R.string.HelixChannelAdFilterModeHide),
                getString(R.string.HelixChannelAdFilterModeCollapse)
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(getString(R.string.HelixChannelAdFilterMode));
        builder.setItems(options, (d, which) -> {
            HelixConfig.channelAdFilterMode.setConfigInt(which);
            ChannelAdFilter.invalidateCache();
            if (listAdapter != null && modeRow >= 0) {
                listAdapter.notifyItemChanged(modeRow);
            }
        });
        showDialog(builder.create());
    }

    private void showRuleDialog(ChannelAdFilter.FilterRule existing, int index) {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        boolean isEdit = existing != null && index >= 0;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(8), AndroidUtilities.dp(24), AndroidUtilities.dp(4));

        EditText patternInput = new EditText(ctx);
        patternInput.setSingleLine(true);
        patternInput.setHint(getString(R.string.HelixChannelAdFilterPatternHint));
        patternInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        patternInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        if (isEdit) {
            patternInput.setText(existing.pattern);
        }
        container.addView(patternInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        EditText noteInput = new EditText(ctx);
        noteInput.setSingleLine(true);
        noteInput.setHint(getString(R.string.HelixChannelAdFilterNoteHint));
        noteInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        noteInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        if (isEdit) {
            noteInput.setText(existing.note);
        }
        container.addView(noteInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

        CheckBoxCell regexCheck = new CheckBoxCell(ctx, CheckBoxCell.TYPE_CHECK_BOX_ROUND, 0, resourcesProvider);
        regexCheck.setText(getString(R.string.HelixChannelAdFilterIsRegex), "", isEdit && existing.isRegex, false);
        regexCheck.setOnClickListener(v -> regexCheck.setChecked(!regexCheck.isChecked(), true));
        container.addView(regexCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 4, 0, 0));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(isEdit ? getString(R.string.Edit) : getString(R.string.HelixChannelAdFilterAddRule));
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            String pattern = patternInput.getText() != null ? patternInput.getText().toString().trim() : "";
            String note = noteInput.getText() != null ? noteInput.getText().toString().trim() : "";
            boolean isRegex = regexCheck.isChecked();
            long senderId = isEdit ? existing.senderId : 0L;

            if (TextUtils.isEmpty(pattern) && senderId == 0L) {
                return;
            }
            if (isRegex && !TextUtils.isEmpty(pattern)) {
                try {
                    Pattern.compile(pattern);
                } catch (PatternSyntaxException e) {
                    Toast.makeText(ctx, e.getDescription() != null ? e.getDescription() : "Invalid regex", Toast.LENGTH_SHORT).show();
                    return;
                }
            }

            if (isEdit) {
                existing.pattern = pattern;
                existing.note = note;
                existing.isRegex = isRegex;
            } else {
                rules.add(new ChannelAdFilter.FilterRule(null, pattern, isRegex, true, note, 0L));
            }
            ChannelAdFilter.saveRules(rules);
            refreshList();
        });
        if (isEdit) {
            builder.setNeutralButton(getString(R.string.Delete), (dialog, which) -> {
                rules.remove(index);
                ChannelAdFilter.saveRules(rules);
                refreshList();
            });
        }
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    @SuppressLint("NotifyDataSetChanged")
    private void refreshList() {
        updateRows();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    private class ListAdapter extends BaseListAdapter {

        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            int type = holder.getItemViewType();
            if (type == TYPE_HEADER) {
                HeaderCell cell = (HeaderCell) holder.itemView;
                if (position == generalHeaderRow) {
                    cell.setText(getString(R.string.HelixChannelAdFilter));
                } else if (position == rulesHeaderRow) {
                    cell.setText(getString(R.string.HelixChannelAdFilterRules));
                }
            } else if (type == TYPE_CHECK) {
                TextCheckCell cell = (TextCheckCell) holder.itemView;
                if (position == enabledRow) {
                    cell.setTextAndValueAndCheck(
                            getString(R.string.HelixChannelAdFilter),
                            getString(R.string.HelixChannelAdFilterDesc),
                            HelixConfig.channelAdFilterEnabled.Bool(),
                            true,
                            true
                    );
                } else if (position >= rulesStartRow && position < rulesEndRow) {
                    ChannelAdFilter.FilterRule rule = rules.get(position - rulesStartRow);
                    String title = !TextUtils.isEmpty(rule.pattern)
                            ? rule.pattern
                            : ("ID " + rule.senderId);
                    String subtitle = buildRuleSubtitle(rule);
                    boolean divider = position < rulesEndRow - 1 || resetRow >= 0;
                    if (!TextUtils.isEmpty(subtitle)) {
                        cell.setTextAndValueAndCheck(title, subtitle, rule.enabled, true, divider);
                    } else {
                        cell.setTextAndCheck(title, rule.enabled, divider);
                    }
                }
            } else if (type == TYPE_SETTINGS) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                if (position == modeRow) {
                    cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
                    String modeLabel = HelixConfig.channelAdFilterMode.Int() == 0
                            ? getString(R.string.HelixChannelAdFilterModeHide)
                            : getString(R.string.HelixChannelAdFilterModeCollapse);
                    cell.setTextAndValue(getString(R.string.HelixChannelAdFilterMode), modeLabel, false);
                } else if (position == addRuleRow) {
                    cell.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4, resourcesProvider));
                    cell.setText(getString(R.string.HelixChannelAdFilterAddRule), true);
                } else if (position == resetRow) {
                    cell.setTextColor(Theme.getColor(Theme.key_text_RedRegular, resourcesProvider));
                    cell.setText(getString(R.string.HelixChannelAdFilterReset), false);
                }
            } else if (type == TYPE_INFO_PRIVACY && position == emptyRulesRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText(getString(R.string.HelixChannelAdFilterEmpty));
            }
        }

        private String buildRuleSubtitle(ChannelAdFilter.FilterRule rule) {
            StringBuilder sb = new StringBuilder();
            if (!TextUtils.isEmpty(rule.note)) {
                sb.append(rule.note.trim());
            }
            if (rule.isRegex) {
                if (sb.length() > 0) {
                    sb.append(" • ");
                }
                sb.append("Regex");
            }
            if (rule.senderId != 0L && !TextUtils.isEmpty(rule.pattern)) {
                if (sb.length() > 0) {
                    sb.append(" • ");
                }
                sb.append("ID ").append(rule.senderId);
            }
            return sb.toString();
        }

        @Override
        public int getItemViewType(int position) {
            if (position == generalHeaderRow || position == rulesHeaderRow) {
                return TYPE_HEADER;
            }
            if (position == generalDividerRow || position == bottomDividerRow) {
                return TYPE_SHADOW;
            }
            if (position == emptyRulesRow) {
                return TYPE_INFO_PRIVACY;
            }
            if (position == modeRow || position == addRuleRow || position == resetRow) {
                return TYPE_SETTINGS;
            }
            return TYPE_CHECK;
        }
    }
}
