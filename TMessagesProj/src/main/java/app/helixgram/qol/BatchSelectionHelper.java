package app.helixgram.qol;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import app.helixgram.HelixConfig;
import app.helixgram.ai.ChatSummaryHelper;
import app.helixgram.archive.ChatArchiveDialog;
import app.helixgram.freedom.SmartForwardHelper;

public final class BatchSelectionHelper {

    private static final int COPY_BUFFER_SIZE = 32 * 1024;
    private static final int ACTION_DOWNLOAD_MEDIA = 0;
    private static final int ACTION_EXPORT_ZIP = 1;
    private static final int ACTION_COPY_TRANSCRIPT = 2;
    private static final int ACTION_AI_SUMMARY = 3;

    private BatchSelectionHelper() {
    }

    public static void showBatchActionsDialog(ChatActivity chatActivity, ArrayList<MessageObject> selectedMessages) {
        if (chatActivity == null || chatActivity.getParentActivity() == null) {
            return;
        }
        if (selectedMessages == null || selectedMessages.isEmpty()) {
            return;
        }
        HelixConfig.ensureLoaded();

        Context context = chatActivity.getParentActivity();
        Theme.ResourcesProvider resourcesProvider = chatActivity.getResourceProvider();
        int account = chatActivity.getCurrentAccount();
        long dialogId = chatActivity.getDialogId();
        long topicId = chatActivity.getTopicId();
        String chatTitle = resolveChatTitle(chatActivity);
        ArrayList<MessageObject> selection = new ArrayList<>(selectedMessages);

        List<String> labels = new ArrayList<>();
        List<Integer> actions = new ArrayList<>();

        labels.add(LocaleController.getString(R.string.HelixBatchDownloadMedia));
        actions.add(ACTION_DOWNLOAD_MEDIA);

        labels.add(LocaleController.getString(R.string.HelixBatchExportZip));
        actions.add(ACTION_EXPORT_ZIP);

        labels.add(LocaleController.getString(R.string.HelixBatchCopyTranscript));
        actions.add(ACTION_COPY_TRANSCRIPT);

        if (HelixConfig.aiSummaryEnabled.Bool()) {
            labels.add(LocaleController.getString(R.string.HelixBatchAiSummary));
            actions.add(ACTION_AI_SUMMARY);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.HelixBatchMenuTitle));
        builder.setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> {
            if (which < 0 || which >= actions.size()) {
                return;
            }
            int action = actions.get(which);
            if (action == ACTION_DOWNLOAD_MEDIA) {
                downloadAllMediaToChatFolder(context, account, chatTitle, selection);
            } else if (action == ACTION_EXPORT_ZIP) {
                ChatArchiveDialog.show(context, account, dialogId, topicId, chatTitle, selection, resourcesProvider);
            } else if (action == ACTION_COPY_TRANSCRIPT) {
                copyFormattedTranscript(context, account, selection);
            } else if (action == ACTION_AI_SUMMARY) {
                ChatSummaryHelper.showSummaryPicker(chatActivity, selection);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        chatActivity.showDialog(builder.create());
    }

    public static void downloadAllMediaToChatFolder(
            Context context,
            int account,
            String chatTitle,
            ArrayList<MessageObject> messages
    ) {
        if (context == null || messages == null || messages.isEmpty()) {
            return;
        }
        Context appContext = context.getApplicationContext();
        ArrayList<MessageObject> mediaMessages = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            MessageObject msg = messages.get(i);
            if (isDownloadableMedia(msg)) {
                mediaMessages.add(msg);
            }
        }
        if (mediaMessages.isEmpty()) {
            AndroidUtilities.runOnUIThread(() ->
                    Toast.makeText(appContext, LocaleController.getString(R.string.HelixBatchDownloadEmpty), Toast.LENGTH_SHORT).show()
            );
            return;
        }

        AndroidUtilities.runOnUIThread(() ->
                Toast.makeText(
                        appContext,
                        LocaleController.formatString(R.string.HelixBatchDownloadStarted, mediaMessages.size()),
                        Toast.LENGTH_SHORT
                ).show()
        );

        String folderName = sanitizeFolderName(chatTitle);
        Utilities.globalQueue.postRunnable(() -> {
            int savedCount = 0;
            for (int i = 0; i < mediaMessages.size(); i++) {
                MessageObject msg = mediaMessages.get(i);
                try {
                    File sourceFile = SmartForwardHelper.downloadMessageBlocking(account, msg);
                    if (sourceFile == null || !sourceFile.isFile() || sourceFile.length() <= 0) {
                        continue;
                    }
                    String targetName = buildTargetFileName(msg, sourceFile);
                    String mimeType = resolveMimeType(msg, targetName);
                    if (saveFileToDownloadsFolder(appContext, sourceFile, folderName, targetName, mimeType)) {
                        savedCount++;
                    }
                } catch (Throwable t) {
                    FileLog.e("HelixGram batch download error", t);
                }
            }
            final int finalSaved = savedCount;
            AndroidUtilities.runOnUIThread(() ->
                    Toast.makeText(
                            appContext,
                            LocaleController.formatString(R.string.HelixBatchDownloadDone, finalSaved),
                            Toast.LENGTH_LONG
                    ).show()
            );
        });
    }

