package app.helixgram.privacy;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.Locale;

import app.helixgram.HelixConfig;

public final class AntiMisclickGuard {

    private AntiMisclickGuard() {
    }

    public static void confirmCall(Context ctx, String peerName, boolean isVideo, Theme.ResourcesProvider rp, Runnable onConfirm) {
        HelixConfig.ensureLoaded();
        if (!HelixConfig.guardConfirmCalls.Bool() || ctx == null) {
            if (onConfirm != null) {
                onConfirm.run();
            }
            return;
        }
        String callType = (isVideo ? getString(R.string.AttachVideo) : getString(R.string.Voice)).toLowerCase(Locale.getDefault());
        String targetName = !TextUtils.isEmpty(peerName) ? peerName : "";

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(getString(R.string.HelixGuardCalls));
        builder.setMessage(LocaleController.formatString(R.string.HelixGuardCallsPrompt, callType, targetName));
        builder.setPositiveButton(getString(R.string.Call), (dialog, which) -> {
            if (onConfirm != null) {
                onConfirm.run();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.create().show();
    }

    public static void confirmMarkAllRead(Context ctx, Theme.ResourcesProvider rp, Runnable onConfirm) {
        HelixConfig.ensureLoaded();
        if (!HelixConfig.guardConfirmMarkAllRead.Bool() || ctx == null) {
            if (onConfirm != null) {
                onConfirm.run();
            }
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(getString(R.string.HelixGuardMarkAllRead));
        builder.setMessage(getString(R.string.HelixGuardMarkAllReadPrompt));
        builder.setPositiveButton(getString(R.string.Confirm), (dialog, which) -> {
            if (onConfirm != null) {
                onConfirm.run();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.create().show();
    }

    public static void confirmLeavePrivateGroup(Context ctx, TLRPC.Chat chat, Theme.ResourcesProvider rp, Runnable onConfirm) {
        HelixConfig.ensureLoaded();
        if (!HelixConfig.guardConfirmLeaveGroup.Bool() || ctx == null || chat == null || ChatObject.isPublic(chat)) {
            if (onConfirm != null) {
                onConfirm.run();
            }
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(getString(R.string.HelixGuardLeaveGroup));
        builder.setMessage(getString(R.string.HelixGuardLeaveGroupPrompt));
        builder.setPositiveButton(getString(R.string.LeaveMegaMenu), (dialog, which) -> {
            if (onConfirm != null) {
                onConfirm.run();
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        builder.create().show();
    }

    public static boolean shouldInterceptShortVoice(long durationMs) {
        HelixConfig.ensureLoaded();
        int thresholdMs = HelixConfig.guardShortVoiceMs.Int();
        return thresholdMs > 0 && durationMs > 0 && durationMs < thresholdMs;
    }
}
