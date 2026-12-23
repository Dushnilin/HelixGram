package app.helixgram.voice;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import app.helixgram.HelixConfig;

@OptIn(markerClass = UnstableApi.class)
public final class SkipSilenceController {

    private static final Object LOCK = new Object();
    private static final Set<SilenceSkippingAudioProcessor> PROCESSORS =
            Collections.newSetFromMap(new WeakHashMap<>());

    private SkipSilenceController() {
    }

    public static SilenceSkippingAudioProcessor createProcessor() {
        boolean enabled = isEnabled();
        SilenceSkippingAudioProcessor processor = new SilenceSkippingAudioProcessor();
        processor.setEnabled(enabled);
        synchronized (LOCK) {
            PROCESSORS.add(processor);
        }
        return processor;
    }

    public static boolean isEnabled() {
        HelixConfig.ensureLoaded();
        return HelixConfig.skipSilenceEnabled.Bool();
    }

    public static void setEnabled(boolean enabled) {
        HelixConfig.ensureLoaded();
        HelixConfig.skipSilenceEnabled.setConfigBool(enabled);
        synchronized (LOCK) {
            for (SilenceSkippingAudioProcessor processor : PROCESSORS) {
                if (processor != null) {
                    try {
                        processor.setEnabled(enabled);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    public static boolean toggle() {
        boolean next = !isEnabled();
        setEnabled(next);
        return next;
    }
}
