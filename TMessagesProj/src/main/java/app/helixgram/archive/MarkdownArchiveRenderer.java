package app.helixgram.archive;

import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class MarkdownArchiveRenderer {

    private MarkdownArchiveRenderer() {
    }

    public static byte[] render(String chatTitle, long dialogId, List<ArchiveModels.ArchivedMessage> messages) {
        String safeTitle = chatTitle != null && !chatTitle.trim().isEmpty() ? chatTitle.trim() : ("Chat " + dialogId);
        SimpleDateFormat dateFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.US);
        SimpleDateFormat fullFmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);

        int count = messages != null ? messages.size() : 0;
        StringBuilder sb = new StringBuilder(Math.max(2048, count * 192));
        sb.append("# ").append(safeTitle).append("\n\n");
        sb.append("- Dialog ID: `").append(dialogId).append("`\n");
        sb.append("- Exported: ").append(fullFmt.format(new Date())).append("\n");
        sb.append("- Messages: ").append(count).append("\n\n");

        String lastDate = "";
        if (messages != null) {
            for (ArchiveModels.ArchivedMessage msg : messages) {
                if (msg == null) {
                    continue;
                }
                long millis = (long) msg.date * 1000L;
                String dayKey = msg.date > 0 ? dateFmt.format(new Date(millis)) : "Unknown date";
                String timeStr = msg.date > 0 ? timeFmt.format(new Date(millis)) : "--:--";

                if (!dayKey.equals(lastDate)) {
                    lastDate = dayKey;
                    sb.append("## ").append(dayKey).append("\n\n");
                }

                String sender = msg.senderName != null && !msg.senderName.trim().isEmpty()
                        ? msg.senderName.trim()
                        : (msg.senderId != 0 ? "ID " + msg.senderId : "Unknown");

                sb.append("[").append(timeStr).append("] **").append(sender).append("**");
                sb.append(" (`#").append(msg.id).append("`)");
                if (msg.deletedLocally) {
                    sb.append(" `[deleted]`");
                }
                if (msg.editDate > 0 || (msg.editRevisions != null && !msg.editRevisions.isEmpty())) {
                    sb.append(" `[edited]`");
                }
                if (msg.forwardedFrom != null && !msg.forwardedFrom.isEmpty()) {
                    sb.append(" *(fwd: ").append(msg.forwardedFrom).append(")*");
                }
                if (msg.replyToMsgId > 0) {
                    String preview = msg.replyPreview != null && !msg.replyPreview.isEmpty()
                            ? msg.replyPreview
                            : ("#" + msg.replyToMsgId);
                    sb.append(" *(reply to #").append(msg.replyToMsgId).append(": ").append(preview).append(")*");
                }
                sb.append(":");

                if (msg.text != null && !msg.text.isEmpty()) {
                    String singleLineSafe = msg.text.replace("\r\n", "\n").replace("\n", "\n  ");
                    sb.append(" ").append(singleLineSafe);
                }

                if (msg.mediaRelativePath != null && !msg.mediaRelativePath.isEmpty()) {
                    String label = msg.mediaType != null && !msg.mediaType.isEmpty() ? msg.mediaType : "media";
                    sb.append(" [").append(label).append(": ").append(msg.mediaRelativePath).append("]");
                } else if (msg.mediaType != null && !msg.mediaType.isEmpty()) {
                    sb.append(" [").append(msg.mediaType).append("]");
                }

                if (msg.reactions != null && !msg.reactions.isEmpty()) {
                    sb.append(" {reactions: ").append(String.join(", ", msg.reactions)).append("}");
                }
                sb.append("\n");

                if (msg.editRevisions != null && !msg.editRevisions.isEmpty()) {
                    for (ArchiveModels.EditRevision rev : msg.editRevisions) {
                        if (rev == null) {
                            continue;
                        }
                        String revTime = rev.date > 0 ? fullFmt.format(new Date((long) rev.date * 1000L)) : "";
                        String revText = rev.text != null ? rev.text.replace("\r\n", " ").replace("\n", " ") : "";
                        sb.append("  - edit history (").append(revTime).append("): ").append(revText).append("\n");
                    }
                }
            }
        }

        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }
}
