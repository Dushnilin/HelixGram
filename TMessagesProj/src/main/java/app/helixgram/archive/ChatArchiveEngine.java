package app.helixgram.archive;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.SparseArray;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.DeletedMessageDao;
import com.radolyn.ayugram.database.dao.EditedMessageDao;
import com.radolyn.ayugram.database.entities.DeletedMessage;
import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.database.entities.DeletedMessageReaction;
import com.radolyn.ayugram.database.entities.EditedMessage;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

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
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import app.helixgram.freedom.SmartForwardHelper;
import app.helixgram.freedom.TtlMediaSaver;
import tw.nekomimi.nekogram.helpers.MessageHelper;

public final class ChatArchiveEngine {

    private static final int BATCH_LIMIT = 100;
    private static final int COPY_BUFFER_SIZE = 64 * 1024;

    private ChatArchiveEngine() {
    }

    public static File runExport(Context context, ArchiveModels.ArchiveOptions opts, ArchiveModels.ProgressListener listener) throws Exception {
        if (context == null || opts == null) {
            throw new IllegalArgumentException("Context and ArchiveOptions are required");
        }
        checkCancelled(listener);

        int account = opts.account;
        long selfUserId = UserConfig.getInstance(account).getClientUserId();
        MessagesController mc = MessagesController.getInstance(account);

        HashMap<Long, TLRPC.User> localUsers = new HashMap<>();
        HashMap<Long, TLRPC.Chat> localChats = new HashMap<>();

        List<MessageObject> messageObjects = new ArrayList<>();
        Set<Integer> seenMessageIds = new HashSet<>();

        boolean usingSelected = opts.selectedMessages != null && !opts.selectedMessages.isEmpty();
        if (usingSelected) {
            for (MessageObject mo : opts.selectedMessages) {
                if (mo != null && mo.messageOwner != null && seenMessageIds.add(mo.getId())) {
                    messageObjects.add(mo);
                }
            }
            report(listener, LocaleController.formatString(R.string.HelixArchiveFetching, messageObjects.size()), 0, 0, true);
        } else {
            fetchHistory(opts, mc, localUsers, localChats, messageObjects, seenMessageIds, listener);
        }

        checkCancelled(listener);

        List<MediaTask> mediaTasks = new ArrayList<>();
        Map<Integer, ArchiveModels.ArchivedMessage> archivedById = new LinkedHashMap<>();

        for (MessageObject msgObj : messageObjects) {
            checkCancelled(listener);
            ArchiveModels.ArchivedMessage am = convertMessageObject(opts, mc, localUsers, localChats, msgObj);
            archivedById.put(am.id, am);
            MediaTask task = prepareMediaTask(opts, msgObj, am);
            if (task != null) {
                mediaTasks.add(task);
            }
        }

        if (opts.includeDeletedAndEdits) {
            mergeDeletedAndEdits(opts, selfUserId, mc, localUsers, localChats, usingSelected, archivedById, mediaTasks, listener);
        }

        List<ArchiveModels.ArchivedMessage> finalMessages = new ArrayList<>(archivedById.values());
        Collections.sort(finalMessages, (a, b) -> {
            int cmp = Integer.compare(a.date, b.date);
            return cmp != 0 ? cmp : Integer.compare(a.id, b.id);
        });

        populateReplyPreviews(finalMessages);

        // Download and resolve media files
        int totalMedia = mediaTasks.size();
        Set<String> usedZipMediaPaths = new HashSet<>();
        List<ZipFileEntry> zipMediaEntries = new ArrayList<>();

        long maxBytes = opts.maxFileMb > 0 ? (long) opts.maxFileMb * 1024L * 1024L : Long.MAX_VALUE;
        for (int i = 0; i < totalMedia; i++) {
            checkCancelled(listener);
            MediaTask task = mediaTasks.get(i);
            report(listener, LocaleController.formatString(R.string.HelixArchiveDownloading, i + 1, totalMedia), i, totalMedia, false);

            File resolved = resolveOrDownloadMedia(account, task);
            if (resolved != null && resolved.isFile() && resolved.length() > 0) {
                long len = resolved.length();
                if (task.archived.fileSize <= 0) {
                    task.archived.fileSize = len;
                }
                if (len <= maxBytes) {
                    String zipPath = buildUniqueMediaZipPath(task.folder, task.preferredName, resolved.getName(), task.archived.id, task.archived.mediaMime, usedZipMediaPaths);
                    task.archived.mediaRelativePath = zipPath;
                    zipMediaEntries.add(new ZipFileEntry(zipPath, resolved));
                }
            }
        }

        checkCancelled(listener);
        report(listener, LocaleController.getString(R.string.HelixArchivePacking), 0, 0, true);

        String title = resolveChatTitle(opts, mc);
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String zipFileName;
        if (!TextUtils.isEmpty(opts.customFileName)) {
            String rawCustom = opts.customFileName.trim();
            if (rawCustom.toLowerCase(Locale.US).endsWith(".zip")) {
                rawCustom = rawCustom.substring(0, rawCustom.length() - 4).trim();
            }
            zipFileName = sanitizeFileName(rawCustom, sanitizeFileName(title, "chat_" + opts.dialogId) + "_" + timestamp) + ".zip";
        } else {
            zipFileName = sanitizeFileName(title, "chat_" + opts.dialogId) + "_" + timestamp + ".zip";
        }

        File localDir = context.getExternalFilesDir("Archives");
        if (localDir == null) {
            localDir = new File(context.getCacheDir(), "Archives");
        }
        if (!localDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            localDir.mkdirs();
        }
        File localZipFile = new File(localDir, zipFileName);

        boolean success = false;
        try (EncryptedZipWriter zipWriter = new EncryptedZipWriter(new BufferedOutputStream(new FileOutputStream(localZipFile), COPY_BUFFER_SIZE), opts.password)) {
            if (opts.formatHtml) {
                checkCancelled(listener);
                byte[] htmlBytes = HtmlArchiveRenderer.render(title, opts.dialogId, finalMessages);
                zipWriter.writeEntry("index.html", htmlBytes);
            }
            if (opts.formatJson) {
                checkCancelled(listener);
                byte[] jsonBytes = JsonArchiveRenderer.render(title, opts.dialogId, finalMessages);
                zipWriter.writeEntry("messages.json", jsonBytes);
            }
            if (opts.formatMarkdown) {
                checkCancelled(listener);
                byte[] mdBytes = MarkdownArchiveRenderer.render(title, opts.dialogId, finalMessages);
                zipWriter.writeEntry("chat.md", mdBytes);
            }
            for (ZipFileEntry entry : zipMediaEntries) {
                checkCancelled(listener);
                zipWriter.writeFileEntry(entry.zipPath, entry.file);
            }
            success = true;
        } finally {
            if (!success && localZipFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                localZipFile.delete();
            }
        }

        copyToPublicDownloads(context, localZipFile, zipFileName);
        if (opts.selectedMessages == null || opts.selectedMessages.isEmpty()) {
            int maxId = 0;
            for (ArchiveModels.ArchivedMessage am : finalMessages) {
                if (am != null && am.id > maxId) {
                    maxId = am.id;
                }
            }
            if (maxId > 0) {
                ArchiveIncrementalStore.recordExport(opts.dialogId, opts.topicId, maxId, zipFileName);
            }
        }
        return localZipFile;
    }

