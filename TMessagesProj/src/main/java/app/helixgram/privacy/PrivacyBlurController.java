package app.helixgram.privacy;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.Components.LayoutHelper;

import app.helixgram.HelixConfig;

public final class PrivacyBlurController {

    private static final String RECENTS_SHIELD_TAG = "helix_recents_shield";
    private static final int SHIELD_BG_COLOR = 0xFF101318;
    private static final int SHIELD_FG_COLOR = 0xFFE6E9EF;

    private static final Object INIT_LOCK = new Object();
    private static volatile boolean initialized = false;
    private static volatile boolean metroBlurActive = false;

    private PrivacyBlurController() {
    }

    public static boolean isMetroBlurActive() {
        ensureInitialized();
        return metroBlurActive;
    }

    public static boolean toggleMetroBlur(Context ctx) {
        ensureInitialized();
        boolean next = !metroBlurActive;
        metroBlurActive = next;

        AndroidUtilities.runOnUIThread(() -> {
            for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
                if (UserConfig.getInstance(i).isClientActivated()) {
                    NotificationCenter.getInstance(i).postNotificationName(NotificationCenter.dialogsNeedReload);
                }
            }
            if (ctx != null) {
                Toast.makeText(
                        ctx,
                        next ? getString(R.string.HelixPrivacyBlurMetroOn) : getString(R.string.HelixPrivacyBlurMetroOff),
                        Toast.LENGTH_SHORT
                ).show();
            }
        });
        return next;
    }

    public static String maskText(CharSequence src) {
        if (src == null) {
            return "";
        }
        int len = src.length();
        if (len == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char c = src.charAt(i);
            if (Character.isHighSurrogate(c) && i + 1 < len) {
                char low = src.charAt(i + 1);
                if (Character.isLowSurrogate(low)) {
                    int cp = Character.toCodePoint(c, low);
                    if (Character.isLetterOrDigit(cp)) {
                        sb.append('\u2022');
                    } else {
                        sb.append(c).append(low);
                    }
                    i++;
                    continue;
                }
            }
            sb.append(Character.isLetterOrDigit(c) ? '\u2022' : c);
        }
        return sb.toString();
    }

    public static void onActivityPause(Activity activity) {
        HelixConfig.ensureLoaded();
        if (activity == null || !HelixConfig.privacyBlurRecentApps.Bool()) {
            return;
        }
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null || content.findViewWithTag(RECENTS_SHIELD_TAG) != null) {
            return;
        }

        FrameLayout shield = new FrameLayout(activity);
        shield.setTag(RECENTS_SHIELD_TAG);
        shield.setBackgroundColor(SHIELD_BG_COLOR);
        shield.setClickable(true);
        shield.setFocusable(true);

        LinearLayout center = new LinearLayout(activity);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);

        ImageView lockIcon = new ImageView(activity);
        lockIcon.setImageResource(R.drawable.baseline_lock_48);
        lockIcon.setColorFilter(new PorterDuffColorFilter(SHIELD_FG_COLOR, PorterDuff.Mode.SRC_IN));
        center.addView(lockIcon, LayoutHelper.createLinear(56, 56, Gravity.CENTER_HORIZONTAL));

        TextView label = new TextView(activity);
        label.setText("HelixGram");
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        label.setTypeface(AndroidUtilities.bold());
        label.setGravity(Gravity.CENTER);
        center.addView(label, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 14, 0, 0));

        shield.addView(center, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        content.addView(shield, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    public static void onActivityResume(Activity activity) {
        if (activity == null) {
            return;
        }
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) {
            return;
        }
        View shield;
        while ((shield = content.findViewWithTag(RECENTS_SHIELD_TAG)) != null) {
            content.removeView(shield);
        }
    }

    private static void ensureInitialized() {
        if (initialized) {
            return;
        }
        synchronized (INIT_LOCK) {
            if (!initialized) {
                HelixConfig.ensureLoaded();
                metroBlurActive = HelixConfig.privacyBlurMetroDefault.Bool();
                initialized = true;
            }
        }
    }
}
