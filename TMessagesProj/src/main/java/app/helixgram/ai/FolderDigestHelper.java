package app.helixgram.ai;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class FolderDigestHelper {

    private static final int MAX_DIALOGS = 20;
    private static final int MAX_PER_DIALOG = 12;
    private static final int MAX_TOTAL_POSTS = 120;
    private static final int MAX_POST_CHARS = 600;
    private static final long WINDOW_SECONDS = 24L * 60L * 60L;
    private static final long REQUEST_TIMEOUT_SEC = 15L;

    private static final Pattern POST_REF_PATTERN = Pattern.compile("\\[#(\\d+)]");
    private static final Pattern BOLD_PATTERN = Pattern.compile("\\*\\*(.+?)\\*\\*");

    private FolderDigestHelper() {
    }

    public static void showFolderDigest(
            BaseFragment fragment,
            int account,
            String folderName,
            ArrayList<TLRPC.Dialog> dialogs
    ) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }
        Context context = fragment.getParentActivity();
        Theme.ResourcesProvider rp = fragment.getResourceProvider();

        if (!HelixAiClient.isConfigured()) {
            Toast.makeText(context, LocaleController.getString(R.string.HelixAiNotConfigured), Toast.LENGTH_LONG).show();
            return;
        }

        List<Long> targetDialogIds = collectUnreadDialogIds(dialogs);
        if (targetDialogIds.isEmpty()) {
            Toast.makeText(context, LocaleController.getString(R.string.HelixFolderDigestEmpty), Toast.LENGTH_SHORT).show();
            return;
        }

        String safeFolderName = !TextUtils.isEmpty(folderName) ? folderName : "Folder";
        AlertDialog progressDialog = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER, rp);
        progressDialog.setMessage(LocaleController.formatString(R.string.HelixFolderDigestLoading, safeFolderName));
        progressDialog.setCanCancel(true);

        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicInteger activeReqId = new AtomicInteger(0);
        progressDialog.setOnCancelListener(d -> {
            cancelled.set(true);
            int reqId = activeReqId.getAndSet(0);
            if (reqId != 0) {
                ConnectionsManager.getInstance(account).cancelRequest(reqId, true);
            }
        });
        fragment.showDialog(progressDialog);

        Utilities.globalQueue.postRunnable(() -> {
            try {
                HashMap<Integer, long[]> refMap = new HashMap<>();
                String feedText = fetchRecentPosts(account, targetDialogIds, refMap, cancelled, activeReqId);
                if (cancelled.get()) {
                    return;
                }
                if (TextUtils.isEmpty(feedText) || refMap.isEmpty()) {
                    AndroidUtilities.runOnUIThread(() -> {
                        dismissQuietly(progressDialog);
                        if (!cancelled.get() && fragment.getParentActivity() != null) {
                            Toast.makeText(fragment.getParentActivity(), LocaleController.getString(R.string.HelixFolderDigestEmpty), Toast.LENGTH_SHORT).show();
                        }
                    });
                    return;
                }

                String systemPrompt = "You are a concise news and chat digest assistant. "
                        + "Organize the unread posts below into a clear, structured digest grouped by topic. "
                        + "Write the digest in the same language as the posts (if mixed, match the primary language). "
                        + "Keep the exact inline reference tag [#N] (for example [#1], [#2]) for every item you mention so the user can tap it to open that message. "
                        + "Only cite tags that exist in the input and do not invent details.";
                String userPrompt = "Folder: " + safeFolderName + "\n\n" + feedText;

                HelixAiClient.completeAsync(systemPrompt, userPrompt, (result, error) -> {
                    dismissQuietly(progressDialog);
                    if (cancelled.get() || fragment.getParentActivity() == null) {
                        return;
                    }
                    if (!TextUtils.isEmpty(error)) {
                        Toast.makeText(fragment.getParentActivity(), error, Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (TextUtils.isEmpty(result)) {
                        Toast.makeText(fragment.getParentActivity(), LocaleController.getString(R.string.HelixFolderDigestEmpty), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showResultDialog(fragment, safeFolderName, result, refMap);
                });
            } catch (Throwable t) {
                FileLog.e("FolderDigestHelper error", t);
                AndroidUtilities.runOnUIThread(() -> {
                    dismissQuietly(progressDialog);
                    if (!cancelled.get() && fragment.getParentActivity() != null) {
                        String msg = !TextUtils.isEmpty(t.getMessage()) ? t.getMessage() : t.getClass().getSimpleName();
                        Toast.makeText(fragment.getParentActivity(), LocaleController.formatString(R.string.HelixAiRequestFailed, msg), Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private static List<Long> collectUnreadDialogIds(ArrayList<TLRPC.Dialog> dialogs) {
        List<Long> ids = new ArrayList<>();
        if (dialogs == null || dialogs.isEmpty()) {
            return ids;
        }
        for (int i = 0; i < dialogs.size() && ids.size() < MAX_DIALOGS; i++) {
            TLRPC.Dialog d = dialogs.get(i);
            if (d == null || d.isFolder) {
                continue;
            }
            if (d.unread_count <= 0 && !d.unread_mark) {
                continue;
            }
            long dialogId = d.id != 0 ? d.id : (d.peer != null ? DialogObject.getPeerDialogId(d.peer) : 0L);
            if (dialogId != 0L && !ids.contains(dialogId)) {
                ids.add(dialogId);
            }
        }
        return ids;
    }

    private static String fetchRecentPosts(
            int account,
            List<Long> dialogIds,
            HashMap<Integer, long[]> refMap,
            AtomicBoolean cancelled,
            AtomicInteger activeReqId
    ) {
        MessagesController mc = MessagesController.getInstance(account);
        ConnectionsManager cm = ConnectionsManager.getInstance(account);
        long cutoffSec = (System.currentTimeMillis() / 1000L) - WINDOW_SECONDS;

        StringBuilder sb = new StringBuilder();
        int postIndex = 0;

        for (Long dialogId : dialogIds) {
            if (cancelled.get() || postIndex >= MAX_TOTAL_POSTS) {
                break;
            }
            TLRPC.InputPeer inputPeer = mc.getInputPeer(dialogId);
            if (inputPeer == null || inputPeer instanceof TLRPC.TL_inputPeerEmpty) {
                continue;
            }

            TLRPC.TL_messages_getHistory req = new TLRPC.TL_messages_getHistory();
            req.peer = inputPeer;
            req.limit = Math.min(MAX_PER_DIALOG, MAX_TOTAL_POSTS - postIndex);
            req.offset_id = 0;
            req.offset_date = 0;
            req.add_offset = 0;
            req.max_id = 0;
            req.min_id = 0;
            req.hash = 0;

            CountDownLatch latch = new CountDownLatch(1);
            TLRPC.messages_Messages[] holder = new TLRPC.messages_Messages[1];
            int reqId = cm.sendRequest(req, (response, error) -> {
                if (response instanceof TLRPC.messages_Messages) {
                    holder[0] = (TLRPC.messages_Messages) response;
                }
                latch.countDown();
            });
            activeReqId.set(reqId);
            try {
                latch.await(REQUEST_TIMEOUT_SEC, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            } finally {
                activeReqId.set(0);
            }
            if (cancelled.get()) {
                break;
            }

            TLRPC.messages_Messages res = holder[0];
            if (res == null || res.messages == null || res.messages.isEmpty()) {
                continue;
            }

            HashMap<Long, TLRPC.User> localUsers = new HashMap<>();
            HashMap<Long, TLRPC.Chat> localChats = new HashMap<>();
            if (res.users != null) {
                for (TLRPC.User u : res.users) {
                    if (u != null) {
                        localUsers.put(u.id, u);
                    }
                }
                mc.putUsers(res.users, false);
            }
            if (res.chats != null) {
                for (TLRPC.Chat c : res.chats) {
                    if (c != null) {
                        localChats.put(c.id, c);
                    }
                }
                mc.putChats(res.chats, false);
            }

            String dialogTitle = resolveDialogTitle(mc, dialogId, localUsers, localChats);

            // Iterate oldest-to-newest within the fetched window for natural reading order
            for (int i = res.messages.size() - 1; i >= 0 && postIndex < MAX_TOTAL_POSTS; i--) {
                TLRPC.Message msg = res.messages.get(i);
                if (msg == null || msg.id <= 0 || (msg instanceof TLRPC.TL_messageService)) {
                    continue;
                }
                if (msg.date < cutoffSec) {
                    continue;
                }
                String text = extractMessageText(msg);
                if (TextUtils.isEmpty(text)) {
                    continue;
                }
                if (text.length() > MAX_POST_CHARS) {
                    text = text.substring(0, MAX_POST_CHARS) + "…";
                }
                postIndex++;
                refMap.put(postIndex, new long[]{dialogId, msg.id});
                sb.append("[#").append(postIndex).append("] ")
                        .append("[").append(dialogTitle).append("] ")
                        .append(text)
                        .append('\n');
            }
        }
        return sb.toString();
    }

    private static String extractMessageText(TLRPC.Message msg) {
        String text = msg.message;
        if (!TextUtils.isEmpty(msg.voiceTranscription)) {
            String voice = "[Voice]: " + msg.voiceTranscription;
            text = TextUtils.isEmpty(text) ? voice : (text + " " + voice);
        }
        if (TextUtils.isEmpty(text)) {
            return "";
        }
        return text.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
    }

    private static String resolveDialogTitle(
            MessagesController mc,
            long dialogId,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats
    ) {
        if (dialogId < 0) {
            TLRPC.Chat chat = localChats.get(-dialogId);
            if (chat == null) {
                chat = mc.getChat(-dialogId);
            }
            if (chat != null && !TextUtils.isEmpty(chat.title)) {
                return chat.title;
            }
        } else {
            TLRPC.User user = localUsers.get(dialogId);
            if (user == null) {
                user = mc.getUser(dialogId);
            }
            if (user != null) {
                String name = UserObject.getUserName(user);
                if (!TextUtils.isEmpty(name)) {
                    return name;
                }
            }
        }
        return String.valueOf(dialogId);
    }

    private static void showResultDialog(
            BaseFragment fragment,
            String folderName,
            String rawText,
            HashMap<Integer, long[]> refMap
    ) {
        Context context = fragment.getParentActivity();
        Theme.ResourcesProvider rp = fragment.getResourceProvider();

        ScrollView scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(true);

        TextView textView = new TextView(context);
        textView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        textView.setLinkTextColor(Theme.getColor(Theme.key_dialogTextLink, rp));
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        textView.setLineSpacing(dp(3), 1.0f);
        textView.setPadding(dp(22), dp(8), dp(22), dp(12));
        textView.setMovementMethod(LinkMovementMethod.getInstance());
        scrollView.addView(textView);

        AlertDialog.Builder builder = new AlertDialog.Builder(context, rp);
        builder.setTitle(LocaleController.formatString(R.string.HelixFolderDigestTitle, folderName));
        builder.setView(scrollView);
        builder.setPositiveButton(LocaleController.getString(R.string.Copy), (d, w) -> {
            AndroidUtilities.addToClipboard(rawText);
            Toast.makeText(context, LocaleController.getString(R.string.HelixAiSummaryCopied), Toast.LENGTH_SHORT).show();
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Close), null);

        AlertDialog dialog = builder.create();
        textView.setText(buildInteractiveDigest(rawText, refMap, rp, dialog, fragment));
        fragment.showDialog(dialog);
    }

    private static CharSequence buildInteractiveDigest(
            String rawText,
            HashMap<Integer, long[]> refMap,
            Theme.ResourcesProvider rp,
            AlertDialog dialog,
            BaseFragment fragment
    ) {
        SpannableStringBuilder ssb = new SpannableStringBuilder();
        Matcher boldMatcher = BOLD_PATTERN.matcher(rawText);
        int lastEnd = 0;
        while (boldMatcher.find()) {
            ssb.append(rawText, lastEnd, boldMatcher.start());
            int spanStart = ssb.length();
            String inner = boldMatcher.group(1);
            if (inner != null) {
                ssb.append(inner);
                ssb.setSpan(new StyleSpan(Typeface.BOLD), spanStart, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            lastEnd = boldMatcher.end();
        }
        if (lastEnd < rawText.length()) {
            ssb.append(rawText, lastEnd, rawText.length());
        }

        Matcher refMatcher = POST_REF_PATTERN.matcher(ssb);
        while (refMatcher.find()) {
            String indexStr = refMatcher.group(1);
            if (indexStr == null) {
                continue;
            }
            final int index;
            try {
                index = Integer.parseInt(indexStr);
            } catch (NumberFormatException ignored) {
                continue;
            }
            final long[] target = refMap.get(index);
            if (target == null || target.length < 2) {
                continue;
            }
            ssb.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    dismissQuietly(dialog);
                    if (fragment.getParentActivity() != null) {
                        fragment.presentFragment(ChatActivity.of(target[0], (int) target[1]));
                    }
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    super.updateDrawState(ds);
                    ds.setColor(Theme.getColor(Theme.key_dialogTextLink, rp));
                    ds.setUnderlineText(false);
                    ds.setTypeface(AndroidUtilities.bold());
                }
            }, refMatcher.start(), refMatcher.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return ssb;
    }

    private static void dismissQuietly(AlertDialog dialog) {
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }
}
