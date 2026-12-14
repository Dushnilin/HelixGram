package app.helixgram.freedom;

import android.content.Context;
import android.text.TextUtils;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import tw.nekomimi.nekogram.helpers.MessageHelper;

public final class SmartForwardHelper {
    private static final long DOWNLOAD_TIMEOUT_SEC = 45L;

    private SmartForwardHelper() {
    }

    public static boolean needsSmartReupload(int account, ArrayList<MessageObject> messages) {
        if (!HelixFreedom.isSmartForwardEnabled() || messages == null || messages.isEmpty()) {
            return false;
        }
        for (int i = 0; i < messages.size(); i++) {
            if (HelixFreedom.isMessageRestrictedRaw(account, messages.get(i))) {
                return true;
            }
        }
        return false;
    }

    public static boolean needsFileDownload(int account, MessageObject msg) {
        if (msg == null || msg.messageOwner == null) {
            return false;
        }
        if (msg.isSticker() || msg.isAnimatedSticker() || msg.isAnimatedEmoji()) {
            return false;
        }
        boolean hasMedia = msg.isPhoto() || msg.isVideo() || msg.isRoundVideo() || msg.getDocument() != null;
        if (!hasMedia) {
            return false;
        }
        return TextUtils.isEmpty(MessageHelper.getPathToMessage(msg, account));
    }

