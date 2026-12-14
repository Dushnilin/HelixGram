package app.helixgram.freedom;

import android.app.Activity;
import android.view.Window;
import android.view.WindowManager;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.TLRPC;

import app.helixgram.HelixConfig;

public final class HelixFreedom {
    private HelixFreedom() {
    }

    public static boolean isAllowSaveRestricted() {
        HelixConfig.ensureLoaded();
        return HelixConfig.allowSaveRestricted.Bool();
    }

    public static boolean isSmartForwardEnabled() {
        HelixConfig.ensureLoaded();
        return HelixConfig.smartReuploadForward.Bool();
    }

    public static boolean isSmartForwardIncludeSource() {
        HelixConfig.ensureLoaded();
        return HelixConfig.smartForwardIncludeSource.Bool();
    }

    public static boolean isAllowScreenshotsEverywhere() {
        HelixConfig.ensureLoaded();
        return HelixConfig.allowScreenshotsEverywhere.Bool();
    }

    public static boolean isBlockScreenshotNotifications() {
        HelixConfig.ensureLoaded();
        return HelixConfig.blockScreenshotNotifications.Bool();
    }

    public static boolean isAllowSaveTtlMedia() {
        HelixConfig.ensureLoaded();
        return HelixConfig.allowSaveTtlMedia.Bool();
    }

    public static void clearFlagSecureIfAllowed(Window window) {
        if (window != null && isAllowScreenshotsEverywhere()) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    public static void clearFlagSecureIfAllowed(Activity activity) {
        if (activity != null) {
            clearFlagSecureIfAllowed(activity.getWindow());
        }
    }

    public static void applyFlagSecure(WindowManager.LayoutParams params, boolean secure) {
        if (params == null) {
            return;
        }
        if (secure && !isAllowScreenshotsEverywhere()) {
            params.flags |= WindowManager.LayoutParams.FLAG_SECURE;
        } else {
            params.flags &= ~WindowManager.LayoutParams.FLAG_SECURE;
        }
    }

    public static boolean isMessageRestrictedRaw(int account, MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return false;
        }
        if (messageObject.messageOwner.noforwards || messageObject.isAyuDeleted()) {
            return true;
        }
        long dialogId = messageObject.getDialogId();
        return MessagesController.getInstance(account).isPeerNoForwardsRaw(dialogId);
    }

    public static boolean isChatRestrictedRaw(int account, TLRPC.Chat chat) {
        return MessagesController.getInstance(account).isChatNoForwardsRaw(chat);
    }

    public static boolean isPeerRestrictedRaw(int account, long dialogId) {
        return MessagesController.getInstance(account).isPeerNoForwardsRaw(dialogId);
    }
}
