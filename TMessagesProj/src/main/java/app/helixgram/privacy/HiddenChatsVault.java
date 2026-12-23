package app.helixgram.privacy;

import android.content.Context;
import android.text.TextUtils;
import android.widget.Toast;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;

import app.helixgram.HelixConfig;

public final class HiddenChatsVault {

    private HiddenChatsVault() {
    }

    public static boolean isVaultConfigured() {
        HelixConfig.ensureLoaded();
        String pin = HelixConfig.hiddenVaultPin.String();
        return pin != null && !pin.trim().isEmpty();
    }

    public static boolean isDialogHiddenInList(long dialogId) {
        return isVaultConfigured() && HelixConfig.isDialogHidden(dialogId);
    }

    public static boolean matchesVaultPin(CharSequence query) {
        if (DuressPinManager.isDuressActive()) {
            return false;
        }
        if (!isVaultConfigured() || query == null) {
            return false;
        }
        String pin = HelixConfig.hiddenVaultPin.String();
        return pin != null && TextUtils.equals(pin.trim(), query.toString().trim());
    }

    public static boolean hideDialog(Context ctx, long dialogId) {
        if (!isVaultConfigured()) {
            if (ctx != null) {
                Toast.makeText(ctx, LocaleController.getString(R.string.HelixVaultSetPinFirst), Toast.LENGTH_SHORT).show();
            }
            return false;
        }
        HelixConfig.setDialogHidden(dialogId, true);
        notifyDialogsReload();
        if (ctx != null) {
            Toast.makeText(ctx, LocaleController.getString(R.string.HelixVaultChatHidden), Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    public static void unhideDialog(Context ctx, long dialogId) {
        HelixConfig.setDialogHidden(dialogId, false);
        notifyDialogsReload();
        if (ctx != null) {
            Toast.makeText(ctx, LocaleController.getString(R.string.HelixVaultChatUnhidden), Toast.LENGTH_SHORT).show();
        }
    }

    public static void openVault(BaseFragment parent) {
        if (parent != null) {
            parent.presentFragment(new HiddenChatsVaultActivity());
        }
    }

    private static void notifyDialogsReload() {
        NotificationCenter.getInstance(UserConfig.selectedAccount)
                .postNotificationName(NotificationCenter.dialogsNeedReload);
    }
}
