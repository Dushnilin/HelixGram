package app.helixgram.ai;

import android.text.TextUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import app.helixgram.HelixConfig;
import tw.nekomimi.nekogram.llm.LlmConfig;

public final class VoiceSummaryHelper {

    private static final String SUMMARY_MARKER = "\n\n✦";
    private static final Set<String> IN_FLIGHT = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private VoiceSummaryHelper() {
    }

    public static void maybeSummarizeVoice(int account, MessageObject messageObject, String transcription) {
        HelixConfig.ensureLoaded();
        if (!HelixConfig.aiVoiceSummaryEnabled.Bool()) {
            return;
        }
        if (messageObject == null || messageObject.messageOwner == null) {
            return;
        }
        if (TextUtils.isEmpty(transcription) || transcription.trim().isEmpty()) {
            return;
        }
        if (!LlmConfig.INSTANCE.isLLMTranslatorAvailable()) {
            return;
        }
        if (transcription.contains(SUMMARY_MARKER)) {
            return;
        }
        if (messageObject.getDuration() < 60 && transcription.length() < 400) {
            return;
        }

        String key = account + ":" + messageObject.getDialogId() + ":" + messageObject.getId();
        if (!IN_FLIGHT.add(key)) {
            return;
        }

        String systemPrompt = "Extract 2 to 3 concise bullet-point key takeaways from this voice message transcription. "
                + "Write in the exact same language as the transcription. "
                + "Use short bullet points starting with '• '. "
                + "Return only the bullet points with no intro or closing remarks.";

        HelixAiClient.completeAsync(systemPrompt, transcription, (summary, error) -> {
            IN_FLIGHT.remove(key);
            if (!TextUtils.isEmpty(error) || TextUtils.isEmpty(summary)) {
                return;
            }
            if (messageObject.messageOwner == null) {
                return;
            }
            String current = messageObject.messageOwner.voiceTranscription;
            if (!TextUtils.isEmpty(current) && current.contains(SUMMARY_MARKER)) {
                return;
            }

            String updatedText = transcription
                    + "\n\n✦ " + LocaleController.getString(R.string.HelixAiVoiceSummaryLabel)
                    + ":\n" + summary.trim();

            messageObject.messageOwner.voiceTranscription = updatedText;
            messageObject.messageOwner.voiceTranscriptionWords = null;

            MessagesStorage.getInstance(account).updateMessageVoiceTranscription(
                    messageObject.getDialogId(),
                    messageObject.getId(),
                    updatedText,
                    messageObject.messageOwner
            );

            NotificationCenter.getInstance(account).postNotificationName(
                    NotificationCenter.voiceTranscriptionUpdate,
                    messageObject,
                    messageObject.messageOwner.voiceTranscriptionId,
                    updatedText,
                    Boolean.TRUE,
                    Boolean.TRUE
            );
        });
    }
}
