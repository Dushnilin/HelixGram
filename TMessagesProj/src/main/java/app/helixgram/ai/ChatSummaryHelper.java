package app.helixgram.ai;

import android.content.Context;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class ChatSummaryHelper {

    private static final int MAX_UNREAD_FETCH = 200;
    private static final int MAX_MESSAGE_CHARS = 1000;
    private static final int MAX_PROMPT_CHARS = 45000;

    private ChatSummaryHelper() {
    }

    public static void showSummaryPicker(ChatActivity chatActivity, ArrayList<MessageObject> selectedMessages) {
        if (chatActivity == null || chatActivity.getParentActivity() == null) {
            return;
        }
        if (selectedMessages != null && !selectedMessages.isEmpty()) {
            summarizeMessages(
                    chatActivity,
                    new ArrayList<>(selectedMessages),
                    LocaleController.formatString(R.string.HelixAiSummarySelected, selectedMessages.size())
            );
            return;
        }

        Context context = chatActivity.getParentActivity();
        Theme.ResourcesProvider resourcesProvider = chatActivity.getResourceProvider();
        int unreadCount = resolveUnreadCount(chatActivity);

        List<String> labels = new ArrayList<>();
        List<Integer> limits = new ArrayList<>();

        if (unreadCount > 0) {
            labels.add(LocaleController.formatString(R.string.HelixAiSummaryUnread, unreadCount));
            limits.add(Math.min(unreadCount, MAX_UNREAD_FETCH));
        }
        labels.add(LocaleController.getString(R.string.HelixAiSummaryLast50));
        limits.add(50);
        labels.add(LocaleController.getString(R.string.HelixAiSummaryLast100));
        limits.add(100);

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.HelixAiSummaryTitle));
        builder.setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> {
            if (which >= 0 && which < limits.size()) {
                fetchAndSummarize(chatActivity, limits.get(which), labels.get(which));
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        chatActivity.showDialog(builder.create());
    }

    private static int resolveUnreadCount(ChatActivity chatActivity) {
        MessagesController mc = chatActivity.getMessagesController();
        long dialogId = chatActivity.getDialogId();
        long topicId = chatActivity.getTopicId();
        if (topicId != 0 && dialogId < 0) {
            TLRPC.TL_forumTopic topic = mc.getTopicsController().findTopic(-dialogId, topicId);
            return topic != null ? Math.max(0, topic.unread_count) : 0;
        }
        TLRPC.Dialog dialog = mc.dialogs_dict.get(dialogId);
        return dialog != null ? Math.max(0, dialog.unread_count) : 0;
    }

    private static void fetchAndSummarize(ChatActivity chatActivity, int limit, String scopeLabel) {
        Context context = chatActivity.getParentActivity();
        if (context == null) {
            return;
        }

        int account = chatActivity.getCurrentAccount();
        long dialogId = chatActivity.getDialogId();
        long topicId = chatActivity.getTopicId();
        MessagesController mc = chatActivity.getMessagesController();

        ChatSummaryBottomSheet sheet = createSheet(chatActivity, scopeLabel);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicInteger activeReqId = new AtomicInteger(0);
        sheet.setOnDismissListener(d -> {
            cancelled.set(true);
            int reqId = activeReqId.getAndSet(0);
            if (reqId != 0) {
                ConnectionsManager.getInstance(account).cancelRequest(reqId, true);
            }
        });
        chatActivity.showDialog(sheet);

        if (!HelixAiClient.isConfigured()) {
            sheet.setError(LocaleController.getString(R.string.HelixAiNotConfigured));
            return;
        }

        TLRPC.InputPeer inputPeer = mc.getInputPeer(dialogId);
        if (inputPeer == null || inputPeer instanceof TLRPC.TL_inputPeerEmpty) {
            sheet.setError(LocaleController.getString(R.string.HelixAiSummaryEmpty));
            return;
        }

        List<MessageObject> collected = new ArrayList<>();
        Set<Integer> seenIds = new HashSet<>();
        HashMap<Long, TLRPC.User> localUsers = new HashMap<>();
        HashMap<Long, TLRPC.Chat> localChats = new HashMap<>();

        fetchBatch(account, mc, inputPeer, topicId, 0, limit, collected, seenIds, localUsers, localChats,
                cancelled, activeReqId, (error) -> {
                    if (cancelled.get() || chatActivity.getParentActivity() == null) {
                        return;
                    }
                    if (error != null) {
                        sheet.setError(LocaleController.formatString(R.string.HelixAiRequestFailed, error));
                        return;
                    }
                    runLlmSummary(chatActivity, sheet, collected, localUsers, localChats, cancelled);
                });
    }

    private static void fetchBatch(
            int account,
            MessagesController mc,
            TLRPC.InputPeer inputPeer,
            long topicId,
            int offsetId,
            int remaining,
            List<MessageObject> collected,
            Set<Integer> seenIds,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats,
            AtomicBoolean cancelled,
            AtomicInteger activeReqId,
            Utilities.Callback<String> onComplete
    ) {
        if (cancelled.get()) {
            return;
        }
        int batchLimit = Math.min(100, Math.max(1, remaining));
        TLObject req;
        if (topicId != 0) {
            TLRPC.TL_messages_getReplies replies = new TLRPC.TL_messages_getReplies();
            replies.peer = inputPeer;
            replies.msg_id = (int) topicId;
            replies.offset_id = offsetId;
            replies.limit = batchLimit;
            req = replies;
        } else {
            TLRPC.TL_messages_getHistory history = new TLRPC.TL_messages_getHistory();
            history.peer = inputPeer;
            history.offset_id = offsetId;
            history.limit = batchLimit;
            req = history;
        }

        int reqId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            activeReqId.set(0);
            if (cancelled.get()) {
                return;
            }
            if (error != null) {
                String errText = !TextUtils.isEmpty(error.text) ? error.text : ("RPC " + error.code);
                onComplete.run(errText);
                return;
            }
            if (!(response instanceof TLRPC.messages_Messages messagesRes)) {
                onComplete.run(null);
                return;
            }

            if (messagesRes.users != null) {
                for (TLRPC.User u : messagesRes.users) {
                    if (u != null) {
                        localUsers.put(u.id, u);
                    }
                }
                mc.putUsers(messagesRes.users, false);
            }
            if (messagesRes.chats != null) {
                for (TLRPC.Chat c : messagesRes.chats) {
                    if (c != null) {
                        localChats.put(c.id, c);
                    }
                }
                mc.putChats(messagesRes.chats, false);
            }

            if (messagesRes.messages == null || messagesRes.messages.isEmpty()) {
                onComplete.run(null);
                return;
            }

            int lowestId = Integer.MAX_VALUE;
            int added = 0;
            for (TLRPC.Message tlMsg : messagesRes.messages) {
                if (tlMsg == null) {
                    continue;
                }
                if (tlMsg.id < lowestId) {
                    lowestId = tlMsg.id;
                }
                if (seenIds.add(tlMsg.id)) {
                    collected.add(new MessageObject(account, tlMsg, localUsers, localChats, false, false));
                    added++;
                }
            }

            int nextRemaining = remaining - messagesRes.messages.size();
            if (nextRemaining > 0 && added > 0 && lowestId != Integer.MAX_VALUE && lowestId != offsetId) {
                fetchBatch(account, mc, inputPeer, topicId, lowestId, nextRemaining, collected, seenIds,
                        localUsers, localChats, cancelled, activeReqId, onComplete);
            } else {
                onComplete.run(null);
            }
        }));
        activeReqId.set(reqId);
    }

    private static void summarizeMessages(
            ChatActivity chatActivity,
            ArrayList<MessageObject> messages,
            String scopeLabel
    ) {
        ChatSummaryBottomSheet sheet = createSheet(chatActivity, scopeLabel);
        AtomicBoolean cancelled = new AtomicBoolean(false);
        sheet.setOnDismissListener(d -> cancelled.set(true));
        chatActivity.showDialog(sheet);

        if (!HelixAiClient.isConfigured()) {
            sheet.setError(LocaleController.getString(R.string.HelixAiNotConfigured));
            return;
        }

        runLlmSummary(chatActivity, sheet, messages, new HashMap<>(), new HashMap<>(), cancelled);
    }

    private static ChatSummaryBottomSheet createSheet(ChatActivity chatActivity, String scopeLabel) {
        Context context = chatActivity.getParentActivity();
        Theme.ResourcesProvider resourcesProvider = chatActivity.getResourceProvider();
        ChatSummaryBottomSheet sheet = new ChatSummaryBottomSheet(context, resourcesProvider, msgId -> {
            if (chatActivity.getParentActivity() != null) {
                chatActivity.scrollToMessageId(msgId, 0, true, 0, true, 0);
            }
        });
        String chatTitle = resolveChatTitle(chatActivity);
        String subtitle = !TextUtils.isEmpty(chatTitle) && !TextUtils.isEmpty(scopeLabel)
                ? chatTitle + " • " + scopeLabel
                : (!TextUtils.isEmpty(scopeLabel) ? scopeLabel : chatTitle);
        sheet.setSubtitle(subtitle);
        sheet.setLoading(true);
        return sheet;
    }

    private static void runLlmSummary(
            ChatActivity chatActivity,
            ChatSummaryBottomSheet sheet,
            List<MessageObject> messages,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats,
            AtomicBoolean cancelled
    ) {
        List<MessageObject> sorted = new ArrayList<>(messages);
        Collections.sort(sorted, (a, b) -> {
            int dateA = a != null && a.messageOwner != null ? a.messageOwner.date : 0;
            int dateB = b != null && b.messageOwner != null ? b.messageOwner.date : 0;
            int cmp = Integer.compare(dateA, dateB);
            if (cmp != 0) {
                return cmp;
            }
            int idA = a != null ? a.getId() : 0;
            int idB = b != null ? b.getId() : 0;
            return Integer.compare(idA, idB);
        });

        String transcript = buildTranscript(chatActivity.getMessagesController(), sorted, localUsers, localChats);
        if (TextUtils.isEmpty(transcript)) {
            sheet.setSummary(LocaleController.getString(R.string.HelixAiSummaryEmpty));
            return;
        }

        String uiLanguage = resolveUiLanguage();
        String systemPrompt = "You are a helpful chat summarization assistant. "
                + "Summarize the conversation below in " + uiLanguage + ". "
                + "Use crisp bullet points highlighting key topics, decisions, questions, and action items. "
                + "Reference specific key messages inline using their exact [#id] tag (for example [#12345]) "
                + "so the user can tap them to jump directly to those messages. "
                + "Only cite message IDs present in the transcript and do not invent details.";

        String chatTitle = resolveChatTitle(chatActivity);
        String userPrompt = (!TextUtils.isEmpty(chatTitle) ? "Chat: " + chatTitle + "\n\n" : "") + transcript;

        HelixAiClient.completeAsync(systemPrompt, userPrompt, (result, error) -> {
            if (cancelled.get() || chatActivity.getParentActivity() == null) {
                return;
            }
            if (!TextUtils.isEmpty(error)) {
                sheet.setError(error);
            } else {
                sheet.setSummary(result);
            }
        });
    }

    private static String buildTranscript(
            MessagesController mc,
            List<MessageObject> messages,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats
    ) {
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.US);
        List<String> lines = new ArrayList<>();

        for (MessageObject msg : messages) {
            if (msg == null || msg.messageOwner == null || (msg.messageOwner instanceof TLRPC.TL_messageService) || msg.getId() <= 0) {
                continue;
            }
            String text = extractMessageText(msg);
            if (TextUtils.isEmpty(text)) {
                continue;
            }
            if (text.length() > MAX_MESSAGE_CHARS) {
                text = text.substring(0, MAX_MESSAGE_CHARS) + "…";
            }
            String time = timeFormat.format(new Date(msg.messageOwner.date * 1000L));
            String sender = resolveSenderName(mc, msg, localUsers, localChats);
            lines.add("[#" + msg.getId() + "] [" + time + "] " + sender + ": " + text);
        }

        if (lines.isEmpty()) {
            return "";
        }

        // Keep newest lines within MAX_PROMPT_CHARS budget
        List<String> selectedLines = new ArrayList<>();
        int totalChars = 0;
        for (int i = lines.size() - 1; i >= 0; i--) {
            String line = lines.get(i);
            int addLen = line.length() + 1;
            if (totalChars + addLen > MAX_PROMPT_CHARS && !selectedLines.isEmpty()) {
                break;
            }
            selectedLines.add(line);
            totalChars += addLen;
        }
        Collections.reverse(selectedLines);

        StringBuilder sb = new StringBuilder(totalChars);
        for (int i = 0; i < selectedLines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(selectedLines.get(i));
        }
        return sb.toString();
    }

    private static String extractMessageText(MessageObject msg) {
        String text = null;
        if (msg.messageOwner != null && !TextUtils.isEmpty(msg.messageOwner.message)) {
            text = msg.messageOwner.message;
        } else if (!TextUtils.isEmpty(msg.caption)) {
            text = msg.caption.toString();
        } else if (!TextUtils.isEmpty(msg.messageText)) {
            text = msg.messageText.toString();
        }

        String transcript = msg.messageOwner != null ? msg.messageOwner.voiceTranscription : null;
        if (!TextUtils.isEmpty(transcript)) {
            String voicePart = "[Voice]: " + transcript;
            text = TextUtils.isEmpty(text) ? voicePart : (text + " " + voicePart);
        }

        if (TextUtils.isEmpty(text)) {
            return "";
        }
        return text.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
    }

    private static String resolveSenderName(
            MessagesController mc,
            MessageObject msg,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats
    ) {
        long senderId = msg.getSenderId();
        if (senderId == 0 && msg.messageOwner.from_id != null) {
            senderId = MessageObject.getPeerId(msg.messageOwner.from_id);
        }
        if (senderId == 0) {
            senderId = msg.getDialogId();
        }

        String name = null;
        if (senderId > 0) {
            TLRPC.User u = localUsers.get(senderId);
            if (u == null) {
                u = mc.getUser(senderId);
            }
            if (u != null) {
                name = UserObject.getUserName(u);
            }
        } else if (senderId < 0) {
            TLRPC.Chat c = localChats.get(-senderId);
            if (c == null) {
                c = mc.getChat(-senderId);
            }
            if (c != null) {
                name = c.title;
            }
        }

        String postAuthor = msg.messageOwner != null ? msg.messageOwner.post_author : null;
        if (!TextUtils.isEmpty(postAuthor)) {
            name = !TextUtils.isEmpty(name) ? (name + " (" + postAuthor + ")") : postAuthor;
        }
        return !TextUtils.isEmpty(name) ? name : "User";
    }

    private static String resolveChatTitle(ChatActivity chatActivity) {
        TLRPC.Chat chat = chatActivity.getCurrentChat();
        if (chat != null && !TextUtils.isEmpty(chat.title)) {
            return chat.title;
        }
        TLRPC.User user = chatActivity.getCurrentUser();
        if (user != null) {
            return UserObject.getUserName(user);
        }
        return "";
    }

    private static String resolveUiLanguage() {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        if (locale == null) {
            return "English";
        }
        String display = locale.getDisplayName(Locale.ENGLISH);
        String code = locale.getLanguage();
        if (!TextUtils.isEmpty(display) && !TextUtils.isEmpty(code)) {
            return display + " (" + code + ")";
        }
        return !TextUtils.isEmpty(display) ? display : "English";
    }
}