    private static void fetchHistory(
            ArchiveModels.ArchiveOptions opts,
            MessagesController mc,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats,
            List<MessageObject> outMessages,
            Set<Integer> seenIds,
            ArchiveModels.ProgressListener listener
    ) throws Exception {
        TLRPC.InputPeer inputPeer = mc.getInputPeer(opts.dialogId);
        if (inputPeer == null || inputPeer instanceof TLRPC.TL_inputPeerEmpty) {
            throw new IllegalStateException("Chat peer is not available");
        }

        int offsetId = 0;
        int retries = 0;

        while (true) {
            checkCancelled(listener);

            TLObject req;
            if (opts.topicId != 0) {
                TLRPC.TL_messages_getReplies r = new TLRPC.TL_messages_getReplies();
                r.peer = inputPeer;
                r.msg_id = (int) opts.topicId;
                r.offset_id = offsetId;
                r.limit = BATCH_LIMIT;
                req = r;
            } else {
                TLRPC.TL_messages_getHistory r = new TLRPC.TL_messages_getHistory();
                r.peer = inputPeer;
                r.offset_id = offsetId;
                r.limit = BATCH_LIMIT;
                req = r;
            }

            RequestResult res = sendRequestBlocking(opts.account, req, listener);
            checkCancelled(listener);

            if (res.error != null) {
                String errText = res.error.text != null ? res.error.text : ("Error " + res.error.code);
                if (errText.startsWith("FLOOD_WAIT_")) {
                    int waitSec = parseFloodWaitSeconds(errText);
                    sleepCancelable((waitSec + 1) * 1000L, listener);
                    continue;
                }
                if (retries < 2 && res.error.code >= 500) {
                    retries++;
                    sleepCancelable(1500L, listener);
                    continue;
                }
                throw new IOException(errText);
            }
            retries = 0;

            if (!(res.response instanceof TLRPC.messages_Messages)) {
                break;
            }
            TLRPC.messages_Messages messagesRes = (TLRPC.messages_Messages) res.response;
            if (messagesRes.users != null && !messagesRes.users.isEmpty()) {
                for (TLRPC.User u : messagesRes.users) {
                    if (u != null) {
                        localUsers.put(u.id, u);
                    }
                }
                mc.putUsers(messagesRes.users, false);
            }
            if (messagesRes.chats != null && !messagesRes.chats.isEmpty()) {
                for (TLRPC.Chat c : messagesRes.chats) {
                    if (c != null) {
                        localChats.put(c.id, c);
                    }
                }
                mc.putChats(messagesRes.chats, false);
            }

            if (messagesRes.messages == null || messagesRes.messages.isEmpty()) {
                break;
            }

            int lowestId = Integer.MAX_VALUE;
            int oldestDate = Integer.MAX_VALUE;
            boolean addedAny = false;

            for (TLRPC.Message tlMsg : messagesRes.messages) {
                if (tlMsg == null) {
                    continue;
                }
                if (tlMsg.id < lowestId) {
                    lowestId = tlMsg.id;
                }
                if (tlMsg.date > 0 && tlMsg.date < oldestDate) {
                    oldestDate = tlMsg.date;
                }
                if (opts.incremental && opts.minMessageId > 0 && tlMsg.id <= opts.minMessageId) {
                    continue;
                }
                if (opts.dateToSec > 0 && tlMsg.date > opts.dateToSec) {
                    continue;
                }
                if (opts.dateFromSec > 0 && tlMsg.date < opts.dateFromSec) {
                    continue;
                }
                if (seenIds.add(tlMsg.id)) {
                    MessageObject mo = new MessageObject(opts.account, tlMsg, localUsers, localChats, false, false);
                    outMessages.add(mo);
                    addedAny = true;
                }
            }

            report(listener, LocaleController.formatString(R.string.HelixArchiveFetching, outMessages.size()), 0, 0, true);

            if (opts.incremental && opts.minMessageId > 0 && lowestId != Integer.MAX_VALUE && lowestId <= opts.minMessageId) {
                break;
            }
            if (opts.dateFromSec > 0 && oldestDate != Integer.MAX_VALUE && oldestDate < opts.dateFromSec) {
                break;
            }
            if (lowestId == Integer.MAX_VALUE || lowestId == offsetId || (!addedAny && offsetId != 0 && lowestId >= offsetId)) {
                break;
            }
            offsetId = lowestId;
        }
    }