    public static void copyFormattedTranscript(Context context, int account, ArrayList<MessageObject> messages) {
        if (context == null || messages == null || messages.isEmpty()) {
            return;
        }
        ArrayList<MessageObject> sorted = new ArrayList<>(messages);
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

        MessagesController mc = MessagesController.getInstance(account);
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        StringBuilder sb = new StringBuilder();
        int count = 0;

        for (int i = 0; i < sorted.size(); i++) {
            MessageObject msg = sorted.get(i);
            if (msg == null || msg.messageOwner == null) {
                continue;
            }
            String body = formatMessageBody(msg);
            if (TextUtils.isEmpty(body)) {
                continue;
            }
            String timestamp = dateFormat.format(new Date(msg.messageOwner.date * 1000L));
            String sender = resolveSenderName(mc, msg);
            if (count > 0) {
                sb.append('\n');
            }
            sb.append('[').append(timestamp).append("] ").append(sender).append(": ").append(body);
            count++;
        }

        if (count > 0) {
            AndroidUtilities.addToClipboard(sb.toString());
            Toast.makeText(
                    context.getApplicationContext(),
                    LocaleController.formatString(R.string.HelixBatchTranscriptCopied, count),
                    Toast.LENGTH_SHORT
            ).show();
        }
    }

    private static boolean isDownloadableMedia(MessageObject msg) {
        if (msg == null || msg.messageOwner == null) {
            return false;
        }
        if (msg.isSticker() || msg.isAnimatedSticker() || msg.isAnimatedEmoji()) {
            return false;
        }
        return msg.isPhoto()
                || msg.isVideo()
                || msg.isRoundVideo()
                || msg.isVoice()
                || msg.isMusic()
                || msg.getDocument() != null;
    }

    private static String buildTargetFileName(MessageObject msg, File sourceFile) {
        String rawName = msg.getDocumentName();
        if (TextUtils.isEmpty(rawName)) {
            rawName = sourceFile.getName();
        }
        String sanitized = sanitizeFileName(rawName, "media_" + msg.getId());
        if (!sanitized.contains(".")) {
            if (msg.isPhoto()) {
                sanitized += ".jpg";
            } else if (msg.isVideo() || msg.isRoundVideo()) {
                sanitized += ".mp4";
            } else if (msg.isVoice()) {
                sanitized += ".ogg";
            }
        }
        return msg.getId() + "_" + sanitized;
    }

    private static String resolveMimeType(MessageObject msg, String fileName) {
        TLRPC.Document doc = msg.getDocument();
        if (doc != null && !TextUtils.isEmpty(doc.mime_type)) {
            return doc.mime_type;
        }
        if (msg.isPhoto()) {
            return "image/jpeg";
        }
        if (msg.isVideo() || msg.isRoundVideo()) {
            return "video/mp4";
        }
        if (msg.isVoice()) {
            return "audio/ogg";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot >= 0 && dot < fileName.length() - 1) {
            String ext = fileName.substring(dot + 1).toLowerCase(Locale.US);
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (!TextUtils.isEmpty(mime)) {
                return mime;
            }
        }
        return "application/octet-stream";
    }

