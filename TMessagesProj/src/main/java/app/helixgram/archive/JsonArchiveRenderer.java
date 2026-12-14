package app.helixgram.archive;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public final class JsonArchiveRenderer {

    private JsonArchiveRenderer() {
    }

    public static byte[] render(String chatTitle, long dialogId, List<ArchiveModels.ArchivedMessage> messages) {
        SimpleDateFormat isoFmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        isoFmt.setTimeZone(TimeZone.getTimeZone("UTC"));

        JSONObject root = new JSONObject();
        try {
            root.put("app", "HelixGram");
            root.put("chat_title", chatTitle != null ? chatTitle : "");
            root.put("dialog_id", dialogId);
            root.put("exported_at", isoFmt.format(new Date()));
            root.put("message_count", messages != null ? messages.size() : 0);

            JSONArray arr = new JSONArray();
            if (messages != null) {
                for (ArchiveModels.ArchivedMessage msg : messages) {
                    if (msg == null) {
                        continue;
                    }
                    JSONObject obj = new JSONObject();
                    obj.put("id", msg.id);
                    obj.put("date", msg.date);
                    obj.put("date_iso", msg.date > 0 ? isoFmt.format(new Date((long) msg.date * 1000L)) : JSONObject.NULL);
                    obj.put("edit_date", msg.editDate);
                    obj.put("sender_id", msg.senderId);
                    obj.put("sender_name", msg.senderName != null ? msg.senderName : "");
                    obj.put("text", msg.text != null ? msg.text : "");
                    if (msg.replyToMsgId > 0) {
                        obj.put("reply_to_msg_id", msg.replyToMsgId);
                        if (msg.replyPreview != null && !msg.replyPreview.isEmpty()) {
                            obj.put("reply_preview", msg.replyPreview);
                        }
                    }
                    if (msg.forwardedFrom != null && !msg.forwardedFrom.isEmpty()) {
                        obj.put("forwarded_from", msg.forwardedFrom);
                    }
                    if (msg.mediaType != null && !msg.mediaType.isEmpty()) {
                        obj.put("media_type", msg.mediaType);
                    }
                    if (msg.mediaRelativePath != null && !msg.mediaRelativePath.isEmpty()) {
                        obj.put("media_path", msg.mediaRelativePath);
                    }
                    if (msg.mediaMime != null && !msg.mediaMime.isEmpty()) {
                        obj.put("media_mime", msg.mediaMime);
                    }
                    if (msg.fileSize > 0) {
                        obj.put("file_size", msg.fileSize);
                    }
                    obj.put("deleted_locally", msg.deletedLocally);

                    if (msg.editRevisions != null && !msg.editRevisions.isEmpty()) {
                        JSONArray revs = new JSONArray();
                        for (ArchiveModels.EditRevision rev : msg.editRevisions) {
                            if (rev == null) {
                                continue;
                            }
                            JSONObject revObj = new JSONObject();
                            revObj.put("date", rev.date);
                            revObj.put("date_iso", rev.date > 0 ? isoFmt.format(new Date((long) rev.date * 1000L)) : JSONObject.NULL);
                            revObj.put("text", rev.text != null ? rev.text : "");
                            revs.put(revObj);
                        }
                        obj.put("edit_revisions", revs);
                    }

                    if (msg.reactions != null && !msg.reactions.isEmpty()) {
                        JSONArray reacts = new JSONArray();
                        for (String r : msg.reactions) {
                            if (r != null && !r.isEmpty()) {
                                reacts.put(r);
                            }
                        }
                        obj.put("reactions", reacts);
                    }

                    arr.put(obj);
                }
            }
            root.put("messages", arr);
            return root.toString(2).getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            throw new IllegalStateException("Failed to serialize JSON archive", e);
        }
    }
}