    private static RequestResult sendRequestBlocking(int account, TLObject req, ArchiveModels.ProgressListener listener) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<TLObject> respRef = new AtomicReference<>();
        AtomicReference<TLRPC.TL_error> errRef = new AtomicReference<>();

        int reqId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            respRef.set(response);
            errRef.set(error);
            latch.countDown();
        });

        try {
            while (!latch.await(400, TimeUnit.MILLISECONDS)) {
                if (listener != null && listener.isCancelled()) {
                    ConnectionsManager.getInstance(account).cancelRequest(reqId, true);
                    throw new CancellationException("Archive cancelled");
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            ConnectionsManager.getInstance(account).cancelRequest(reqId, true);
            throw new CancellationException("Archive interrupted");
        }

        return new RequestResult(respRef.get(), errRef.get());
    }

    private static void mergeDeletedAndEdits(
            ArchiveModels.ArchiveOptions opts,
            long selfUserId,
            MessagesController mc,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats,
            boolean usingSelected,
            Map<Integer, ArchiveModels.ArchivedMessage> archivedById,
            List<MediaTask> mediaTasks,
            ArchiveModels.ProgressListener listener
    ) {
        if (!usingSelected) {
            DeletedMessageDao deletedDao = AyuData.getDeletedMessageDao();
            if (deletedDao != null) {
                List<DeletedMessageFull> deletedList = deletedDao.getMessagesByDialog(opts.dialogId);
                if (deletedList != null) {
                    for (DeletedMessageFull full : deletedList) {
                        checkCancelled(listener);
                        if (full == null || full.message == null) {
                            continue;
                        }
                        DeletedMessage dm = full.message;
                        if (dm.userId != 0 && selfUserId != 0 && dm.userId != selfUserId) {
                            continue;
                        }
                        if (opts.topicId != 0 && dm.topicId != opts.topicId) {
                            continue;
                        }
                        if (opts.dateFromSec > 0 && dm.date < opts.dateFromSec) {
                            continue;
                        }
                        if (opts.dateToSec > 0 && dm.date > opts.dateToSec) {
                            continue;
                        }
                        if (archivedById.containsKey(dm.messageId)) {
                            continue;
                        }

                        ArchiveModels.ArchivedMessage am = convertDeletedMessage(dm, full.reactions, mc, localUsers, localChats);
                        archivedById.put(am.id, am);

                        if (!TextUtils.isEmpty(dm.mediaPath)) {
                            File mediaFile = new File(dm.mediaPath);
                            if (mediaFile.isFile() && mediaFile.length() > 0) {
                                String folder = folderForMediaType(am.mediaType);
                                if (isMediaTypeEnabled(opts, am.mediaType) && isWithinSizeLimit(opts, mediaFile.length())) {
                                    am.fileSize = mediaFile.length();
                                    mediaTasks.add(new MediaTask(am, null, mediaFile, folder, mediaFile.getName()));
                                }
                            }
                        }
                    }
                }
            }
        }

        EditedMessageDao editedDao = AyuData.getEditedMessageDao();
        if (editedDao != null) {
            for (ArchiveModels.ArchivedMessage am : archivedById.values()) {
                checkCancelled(listener);
                List<EditedMessage> revisions = editedDao.getAllRevisions(selfUserId, opts.dialogId, am.id);
                if (revisions != null && !revisions.isEmpty()) {
                    for (EditedMessage rev : revisions) {
                        if (rev == null) {
                            continue;
                        }
                        int revDate = rev.entityCreateDate > 0 ? rev.entityCreateDate : rev.date;
                        am.editRevisions.add(new ArchiveModels.EditRevision(revDate, rev.text != null ? rev.text : ""));
                    }
                    Collections.sort(am.editRevisions, Comparator.comparingInt(r -> r.date));
                }
            }
        }
    }

    private static ArchiveModels.ArchivedMessage convertMessageObject(
            ArchiveModels.ArchiveOptions opts,
            MessagesController mc,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats,
            MessageObject msgObj
    ) {
        TLRPC.Message owner = msgObj.messageOwner;
        ArchiveModels.ArchivedMessage am = new ArchiveModels.ArchivedMessage();
        am.id = msgObj.getId();
        am.date = owner.date;
        am.editDate = owner.edit_date;

        long senderId = msgObj.getSenderId();
        if (senderId == 0 && owner.from_id != null) {
            senderId = MessageObject.getPeerId(owner.from_id);
        }
        if (senderId == 0) {
            senderId = opts.dialogId;
        }
        am.senderId = senderId;
        am.senderName = resolveSenderName(mc, localUsers, localChats, senderId, owner.post_author);

        CharSequence content = msgObj.caption != null ? msgObj.caption : msgObj.messageText;
        String text = content != null ? content.toString() : (owner.message != null ? owner.message : "");

        if (owner.reply_to != null && owner.reply_to.reply_to_msg_id > 0) {
            am.replyToMsgId = owner.reply_to.reply_to_msg_id;
            if (!TextUtils.isEmpty(owner.reply_to.quote_text)) {
                am.replyPreview = truncatePreview(owner.reply_to.quote_text);
            }
        }

        if (owner.fwd_from != null) {
            am.forwardedFrom = resolveForwardName(mc, localUsers, localChats, owner.fwd_from);
        }

        // Handle non-file media text annotations
        if (owner.media instanceof TLRPC.TL_messageMediaPoll) {
            am.mediaType = "poll";
            TLRPC.TL_messageMediaPoll pollMedia = (TLRPC.TL_messageMediaPoll) owner.media;
            if (pollMedia.poll != null && pollMedia.poll.question != null && !TextUtils.isEmpty(pollMedia.poll.question.text)) {
                String q = "Poll: " + pollMedia.poll.question.text;
                text = TextUtils.isEmpty(text) ? q : (text + "\n" + q);
            }
        } else if (owner.media instanceof TLRPC.TL_messageMediaGeo || owner.media instanceof TLRPC.TL_messageMediaGeoLive || owner.media instanceof TLRPC.TL_messageMediaVenue) {
            am.mediaType = "location";
            if (owner.media.geo != null) {
                String loc = String.format(Locale.US, "Location: %.6f, %.6f", owner.media.geo.lat, owner.media.geo._long);
                if (!TextUtils.isEmpty(owner.media.title)) {
                    loc = owner.media.title + " (" + loc + ")";
                }
                text = TextUtils.isEmpty(text) ? loc : (text + "\n" + loc);
            }
        } else if (owner.media instanceof TLRPC.TL_messageMediaContact) {
            am.mediaType = "contact";
            String contactName = ContactsController.formatName(owner.media.first_name, owner.media.last_name);
            String contactLine = "Contact: " + contactName + (!TextUtils.isEmpty(owner.media.phone_number) ? " (" + owner.media.phone_number + ")" : "");
            text = TextUtils.isEmpty(text) ? contactLine : (text + "\n" + contactLine);
        } else {
            am.mediaType = classifyMediaType(msgObj);
        }

        am.text = text;

        if (owner.reactions != null && owner.reactions.results != null) {
            for (TLRPC.ReactionCount rc : owner.reactions.results) {
                if (rc == null || rc.reaction == null) {
                    continue;
                }
                if (rc.reaction instanceof TLRPC.TL_reactionEmoji) {
                    String emo = ((TLRPC.TL_reactionEmoji) rc.reaction).emoticon;
                    if (!TextUtils.isEmpty(emo)) {
                        am.reactions.add(emo + " " + rc.count);
                    }
                } else if (rc.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                    am.reactions.add("⭐ " + rc.count);
                }
            }
        }

        return am;
    }

    private static ArchiveModels.ArchivedMessage convertDeletedMessage(
            DeletedMessage dm,
            List<DeletedMessageReaction> reactions,
            MessagesController mc,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats
    ) {
        ArchiveModels.ArchivedMessage am = new ArchiveModels.ArchivedMessage();
        am.id = dm.messageId;
        am.date = dm.date;
        am.editDate = dm.editDate;
        am.senderId = dm.fromId != 0 ? dm.fromId : dm.dialogId;
        am.senderName = resolveSenderName(mc, localUsers, localChats, am.senderId, null);
        am.text = dm.text != null ? dm.text : "";
        am.replyToMsgId = dm.replyMessageId;
        if (!TextUtils.isEmpty(dm.replyQuoteText)) {
            am.replyPreview = truncatePreview(dm.replyQuoteText);
        }
        if ((dm.flags & 4) != 0) {
            if (dm.fwdFromId != 0) {
                am.forwardedFrom = resolveSenderName(mc, localUsers, localChats, dm.fwdFromId, dm.fwdPostAuthor);
            } else if (!TextUtils.isEmpty(dm.fwdName)) {
                am.forwardedFrom = dm.fwdName;
            }
        }
        am.deletedLocally = true;
        am.mediaMime = dm.mimeType;
        am.mediaType = classifyAyuMediaType(dm.documentType, dm.mimeType, dm.mediaPath);

        if (reactions != null) {
            for (DeletedMessageReaction r : reactions) {
                if (r == null) {
                    continue;
                }
                String label = !TextUtils.isEmpty(r.emoticon) ? r.emoticon : (r.isCustom ? "⭐" : "");
                if (!label.isEmpty()) {
                    am.reactions.add(label + " " + Math.max(1, r.count));
                }
            }
        }
        return am;
    }

    private static String classifyMediaType(MessageObject msgObj) {
        if (msgObj.isPhoto()) {
            return "photo";
        }
        if (msgObj.isRoundVideo()) {
            return "round";
        }
        if (msgObj.isVoice()) {
            return "voice";
        }
        if (msgObj.isSticker() || msgObj.isAnimatedSticker()) {
            return "sticker";
        }
        if (msgObj.isGif() || msgObj.isNewGif()) {
            return "gif";
        }
        if (msgObj.isVideo()) {
            return "video";
        }
        if (msgObj.isMusic()) {
            return "audio";
        }
        if (msgObj.getDocument() != null) {
            return "file";
        }
        return null;
    }

    private static String classifyAyuMediaType(int documentType, String mime, String mediaPath) {
        if (documentType == AyuConstants.DOCUMENT_TYPE_NONE && TextUtils.isEmpty(mediaPath)) {
            return null;
        }
        if (documentType == AyuConstants.DOCUMENT_TYPE_PHOTO) {
            return "photo";
        }
        if (documentType == AyuConstants.DOCUMENT_TYPE_STICKER) {
            return "sticker";
        }
        if (!TextUtils.isEmpty(mime)) {
            String lower = mime.toLowerCase(Locale.US);
            if (lower.startsWith("image/")) {
                return lower.contains("webp") ? "sticker" : "photo";
            }
            if (lower.startsWith("video/")) {
                return "video";
            }
            if (lower.equals("audio/ogg") || lower.contains("opus")) {
                return "voice";
            }
            if (lower.startsWith("audio/")) {
                return "audio";
            }
        }
        if (!TextUtils.isEmpty(mediaPath)) {
            String lower = mediaPath.toLowerCase(Locale.US);
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")) return "photo";
            if (lower.endsWith(".webp") || lower.endsWith(".tgs")) return "sticker";
            if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".mkv")) return "video";
            if (lower.endsWith(".ogg") || lower.endsWith(".oga")) return "voice";
            return "file";
        }
        return documentType == AyuConstants.DOCUMENT_TYPE_FILE ? "file" : null;
    }

    private static MediaTask prepareMediaTask(ArchiveModels.ArchiveOptions opts, MessageObject msgObj, ArchiveModels.ArchivedMessage am) {
        if (TextUtils.isEmpty(am.mediaType)) {
            return null;
        }
        if (!msgObj.isPhoto() && msgObj.getDocument() == null) {
            return null;
        }

        long size = 0L;
        String mime = null;
        String preferredName = null;

        if (msgObj.isPhoto() && msgObj.photoThumbs != null && !msgObj.photoThumbs.isEmpty()) {
            TLRPC.PhotoSize photoSize = FileLoader.getClosestPhotoSizeWithSize(msgObj.photoThumbs, AndroidUtilities.getPhotoSize());
            if (photoSize != null) {
                size = photoSize.size;
            }
            mime = "image/jpeg";
            preferredName = "msg_" + am.id + ".jpg";
        } else if (msgObj.getDocument() != null) {
            TLRPC.Document doc = msgObj.getDocument();
            size = doc.size;
            mime = doc.mime_type;
            preferredName = FileLoader.getDocumentFileName(doc);
            if (TextUtils.isEmpty(preferredName)) {
                preferredName = msgObj.getDocumentName();
            }
        }

        am.fileSize = Math.max(0L, size);
        am.mediaMime = mime;

        if (!isMediaTypeEnabled(opts, am.mediaType)) {
            return null;
        }
        if (!isWithinSizeLimit(opts, am.fileSize)) {
            return null;
        }

        return new MediaTask(am, msgObj, null, folderForMediaType(am.mediaType), preferredName);
    }

    private static boolean isMediaTypeEnabled(ArchiveModels.ArchiveOptions opts, String mediaType) {
        if (TextUtils.isEmpty(mediaType)) {
            return false;
        }
        switch (mediaType) {
            case "photo":
                return opts.includePhotos;
            case "video":
                return opts.includeVideos;
            case "round":
                return opts.includeRounds;
            case "voice":
                return opts.includeVoices;
            case "sticker":
            case "gif":
                return opts.includeStickers;
            case "file":
            case "audio":
                return opts.includeFiles;
            default:
                return false;
        }
    }

    private static boolean isWithinSizeLimit(ArchiveModels.ArchiveOptions opts, long sizeBytes) {
        if (opts.maxFileMb <= 0 || sizeBytes <= 0) {
            return true;
        }
        return sizeBytes <= (long) opts.maxFileMb * 1024L * 1024L;
    }

    private static String folderForMediaType(String mediaType) {
        if (mediaType == null) {
            return "media/files";
        }
        switch (mediaType) {
            case "photo":
                return "media/photos";
            case "video":
                return "media/videos";
            case "round":
                return "media/rounds";
            case "voice":
                return "media/voices";
            case "sticker":
            case "gif":
                return "media/stickers";
            default:
                return "media/files";
        }
    }

    private static File resolveOrDownloadMedia(int account, MediaTask task) {
        if (task.existingFile != null && task.existingFile.isFile() && task.existingFile.length() > 0) {
            return task.existingFile;
        }
        MessageObject msgObj = task.msgObj;
        if (msgObj == null) {
            return null;
        }
        try {
            String cachedPath = MessageHelper.getPathToMessage(msgObj);
            if (account == UserConfig.selectedAccount && !TextUtils.isEmpty(cachedPath)) {
                File f = new File(cachedPath);
                if (f.isFile() && f.length() > 0) {
                    return f;
                }
            }
            if (msgObj.messageOwner != null) {
                File local = FileLoader.getInstance(account).getPathToMessage(msgObj.messageOwner);
                if (local != null && local.isFile() && local.length() > 0) {
                    return local;
                }
            }
            File ttlResolved = TtlMediaSaver.resolveDecryptedMediaFile(account, msgObj);
            if (ttlResolved != null && ttlResolved.isFile() && ttlResolved.length() > 0) {
                return ttlResolved;
            }
            return SmartForwardHelper.downloadMessageBlocking(account, msgObj);
        } catch (Throwable t) {
            FileLog.e("HelixArchive media resolve error", t);
            return null;
        }
    }

    private static void populateReplyPreviews(List<ArchiveModels.ArchivedMessage> messages) {
        SparseArray<ArchiveModels.ArchivedMessage> byId = new SparseArray<>(messages.size());
        for (ArchiveModels.ArchivedMessage m : messages) {
            byId.put(m.id, m);
        }
        for (ArchiveModels.ArchivedMessage m : messages) {
            if (m.replyToMsgId > 0 && TextUtils.isEmpty(m.replyPreview)) {
                ArchiveModels.ArchivedMessage target = byId.get(m.replyToMsgId);
                if (target != null) {
                    if (!TextUtils.isEmpty(target.text)) {
                        m.replyPreview = truncatePreview(target.text);
                    } else if (!TextUtils.isEmpty(target.mediaType)) {
                        m.replyPreview = "[" + target.mediaType + "]";
                    }
                }
            }
        }
    }

    private static String truncatePreview(String s) {
        if (s == null) {
            return "";
        }
        String singleLine = s.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.length() <= 80) {
            return singleLine;
        }
        return singleLine.substring(0, 77) + "...";
    }

    private static String resolveSenderName(
            MessagesController mc,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats,
            long senderId,
            String postAuthor
    ) {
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
        if (!TextUtils.isEmpty(postAuthor)) {
            if (!TextUtils.isEmpty(name)) {
                name = name + " (" + postAuthor + ")";
            } else {
                name = postAuthor;
            }
        }
        if (TextUtils.isEmpty(name)) {
            return senderId != 0 ? "ID " + senderId : "Unknown";
        }
        return name;
    }

    private static String resolveForwardName(
            MessagesController mc,
            HashMap<Long, TLRPC.User> localUsers,
            HashMap<Long, TLRPC.Chat> localChats,
            TLRPC.MessageFwdHeader fwd
    ) {
        if (fwd.from_id != null) {
            long fid = MessageObject.getPeerId(fwd.from_id);
            if (fid != 0) {
                return resolveSenderName(mc, localUsers, localChats, fid, fwd.post_author);
            }
        }
        if (!TextUtils.isEmpty(fwd.from_name)) {
            return fwd.from_name;
        }
        if (!TextUtils.isEmpty(fwd.saved_from_name)) {
            return fwd.saved_from_name;
        }
        return "Forwarded";
    }

    private static String resolveChatTitle(ArchiveModels.ArchiveOptions opts, MessagesController mc) {
        if (!TextUtils.isEmpty(opts.chatTitle)) {
            return opts.chatTitle.trim();
        }
        if (opts.dialogId > 0) {
            TLRPC.User u = mc.getUser(opts.dialogId);
            if (u != null) {
                return UserObject.getUserName(u);
            }
        } else if (opts.dialogId < 0) {
            TLRPC.Chat c = mc.getChat(-opts.dialogId);
            if (c != null && !TextUtils.isEmpty(c.title)) {
                return c.title;
            }
        }
        return "Chat_" + opts.dialogId;
    }

    private static String buildUniqueMediaZipPath(
            String folder,
            String preferredName,
            String actualFileName,
            int msgId,
            String mime,
            Set<String> usedPaths
    ) {
        String rawName = !TextUtils.isEmpty(preferredName) ? preferredName : actualFileName;
        if (TextUtils.isEmpty(rawName)) {
            rawName = "msg_" + msgId + guessExtension(mime);
        }
        String sanitized = sanitizeFileName(rawName, "msg_" + msgId);
        if (!sanitized.contains(".")) {
            sanitized = sanitized + guessExtension(mime);
        }
        String candidate = folder + "/msg_" + msgId + "_" + sanitized;
        if (usedPaths.add(candidate)) {
            return candidate;
        }
        int dot = candidate.lastIndexOf('.');
        String base = dot > 0 ? candidate.substring(0, dot) : candidate;
        String ext = dot > 0 ? candidate.substring(dot) : "";
        int idx = 2;
        while (true) {
            String next = base + "_" + idx + ext;
            if (usedPaths.add(next)) {
                return next;
            }
            idx++;
        }
    }

    private static String guessExtension(String mime) {
        if (TextUtils.isEmpty(mime)) {
            return "";
        }
        String m = mime.toLowerCase(Locale.US);
        if (m.contains("jpeg") || m.contains("jpg")) return ".jpg";
        if (m.contains("png")) return ".png";
        if (m.contains("webp")) return ".webp";
        if (m.contains("gif")) return ".gif";
        if (m.contains("mp4")) return ".mp4";
        if (m.contains("webm")) return ".webm";
        if (m.contains("ogg") || m.contains("opus")) return ".ogg";
        if (m.contains("mpeg") || m.contains("mp3")) return ".mp3";
        if (m.contains("pdf")) return ".pdf";
        if (m.contains("tgsticker")) return ".tgs";
        return "";
    }

    private static String sanitizeFileName(String raw, String fallback) {
        if (TextUtils.isEmpty(raw)) {
            return fallback;
        }
        String cleaned = raw.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_").trim();
        while (cleaned.startsWith(".")) {
            cleaned = cleaned.substring(1);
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
        return cleaned.isEmpty() ? fallback : cleaned;
    }

    private static void copyToPublicDownloads(Context context, File localZipFile, String zipFileName) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentResolver resolver = context.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, zipFileName);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/zip");
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + File.separator + "HelixGram" + File.separator + "Archives" + File.separator);
                Uri uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
                if (uri != null) {
                    try (InputStream in = new BufferedInputStream(new FileInputStream(localZipFile), COPY_BUFFER_SIZE);
                         OutputStream out = resolver.openOutputStream(uri)) {
                        if (out != null) {
                            copyStream(in, out);
                            return;
                        }
                    } catch (Exception e) {
                        try {
                            resolver.delete(uri, null, null);
                        } catch (Exception ignored) {
                        }
                        throw e;
                    }
                }
            } catch (Throwable t) {
                FileLog.e("HelixArchive MediaStore copy failed", t);
            }
        } else {
            try {
                File downloadsDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HelixGram/Archives");
                if (!downloadsDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    downloadsDir.mkdirs();
                }
                File dest = new File(downloadsDir, zipFileName);
                try (InputStream in = new BufferedInputStream(new FileInputStream(localZipFile), COPY_BUFFER_SIZE);
                     OutputStream out = new BufferedOutputStream(new FileOutputStream(dest), COPY_BUFFER_SIZE)) {
                    copyStream(in, out);
                }
            } catch (Throwable t) {
                FileLog.e("HelixArchive public Downloads copy failed", t);
            }
        }
    }

    private static void copyStream(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[COPY_BUFFER_SIZE];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        out.flush();
    }

    private static int parseFloodWaitSeconds(String errText) {
        try {
            String num = errText.substring("FLOOD_WAIT_".length()).trim();
            return Math.max(1, Integer.parseInt(num));
        } catch (Exception ignored) {
            return 5;
        }
    }

    private static void sleepCancelable(long millis, ArchiveModels.ProgressListener listener) {
        long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            checkCancelled(listener);
            long remaining = deadline - System.currentTimeMillis();
            try {
                Thread.sleep(Math.min(250L, Math.max(1L, remaining)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Archive interrupted");
            }
        }
    }

    private static void checkCancelled(ArchiveModels.ProgressListener listener) {
        if (listener != null && listener.isCancelled()) {
            throw new CancellationException("Archive cancelled");
        }
    }

    private static void report(ArchiveModels.ProgressListener listener, String status, int current, int total, boolean indeterminate) {
        if (listener != null) {
            listener.onStatus(status, current, total, indeterminate);
        }
    }

    private static final class RequestResult {
        final TLObject response;
        final TLRPC.TL_error error;

        RequestResult(TLObject response, TLRPC.TL_error error) {
            this.response = response;
            this.error = error;
        }
    }

    private static final class MediaTask {
        final ArchiveModels.ArchivedMessage archived;
        final MessageObject msgObj;
        final File existingFile;
        final String folder;
        final String preferredName;

        MediaTask(ArchiveModels.ArchivedMessage archived, MessageObject msgObj, File existingFile, String folder, String preferredName) {
            this.archived = archived;
            this.msgObj = msgObj;
            this.existingFile = existingFile;
            this.folder = folder;
            this.preferredName = preferredName;
        }
    }

    private static final class ZipFileEntry {
        final String zipPath;
        final File file;

        ZipFileEntry(String zipPath, File file) {
            this.zipPath = zipPath;
            this.file = file;
        }
    }
}
