package app.helixgram.ai;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;

import tw.nekomimi.nekogram.llm.LlmConfig;
import tw.nekomimi.nekogram.llm.net.LlmResponse;
import tw.nekomimi.nekogram.llm.net.OpenAICompatClient;
import tw.nekomimi.nekogram.llm.net.VertexGeminiClient;
import tw.nekomimi.nekogram.llm.preset.PresetRegistry;
import xyz.nextalone.nagram.NaConfig;

public final class HelixAiClient {

    private HelixAiClient() {
    }

    public static boolean isConfigured() {
        int preset = NaConfig.INSTANCE.getLlmProviderPreset().Int();
        String baseUrl = LlmConfig.INSTANCE.getEffectiveBaseUrl(preset);
        String model = LlmConfig.INSTANCE.getEffectiveModelName(preset);
        String apiKey = LlmConfig.INSTANCE.getFirstApiKey(preset);
        return !isBlank(apiKey) && !isBlank(baseUrl) && !isBlank(model);
    }

    public static void completeAsync(
            String systemPrompt,
            String userPrompt,
            Utilities.Callback2<String, String> callback
    ) {
        if (callback == null) {
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            int preset = NaConfig.INSTANCE.getLlmProviderPreset().Int();
            String baseUrl = LlmConfig.INSTANCE.getEffectiveBaseUrl(preset);
            String model = LlmConfig.INSTANCE.getEffectiveModelName(preset);
            String apiKey = LlmConfig.INSTANCE.getFirstApiKey(preset);

            if (isBlank(apiKey) || isBlank(baseUrl) || isBlank(model)) {
                String notConfigured = LocaleController.getString(R.string.HelixAiNotConfigured);
                AndroidUtilities.runOnUIThread(() -> callback.run(null, notConfigured));
                return;
            }

            try {
                JSONArray messages = new JSONArray();
                if (!isBlank(systemPrompt)) {
                    messages.put(new JSONObject()
                            .put("role", "system")
                            .put("content", systemPrompt));
                }
                messages.put(new JSONObject()
                        .put("role", "user")
                        .put("content", userPrompt != null ? userPrompt : ""));

                LlmResponse<String> response = preset == PresetRegistry.GOOGLE_AGENT_PLATFORM
                        ? VertexGeminiClient.generateContent(baseUrl, apiKey, model, messages)
                        : OpenAICompatClient.chatCompletions(baseUrl, apiKey, model, messages);

                if (response != null && response.isSuccess() && !isBlank(response.data())) {
                    String result = response.data().trim();
                    AndroidUtilities.runOnUIThread(() -> callback.run(result, null));
                } else {
                    String rawError = response != null && !isBlank(response.error())
                            ? response.error().trim()
                            : "Empty response";
                    String formattedError = LocaleController.formatString(R.string.HelixAiRequestFailed, rawError);
                    AndroidUtilities.runOnUIThread(() -> callback.run(null, formattedError));
                }
            } catch (Exception e) {
                FileLog.e("HelixAiClient error", e);
                String msg = !TextUtils.isEmpty(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
                String formattedError = LocaleController.formatString(R.string.HelixAiRequestFailed, msg);
                AndroidUtilities.runOnUIThread(() -> callback.run(null, formattedError));
            }
        });
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
