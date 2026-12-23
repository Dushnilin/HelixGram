package app.helixgram.privacy;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Base64;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.sqlite.db.SupportSQLiteDatabase;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.AyuDatabase;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Components.LayoutHelper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

import app.helixgram.HelixConfig;

public final class DuressPinManager {

    private static final int SALT_LENGTH_BYTES = 16;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private static volatile boolean duressActive = false;

    private DuressPinManager() {
    }

    public static boolean isConfigured() {
        HelixConfig.ensureLoaded();
        return !TextUtils.isEmpty(HelixConfig.duressPinHash.String());
    }

    public static boolean isDuressActive() {
        return duressActive;
    }

    public static void setDuressPin(String rawPin) {
        HelixConfig.ensureLoaded();
        if (TextUtils.isEmpty(rawPin)) {
            HelixConfig.duressPinHash.setConfigString("");
            HelixConfig.duressPinSalt.setConfigString("");
            duressActive = false;
            return;
        }
        byte[] salt = new byte[SALT_LENGTH_BYTES];
        SECURE_RANDOM.nextBytes(salt);
        byte[] digest = computeHash(salt, rawPin);
        if (digest == null) {
            return;
        }
        HelixConfig.duressPinSalt.setConfigString(Base64.encodeToString(salt, Base64.NO_WRAP));
        HelixConfig.duressPinHash.setConfigString(Base64.encodeToString(digest, Base64.NO_WRAP));
    }

    public static boolean matchesDuressPin(String rawPin) {
        if (!isConfigured() || TextUtils.isEmpty(rawPin)) {
            return false;
        }
        String saltB64 = HelixConfig.duressPinSalt.String();
        String hashB64 = HelixConfig.duressPinHash.String();
        if (TextUtils.isEmpty(saltB64) || TextUtils.isEmpty(hashB64)) {
            return false;
        }
        try {
            byte[] salt = Base64.decode(saltB64, Base64.DEFAULT);
            byte[] expected = Base64.decode(hashB64, Base64.DEFAULT);
            byte[] actual = computeHash(salt, rawPin);
            return actual != null && MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException e) {
            FileLog.e(e);
            return false;
        }
    }

    public static void activateDuressMode() {
        HelixConfig.ensureLoaded();
        duressActive = true;
        postDialogsNeedReloadAllAccounts();

        if (HelixConfig.duressClearHistory.Bool()) {
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    AyuDatabase db = AyuData.getDatabase();
                    if (db == null) {
                        return;
                    }
                    SupportSQLiteDatabase writable = db.getOpenHelper().getWritableDatabase();
                    writable.beginTransaction();
                    try {
                        writable.execSQL("DELETE FROM deletedmessage");
                        writable.execSQL("DELETE FROM editedmessage");
                        writable.setTransactionSuccessful();
                    } finally {
                        writable.endTransaction();
                    }
                } catch (Throwable t) {
                    FileLog.e(t);
                }
            });
        }
    }

    public static void deactivateDuressMode() {
        duressActive = false;
        postDialogsNeedReloadAllAccounts();
    }

    public static Set<Integer> getHiddenFolderIds() {
        HelixConfig.ensureLoaded();
        Set<Integer> result = new HashSet<>();
        String raw = HelixConfig.duressHiddenFolders.String();
        if (TextUtils.isEmpty(raw)) {
            return result;
        }
        String[] parts = raw.split(",");
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                try {
                    result.add(Integer.parseInt(trimmed));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return result;
    }

    public static void setHiddenFolderIds(Set<Integer> ids) {
        HelixConfig.ensureLoaded();
        if (ids == null || ids.isEmpty()) {
            HelixConfig.duressHiddenFolders.setConfigString("");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (Integer id : ids) {
            if (id == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        HelixConfig.duressHiddenFolders.setConfigString(sb.toString());
    }

    public static boolean isFolderHiddenInDuress(int folderId) {
        return duressActive && getHiddenFolderIds().contains(folderId);
    }

    public static void showConfigDialog(Context ctx, Theme.ResourcesProvider rp, Runnable onChanged) {
        if (ctx == null) {
            return;
        }
        HelixConfig.ensureLoaded();

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(8), AndroidUtilities.dp(24), AndroidUtilities.dp(4));

        EditText pinInput = new EditText(ctx);
        pinInput.setSingleLine(true);
        pinInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pinInput.setHint(getString(R.string.HelixDuressPinHint));
        pinInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        pinInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, rp));
        container.addView(pinInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        CheckBoxCell clearHistoryCheck = new CheckBoxCell(ctx, CheckBoxCell.TYPE_CHECK_BOX_ROUND, 0, rp);
        clearHistoryCheck.setText(getString(R.string.HelixDuressClearHistory), "", HelixConfig.duressClearHistory.Bool(), false);
        clearHistoryCheck.setOnClickListener(v -> clearHistoryCheck.setChecked(!clearHistoryCheck.isChecked(), true));
        container.addView(clearHistoryCheck, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 0, 8, 0, 0));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(getString(R.string.HelixDuressPin));
        builder.setMessage(getString(R.string.HelixDuressPinDesc));
        builder.setView(container);
        builder.setPositiveButton(getString(R.string.Save), (dialog, which) -> {
            HelixConfig.duressClearHistory.setConfigBool(clearHistoryCheck.isChecked());
            String pin = pinInput.getText() != null ? pinInput.getText().toString().trim() : "";
            setDuressPin(pin);
            Toast.makeText(
                    ctx,
                    TextUtils.isEmpty(pin) ? getString(R.string.HelixDuressPinCleared) : getString(R.string.HelixDuressPinSaved),
                    Toast.LENGTH_SHORT
            ).show();
            if (onChanged != null) {
                onChanged.run();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.create().show();
    }

    private static byte[] computeHash(byte[] salt, String rawPin) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            md.update(rawPin.getBytes(StandardCharsets.UTF_8));
            return md.digest();
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private static void postDialogsNeedReloadAllAccounts() {
        AndroidUtilities.runOnUIThread(() -> {
            for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
                if (UserConfig.getInstance(i).isClientActivated()) {
                    NotificationCenter.getInstance(i).postNotificationName(NotificationCenter.dialogsNeedReload);
                }
            }
        });
    }
}
