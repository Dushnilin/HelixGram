package app.helixgram.archive;

import org.telegram.messenger.MessageObject;

import java.util.ArrayList;
import java.util.List;

public final class ArchiveModels {

    private ArchiveModels() {
    }

    public static class ArchiveOptions {
        public int account;
        public long dialogId;
        public long topicId;
        public String chatTitle;
        public ArrayList<MessageObject> selectedMessages;
        public int dateFromSec;
        public int dateToSec;
        public boolean includePhotos = true;
        public boolean includeVideos = true;
        public boolean includeRounds = true;
        public boolean includeVoices = true;
        public boolean includeFiles = true;
        public boolean includeStickers = false;
        public int maxFileMb = 50;
        public boolean formatHtml = true;
        public boolean formatJson = true;
        public boolean formatMarkdown = false;
        public boolean includeDeletedAndEdits = true;
        public boolean incremental = false;
        public int minMessageId = 0;
        public String customFileName;
        public String password;
    }

    public static class EditRevision {
        public int date;
        public String text;

        public EditRevision() {
        }

        public EditRevision(int date, String text) {
            this.date = date;
            this.text = text;
        }
    }

    public static class ArchivedMessage {
        public int id;
        public int date;
        public int editDate;
        public long senderId;
        public String senderName;
        public String text;
        public int replyToMsgId;
        public String replyPreview;
        public String forwardedFrom;
        public String mediaType;
        public String mediaRelativePath;
        public String mediaMime;
        public long fileSize;
        public boolean deletedLocally;
        public List<EditRevision> editRevisions = new ArrayList<>();
        public List<String> reactions = new ArrayList<>();
    }

    public interface ProgressListener {
        void onStatus(String status, int current, int total, boolean indeterminate);

        boolean isCancelled();
    }
}