    public static void forwardAsCopyAsync(
            Context context,
            int account,
            ArrayList<MessageObject> messages,
            long targetDialogId,
            MessageObject replyTo,
            MessageObject replyToTopMsg,
            ChatActivity.ReplyQuote quote,
            boolean notify,
            int scheduleDate,
            Runnable onComplete
    ) {
        if (messages == null || messages.isEmpty()) {
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }
        ArrayList<MessageObject> copyList = new ArrayList<>(messages);
        boolean anyNeedsDownload = false;
        for (MessageObject msg : copyList) {
            if (needsFileDownload(account, msg)) {
                anyNeedsDownload = true;
                break;
            }
        }
        if (anyNeedsDownload && context != null) {
            AndroidUtilities.runOnUIThread(() ->
                    Toast.makeText(context, LocaleController.getString(R.string.HelixSmartForwardDownloading), Toast.LENGTH_SHORT).show()
            );
        }

        Utilities.globalQueue.postRunnable(() -> {
            try {
                for (MessageObject msg : copyList) {
                    if (needsFileDownload(account, msg)) {
                        downloadMessageBlocking(account, msg);
                    }
                }
                String sourceHeader = HelixFreedom.isSmartForwardIncludeSource()
                        ? buildSourceHeader(account, copyList.get(0))
                        : null;

                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        if (!TextUtils.isEmpty(sourceHeader)) {
                            SendMessagesHelper.SendMessageParams headerParams = SendMessagesHelper.SendMessageParams.of(
                                    sourceHeader, targetDialogId, replyTo, replyToTopMsg, null, false,
                                    null, null, null, notify, scheduleDate, 0, null, false
                            );
                            SendMessagesHelper.getInstance(account).sendMessage(headerParams);
                        }
                        boolean ok = MessageHelper.getInstance(account).sendMessagesAsCopy(
                                copyList, targetDialogId, replyTo, replyToTopMsg, quote,
                                notify, scheduleDate, 0, null, 0, 0, 0, null
                        );
                        if (!ok) {
                            sendFallbackIndividually(account, copyList, targetDialogId, replyTo, replyToTopMsg, quote, notify, scheduleDate);
                        }
                    } catch (Throwable t) {
                        FileLog.e("HelixGram SmartForward send error", t);
                        if (context != null) {
                            Toast.makeText(context, LocaleController.getString(R.string.HelixSmartForwardFailed), Toast.LENGTH_SHORT).show();
                        }
                    } finally {
                        if (onComplete != null) {
                            onComplete.run();
                        }
                    }
                });
            } catch (Throwable t) {
                FileLog.e("HelixGram SmartForward download error", t);
                if (onComplete != null) {
                    AndroidUtilities.runOnUIThread(onComplete);
                }
            }
        });
    }

    private static void sendFallbackIndividually(
            int account,
            List<MessageObject> messages,
            long targetDialogId,
            MessageObject replyTo,
            MessageObject replyToTopMsg,
            ChatActivity.ReplyQuote quote,
            boolean notify,
            int scheduleDate
    ) {
        MessageHelper helper = MessageHelper.getInstance(account);
        for (MessageObject msg : messages) {
            if (msg == null) {
                continue;
            }
            if (!helper.sendMessageAsCopy(msg, null, targetDialogId, replyTo, replyToTopMsg, quote, notify, scheduleDate, 0, null, 0, 0, 0, null)) {
                CharSequence text = ChatActivity.getMessageContent(msg, 0, false);
                if (!TextUtils.isEmpty(text)) {
                    SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                            text.toString(), targetDialogId, replyTo, replyToTopMsg, null, false,
                            msg.messageOwner != null ? msg.messageOwner.entities : null,
                            null, null, notify, scheduleDate, 0, null, false
                    );
                    SendMessagesHelper.getInstance(account).sendMessage(params);
                }
            }
        }
    }

    private static String buildSourceHeader(int account, MessageObject msg) {
        if (msg == null) {
            return null;
        }
        long dialogId = msg.getDialogId();
        MessagesController mc = MessagesController.getInstance(account);
        String name = null;
        if (dialogId < 0) {
            TLRPC.Chat chat = mc.getChat(-dialogId);
            if (chat != null) {
                name = chat.title;
                String username = ChatObject.getPublicUsername(chat);
                if (!TextUtils.isEmpty(username)) {
                    name = name + " (@" + username + ")";
                }
            }
        } else if (dialogId > 0) {
            TLRPC.User user = mc.getUser(dialogId);
            if (user != null) {
                name = UserObject.getUserName(user);
            }
        }
        if (TextUtils.isEmpty(name)) {
            return null;
        }
        return LocaleController.formatString(R.string.HelixSmartForwardSourcePrefix, name);
    }

    public static File downloadMessageBlocking(int account, MessageObject msg) {
        String existing = MessageHelper.getPathToMessage(msg, account);
        if (!TextUtils.isEmpty(existing)) {
            File f = new File(existing);
            if (f.exists() && f.length() > 0) {
                return f;
            }
        }
        FileLoader loader = FileLoader.getInstance(account);
        String expectedFileName = null;
        Object attach = null;
        if (msg.isPhoto() && msg.photoThumbs != null && !msg.photoThumbs.isEmpty()) {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(msg.photoThumbs, AndroidUtilities.getPhotoSize());
            if (size != null) {
                attach = size;
                expectedFileName = FileLoader.getAttachFileName(size);
            }
        } else if (msg.getDocument() != null) {
            attach = msg.getDocument();
            expectedFileName = FileLoader.getAttachFileName(msg.getDocument());
        }
        if (attach == null || TextUtils.isEmpty(expectedFileName)) {
            return null;
        }
        final String targetName = expectedFileName;
        final Object finalAttach = attach;
        final CountDownLatch latch = new CountDownLatch(1);
        final NotificationCenter.NotificationCenterDelegate delegate = (id, acc, args) -> {
            if (args != null && args.length > 0 && targetName.equals(args[0])) {
                latch.countDown();
            }
        };

        AndroidUtilities.runOnUIThread(() -> {
            NotificationCenter nc = NotificationCenter.getInstance(account);
            nc.addObserver(delegate, NotificationCenter.fileLoaded);
            nc.addObserver(delegate, NotificationCenter.fileLoadFailed);
            if (finalAttach instanceof TLRPC.Document) {
                loader.loadFile((TLRPC.Document) finalAttach, msg, FileLoader.PRIORITY_HIGH, 1);
            } else if (finalAttach instanceof TLRPC.PhotoSize) {
                TLRPC.Photo photo = msg.messageOwner != null && msg.messageOwner.media != null ? msg.messageOwner.media.photo : null;
                if (photo != null) {
                    loader.loadFile(org.telegram.messenger.ImageLocation.getForPhoto((TLRPC.PhotoSize) finalAttach, photo), msg, null, FileLoader.PRIORITY_HIGH, 1);
                }
            }
        });

        try {
            latch.await(DOWNLOAD_TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter nc = NotificationCenter.getInstance(account);
                nc.removeObserver(delegate, NotificationCenter.fileLoaded);
                nc.removeObserver(delegate, NotificationCenter.fileLoadFailed);
            });
        }

        String path = MessageHelper.getPathToMessage(msg, account);
        if (!TextUtils.isEmpty(path)) {
            File f = new File(path);
            if (f.exists() && f.length() > 0) {
                return f;
            }
        }
        return TtlMediaSaver.resolveDecryptedMediaFile(account, msg);
    }
}