    private static boolean saveFileToDownloadsFolder(
            Context context,
            File sourceFile,
            String folderName,
            String fileName,
            String mimeType
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/HelixGram/" + folderName);
            values.put(MediaStore.Downloads.IS_PENDING, 1);

            Uri uri = null;
            try {
                uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
                if (uri == null) {
                    return false;
                }
                try (InputStream in = new BufferedInputStream(new FileInputStream(sourceFile), COPY_BUFFER_SIZE);
                     OutputStream out = resolver.openOutputStream(uri)) {
                    if (out == null) {
                        resolver.delete(uri, null, null);
                        return false;
                    }
                    copyStream(in, out);
                }
                ContentValues publishValues = new ContentValues();
                publishValues.put(MediaStore.Downloads.IS_PENDING, 0);
                resolver.update(uri, publishValues, null, null);
                return true;
            } catch (Throwable t) {
                FileLog.e("HelixGram batch MediaStore save failed", t);
                if (uri != null) {
                    try {
                        resolver.delete(uri, null, null);
                    } catch (Throwable ignored) {
                    }
                }
                return false;
            }
        } else {
            try {
                File baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                File targetDir = new File(baseDir, "HelixGram/" + folderName);
                if (!targetDir.exists() && !targetDir.mkdirs()) {
                    return false;
                }
                File destFile = resolveUniqueFile(targetDir, fileName);
                try (InputStream in = new BufferedInputStream(new FileInputStream(sourceFile), COPY_BUFFER_SIZE);
                     OutputStream out = new BufferedOutputStream(new FileOutputStream(destFile), COPY_BUFFER_SIZE)) {
                    copyStream(in, out);
                }
                return true;
            } catch (Throwable t) {
                FileLog.e("HelixGram batch legacy download save failed", t);
                return false;
            }
        }
    }

    private static File resolveUniqueFile(File dir, String fileName) {
        File candidate = new File(dir, fileName);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int index = 1; index < 1000; index++) {
            File numbered = new File(dir, base + "_" + index + ext);
            if (!numbered.exists()) {
                return numbered;
            }
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[COPY_BUFFER_SIZE];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        out.flush();
    }

    private static String sanitizeFolderName(String raw) {
        String cleaned = sanitizeFileName(raw, "Chat");
        if (cleaned.length() > 48) {
            cleaned = cleaned.substring(0, 48).trim();
        }
        return TextUtils.isEmpty(cleaned) ? "Chat" : cleaned;
    }

    private static String sanitizeFileName(String raw, String fallback) {
        if (TextUtils.isEmpty(raw)) {
            return fallback;
        }
        String cleaned = raw.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_").trim();
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1).trim();
        }
        if (cleaned.length() > 64) {
            int dot = cleaned.lastIndexOf('.');
            if (dot > 0 && cleaned.length() - dot <= 10) {
                String ext = cleaned.substring(dot);
                cleaned = cleaned.substring(0, 64 - ext.length()) + ext;
            } else {
                cleaned = cleaned.substring(0, 64);
            }
        }
        return TextUtils.isEmpty(cleaned) ? fallback : cleaned;
    }

    private static String formatMessageBody(MessageObject msg) {
        String mediaIndicator = null;
        if (msg.isPhoto()) {
            mediaIndicator = "[Photo]";
        } else if (msg.isVideo() || msg.isRoundVideo()) {
            mediaIndicator = "[Video]";
        } else if (msg.isVoice()) {
            mediaIndicator = "[Voice]";
        } else if (msg.getDocument() != null) {
            mediaIndicator = "[File]";
        }

        String text = null;
        if (msg.messageOwner != null && !TextUtils.isEmpty(msg.messageOwner.message)) {
            text = msg.messageOwner.message;
        } else if (!TextUtils.isEmpty(msg.caption)) {
            text = msg.caption.toString();
        } else if (!TextUtils.isEmpty(msg.messageText)) {
            text = msg.messageText.toString();
        }

        String transcription = msg.messageOwner != null ? msg.messageOwner.voiceTranscription : null;
        if (!TextUtils.isEmpty(transcription)) {
            text = TextUtils.isEmpty(text) ? transcription : (text + " " + transcription);
        }

        if (!TextUtils.isEmpty(text)) {
            text = text.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
        }

        if (!TextUtils.isEmpty(mediaIndicator) && !TextUtils.isEmpty(text)) {
            return mediaIndicator + " " + text;
        }
        if (!TextUtils.isEmpty(mediaIndicator)) {
            return mediaIndicator;
        }
        return text != null ? text : "";
    }

    private static String resolveSenderName(MessagesController mc, MessageObject msg) {
        long senderId = msg.getSenderId();
        if (senderId == 0 && msg.messageOwner != null && msg.messageOwner.from_id != null) {
            senderId = MessageObject.getPeerId(msg.messageOwner.from_id);
        }
        if (senderId == 0) {
            senderId = msg.getDialogId();
        }

        String name = null;
        if (senderId > 0) {
            TLRPC.User user = mc.getUser(senderId);
            if (user != null) {
                name = UserObject.getUserName(user);
            }
        } else if (senderId < 0) {
            TLRPC.Chat chat = mc.getChat(-senderId);
            if (chat != null) {
                name = chat.title;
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
}
