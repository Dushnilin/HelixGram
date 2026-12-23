package app.helixgram.media;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.text.TextUtils;
import android.widget.Toast;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RoundVoiceConverter {

    private static final int ROUND_SIZE_PX = 384;
    private static final int ROUND_BITRATE = 1_000_000;
    private static final int ROUND_FRAMERATE = 30;
    private static final long MAX_ROUND_DURATION_US = 60_000_000L;

    private static final int OPUS_SAMPLE_RATE = 48_000;
    private static final int OPUS_FRAME_SAMPLES = 960;
    private static final int OPUS_FRAME_BYTES = OPUS_FRAME_SAMPLES * 2;
    private static final int WAVEFORM_BINS = 100;
    private static final int WAVEFORM_BYTES = 63;

    // Native startRecord/writeFrame/stopRecord in MediaController share global C state.
    private static final Object OPUS_NATIVE_LOCK = new Object();
    private static Method startRecordMethod;
    private static Method writeFrameMethod;
    private static Method stopRecordMethod;

    private RoundVoiceConverter() {
    }

    public static void sendVideoAsRoundMessage(
            BaseFragment fragment,
            int account,
            long dialogId,
            long topicId,
            MessageObject replyTo,
            String videoPath
    ) {
        if (fragment == null || fragment.getParentActivity() == null || TextUtils.isEmpty(videoPath)) {
            return;
        }
        File source = new File(videoPath);
        if (!source.exists() || source.length() == 0) {
            return;
        }

        Utilities.globalQueue.postRunnable(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            int origWidth = 0;
            int origHeight = 0;
            int rotation = 0;
            long durationMs = 0;
            try {
                retriever.setDataSource(videoPath);
                origWidth = parseIntMeta(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), 0);
                origHeight = parseIntMeta(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), 0);
                rotation = parseIntMeta(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), 0);
                durationMs = parseLongMeta(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), 0L);
            } catch (Throwable t) {
                FileLog.e("RoundVoiceConverter video metadata error", t);
                AndroidUtilities.runOnUIThread(() -> {
                    Context ctx = fragment.getParentActivity();
                    if (ctx != null) {
                        String msg = !TextUtils.isEmpty(t.getMessage()) ? t.getMessage() : "Invalid video";
                        Toast.makeText(ctx, LocaleController.formatString(R.string.HelixConvertMediaFailed, msg), Toast.LENGTH_LONG).show();
                    }
                });
                return;
            } finally {
                try {
                    retriever.release();
                } catch (Exception ignored) {
                }
            }

            if (origWidth <= 0 || origHeight <= 0) {
                origWidth = ROUND_SIZE_PX;
                origHeight = ROUND_SIZE_PX;
            }
            if (durationMs <= 0) {
                durationMs = 1000L;
            }

            long durationUs = durationMs * 1000L;
            long trimmedUs = Math.min(durationUs, MAX_ROUND_DURATION_US);
            long trimmedMs = Math.max(1L, trimmedUs / 1000L);

            VideoEditedInfo info = new VideoEditedInfo();
            info.account = account;
            info.roundVideo = true;
            info.originalPath = videoPath;
            info.originalWidth = origWidth;
            info.originalHeight = origHeight;
            info.rotationValue = rotation;
            info.resultWidth = ROUND_SIZE_PX;
            info.resultHeight = ROUND_SIZE_PX;
            info.bitrate = ROUND_BITRATE;
            info.framerate = ROUND_FRAMERATE;
            info.originalDuration = durationUs;
            info.estimatedDuration = trimmedMs;
            info.estimatedSize = Math.max(1L, (long) (trimmedMs / 1000.0 * (ROUND_BITRATE + 64_000.0) / 8.0));
            if (durationUs > MAX_ROUND_DURATION_US) {
                info.startTime = 0L;
                info.endTime = MAX_ROUND_DURATION_US;
            } else {
                info.startTime = -1L;
                info.endTime = -1L;
            }

            int dispW = (rotation == 90 || rotation == 270) ? origHeight : origWidth;
            int dispH = (rotation == 90 || rotation == 270) ? origWidth : origHeight;
            if (dispW != dispH && dispW > 0 && dispH > 0) {
                MediaController.CropState cropState = new MediaController.CropState();
                cropState.cropPx = 0f;
                cropState.cropPy = 0f;
                cropState.cropScale = 1f;
                cropState.cropRotate = 0f;
                cropState.cropPw = dispW > dispH ? (dispH / (float) dispW) : 1f;
                cropState.cropPh = dispH > dispW ? (dispW / (float) dispH) : 1f;
                cropState.transformWidth = ROUND_SIZE_PX;
                cropState.transformHeight = ROUND_SIZE_PX;
                cropState.transformRotation = rotation;
                info.cropState = cropState;
            }

            MessageObject replyToTopMsg = resolveReplyToTopMsg(fragment, account, dialogId, topicId);
            AndroidUtilities.runOnUIThread(() -> {
                if (fragment.getParentActivity() == null) {
                    return;
                }
                SendMessagesHelper.prepareSendingVideo(
                        AccountInstance.getInstance(account),
                        videoPath,
                        info,
                        null,
                        null,
                        dialogId,
                        replyTo,
                        replyToTopMsg,
                        null,
                        null,
                        null,
                        0,
                        null,
                        true,
                        0,
                        0,
                        false,
                        false,
                        null,
                        null,
                        0,
                        0
                );
            });
        });
    }

    public static void sendAudioAsVoiceNote(
            BaseFragment fragment,
            int account,
            long dialogId,
            long topicId,
            MessageObject replyTo,
            String audioPath
    ) {
        if (fragment == null || fragment.getParentActivity() == null || TextUtils.isEmpty(audioPath)) {
            return;
        }
        File source = new File(audioPath);
        if (!source.exists() || source.length() == 0) {
            return;
        }

        Context context = fragment.getParentActivity();
        Theme.ResourcesProvider rp = fragment.getResourceProvider();

        AlertDialog progressDialog = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER, rp);
        progressDialog.setMessage(LocaleController.getString(R.string.HelixConvertingMedia));
        progressDialog.setCanCancel(true);

        AtomicBoolean cancelled = new AtomicBoolean(false);
        progressDialog.setOnCancelListener(d -> cancelled.set(true));
        fragment.showDialog(progressDialog);

        Thread worker = new Thread(() -> {
            File outputFile = null;
            try {
                File audioDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_AUDIO);
                if (audioDir != null && !audioDir.exists()) {
                    audioDir.mkdirs();
                }
                outputFile = new File(audioDir, System.currentTimeMillis() + "_" + SharedConfig.getLastLocalId() + ".ogg");
                SharedConfig.saveConfig();

                double durationSec;
                byte[] waveform;

                if (MediaController.isOpusFile(audioPath) == 1) {
                    copyFile(source, outputFile);
                    durationSec = probeDurationSeconds(outputFile.getAbsolutePath());
                    waveform = MediaController.getWaveform(outputFile.getAbsolutePath());
                } else {
                    long[] outSamplesCount = new long[1];
                    short[] peakBins = new short[WAVEFORM_BINS];
                    encodeAudioFileToOpus(audioPath, outputFile, cancelled, outSamplesCount, peakBins);
                    if (cancelled.get()) {
                        deleteQuietly(outputFile);
                        return;
                    }
                    durationSec = outSamplesCount[0] / (double) OPUS_SAMPLE_RATE;
                    if (durationSec <= 0.0) {
                        durationSec = probeDurationSeconds(outputFile.getAbsolutePath());
                    }
                    waveform = MediaController.getWaveform(outputFile.getAbsolutePath());
                    if (waveform == null || waveform.length != WAVEFORM_BYTES) {
                        waveform = packWaveform5Bit(peakBins, WAVEFORM_BINS);
                    }
                }

                if (cancelled.get() || !outputFile.exists() || outputFile.length() == 0) {
                    deleteQuietly(outputFile);
                    return;
                }

                final File finalOut = outputFile;
                final double finalDurationSec = Math.max(0.5, durationSec);
                final byte[] finalWaveform = waveform;
                final MessageObject replyToTopMsg = resolveReplyToTopMsg(fragment, account, dialogId, topicId);

                AndroidUtilities.runOnUIThread(() -> {
                    dismissQuietly(progressDialog);
                    if (cancelled.get() || fragment.getParentActivity() == null) {
                        deleteQuietly(finalOut);
                        return;
                    }

                    TLRPC.TL_document doc = new TLRPC.TL_document();
                    doc.id = 0;
                    doc.dc_id = Integer.MIN_VALUE;
                    doc.date = ConnectionsManager.getInstance(account).getCurrentTime();
                    doc.user_id = UserConfig.getInstance(account).getClientUserId();
                    doc.file_reference = new byte[0];
                    doc.mime_type = "audio/ogg";
                    doc.size = finalOut.length();

                    TLRPC.TL_documentAttributeAudio attrAudio = new TLRPC.TL_documentAttributeAudio();
                    attrAudio.voice = true;
                    attrAudio.flags |= 1024;
                    attrAudio.duration = finalDurationSec;
                    if (finalWaveform != null && finalWaveform.length > 0) {
                        attrAudio.waveform = finalWaveform;
                        attrAudio.flags |= 4;
                    }
                    doc.attributes.add(attrAudio);

                    SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                            doc,
                            null,
                            finalOut.getAbsolutePath(),
                            dialogId,
                            replyTo,
                            replyToTopMsg,
                            null,
                            null,
                            null,
                            null,
                            true,
                            0,
                            0,
                            0,
                            null,
                            null,
                            false
                    );
                    SendMessagesHelper.getInstance(account).sendMessage(params);
                });
            } catch (Throwable t) {
                FileLog.e("RoundVoiceConverter voice error", t);
                deleteQuietly(outputFile);
                AndroidUtilities.runOnUIThread(() -> {
                    dismissQuietly(progressDialog);
                    if (!cancelled.get() && fragment.getParentActivity() != null) {
                        String msg = !TextUtils.isEmpty(t.getMessage()) ? t.getMessage() : t.getClass().getSimpleName();
                        Toast.makeText(
                                fragment.getParentActivity(),
                                LocaleController.formatString(R.string.HelixConvertMediaFailed, msg),
                                Toast.LENGTH_LONG
                        ).show();
                    }
                });
            }
        }, "HelixVoiceConvert");
        worker.start();
    }

    private static void encodeAudioFileToOpus(
            String inputPath,
            File outputFile,
            AtomicBoolean cancelled,
            long[] outTotalSamples,
            short[] outPeakBins
    ) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        boolean recorderStarted = false;

        try {
            extractor.setDataSource(inputPath);
            int audioTrack = -1;
            MediaFormat inputFormat = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrack = i;
                    inputFormat = format;
                    break;
                }
            }
            if (audioTrack < 0 || inputFormat == null) {
                throw new IOException("No audio track found");
            }

            String mime = inputFormat.getString(MediaFormat.KEY_MIME);
            if (TextUtils.isEmpty(mime)) {
                throw new IOException("Unknown audio MIME type");
            }

            int sampleRate = inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    : OPUS_SAMPLE_RATE;
            int channels = inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    : 1;
            int pcmEncoding = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING))
                    ? inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    : AudioFormat.ENCODING_PCM_16BIT;
            long estimatedDurationUs = inputFormat.containsKey(MediaFormat.KEY_DURATION)
                    ? inputFormat.getLong(MediaFormat.KEY_DURATION)
                    : 0L;

            extractor.selectTrack(audioTrack);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(inputFormat, null, null, 0);
            decoder.start();

            synchronized (OPUS_NATIVE_LOCK) {
                if (MediaController.getInstance().isRecordingAudio()) {
                    throw new IllegalStateException("Voice recording is currently active");
                }
                ensureNativeMethods();
                if (nativeStartRecord(outputFile.getAbsolutePath(), OPUS_SAMPLE_RATE) == 0) {
                    throw new IOException("Failed to initialize Opus encoder");
                }
                recorderStarted = true;

                ByteBuffer opusFrameBuffer = ByteBuffer.allocateDirect(OPUS_FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN);
                MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
                boolean inputDone = false;
                boolean outputDone = false;

                long expectedTotalOutSamples = estimatedDurationUs > 0
                        ? Math.max(1L, (estimatedDurationUs * OPUS_SAMPLE_RATE) / 1_000_000L)
                        : 0L;
                long totalOutSamples = 0L;

                double resamplerPos = 0.0;
                short prevSample = 0;
                boolean hasPrevSample = false;

                while (!outputDone && !cancelled.get()) {
                    if (!inputDone) {
                        int inIdx = decoder.dequeueInputBuffer(10_000L);
                        if (inIdx >= 0) {
                            ByteBuffer inBuf = decoder.getInputBuffer(inIdx);
                            if (inBuf != null) {
                                int sampleSize = extractor.readSampleData(inBuf, 0);
                                if (sampleSize < 0) {
                                    decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                                    inputDone = true;
                                } else {
                                    long pts = extractor.getSampleTime();
                                    decoder.queueInputBuffer(inIdx, 0, sampleSize, Math.max(0L, pts), 0);
                                    extractor.advance();
                                }
                            }
                        }
                    }

                    int outIdx = decoder.dequeueOutputBuffer(bufferInfo, 10_000L);
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat outFmt = decoder.getOutputFormat();
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = Math.max(1, outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING);
                        }
                    } else if (outIdx >= 0) {
                        ByteBuffer outBuf = decoder.getOutputBuffer(outIdx);
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset);
                            outBuf.limit(bufferInfo.offset + bufferInfo.size);
                            short[] monoPcm = decodeChunkToMono16(outBuf, channels, pcmEncoding);
                            if (monoPcm.length > 0) {
                                double step = sampleRate / (double) OPUS_SAMPLE_RATE;
                                if (!hasPrevSample) {
                                    prevSample = monoPcm[0];
                                    hasPrevSample = true;
                                }
                                while (resamplerPos < monoPcm.length) {
                                    int idx0 = (int) Math.floor(resamplerPos);
                                    double frac = resamplerPos - idx0;
                                    short s0 = idx0 < 0 ? prevSample : monoPcm[idx0];
                                    short s1 = (idx0 + 1 < monoPcm.length) ? monoPcm[idx0 + 1] : monoPcm[monoPcm.length - 1];
                                    short sample = (short) Math.round(s0 + (s1 - s0) * frac);

                                    opusFrameBuffer.putShort(sample);
                                    totalOutSamples++;
                                    recordWaveformPeak(outPeakBins, sample, totalOutSamples, expectedTotalOutSamples);

                                    if (opusFrameBuffer.position() == OPUS_FRAME_BYTES) {
                                        opusFrameBuffer.rewind();
                                        if (nativeWriteFrame(opusFrameBuffer, OPUS_FRAME_BYTES) == 0) {
                                            throw new IOException("Opus writeFrame failed");
                                        }
                                        opusFrameBuffer.rewind();
                                    }
                                    resamplerPos += step;
                                }
                                resamplerPos -= monoPcm.length;
                                prevSample = monoPcm[monoPcm.length - 1];
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false);
                        if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true;
                        }
                    }
                }

                if (!cancelled.get()) {
                    int remaining = opusFrameBuffer.position();
                    opusFrameBuffer.rewind();
                    nativeWriteFrame(opusFrameBuffer, remaining);
                }
                outTotalSamples[0] = totalOutSamples;
            }
        } finally {
            if (recorderStarted) {
                synchronized (OPUS_NATIVE_LOCK) {
                    try {
                        nativeStopRecord();
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (decoder != null) {
                try {
                    decoder.stop();
                } catch (Exception ignored) {
                }
                try {
                    decoder.release();
                } catch (Exception ignored) {
                }
            }
            try {
                extractor.release();
            } catch (Exception ignored) {
            }
        }
    }

    private static short[] decodeChunkToMono16(ByteBuffer buf, int channels, int pcmEncoding) {
        buf.order(ByteOrder.LITTLE_ENDIAN);
        if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            int frames = buf.remaining() / (4 * channels);
            short[] mono = new short[frames];
            for (int i = 0; i < frames; i++) {
                float sum = 0f;
                for (int c = 0; c < channels; c++) {
                    sum += buf.getFloat();
                }
                float avg = Math.max(-1f, Math.min(1f, sum / channels));
                mono[i] = (short) Math.round(avg * 32767f);
            }
            return mono;
        }
        if (pcmEncoding == AudioFormat.ENCODING_PCM_8BIT) {
            int frames = buf.remaining() / channels;
            short[] mono = new short[frames];
            for (int i = 0; i < frames; i++) {
                int sum = 0;
                for (int c = 0; c < channels; c++) {
                    int u8 = buf.get() & 0xFF;
                    sum += (u8 - 128) << 8;
                }
                mono[i] = (short) (sum / channels);
            }
            return mono;
        }
        int frames = buf.remaining() / (2 * channels);
        short[] mono = new short[frames];
        for (int i = 0; i < frames; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) {
                sum += buf.getShort();
            }
            mono[i] = (short) (sum / channels);
        }
        return mono;
    }

    private static void recordWaveformPeak(
            short[] peakBins,
            short sample,
            long sampleIndex,
            long expectedTotalSamples
    ) {
        int absVal = sample == Short.MIN_VALUE ? Short.MAX_VALUE : Math.abs(sample);
        int bin;
        if (expectedTotalSamples > 0) {
            bin = (int) Math.min(WAVEFORM_BINS - 1, (sampleIndex * WAVEFORM_BINS) / expectedTotalSamples);
        } else {
            bin = (int) ((sampleIndex / OPUS_FRAME_SAMPLES) % WAVEFORM_BINS);
        }
        if (absVal > peakBins[bin]) {
            peakBins[bin] = (short) absVal;
        }
    }

    private static byte[] packWaveform5Bit(short[] samples, int count) {
        byte[] result = new byte[WAVEFORM_BYTES];
        int len = Math.min(WAVEFORM_BINS, count);
        int maxPeak = 1;
        for (int i = 0; i < len; i++) {
            if (samples[i] > maxPeak) {
                maxPeak = samples[i];
            }
        }
        for (int i = 0; i < len; i++) {
            int value = Math.min(31, (samples[i] * 31) / maxPeak);
            int bitOffset = i * 5;
            int byteIdx = bitOffset / 8;
            int shift = bitOffset % 8;
            int bits = value << shift;
            result[byteIdx] |= (byte) (bits & 0xFF);
            if (byteIdx + 1 < result.length) {
                result[byteIdx + 1] |= (byte) ((bits >> 8) & 0xFF);
            }
        }
        return result;
    }

    private static synchronized void ensureNativeMethods() throws NoSuchMethodException {
        if (startRecordMethod == null) {
            startRecordMethod = MediaController.class.getDeclaredMethod("startRecord", String.class, int.class);
            startRecordMethod.setAccessible(true);
        }
        if (writeFrameMethod == null) {
            writeFrameMethod = MediaController.class.getDeclaredMethod("writeFrame", ByteBuffer.class, int.class);
            writeFrameMethod.setAccessible(true);
        }
        if (stopRecordMethod == null) {
            stopRecordMethod = MediaController.class.getDeclaredMethod("stopRecord");
            stopRecordMethod.setAccessible(true);
        }
    }

    private static int nativeStartRecord(String path, int sampleRate) throws Exception {
        Object res = startRecordMethod.invoke(MediaController.getInstance(), path, sampleRate);
        return res instanceof Integer ? (Integer) res : 0;
    }

    private static int nativeWriteFrame(ByteBuffer frame, int len) throws Exception {
        Object res = writeFrameMethod.invoke(MediaController.getInstance(), frame, len);
        return res instanceof Integer ? (Integer) res : 0;
    }

    private static void nativeStopRecord() throws Exception {
        stopRecordMethod.invoke(MediaController.getInstance());
    }

    private static MessageObject resolveReplyToTopMsg(
            BaseFragment fragment,
            int account,
            long dialogId,
            long topicId
    ) {
        if (fragment instanceof ChatActivity) {
            MessageObject threadMsg = ((ChatActivity) fragment).getThreadMessage();
            if (threadMsg != null) {
                return threadMsg;
            }
        }
        if (topicId == 0) {
            return null;
        }
        TLRPC.TL_forumTopic topic = MessagesController.getInstance(account)
                .getTopicsController()
                .findTopic(-dialogId, topicId);
        if (topic != null && topic.topicStartMessage != null) {
            return new MessageObject(account, topic.topicStartMessage, false, false);
        }
        TLRPC.TL_message stub = new TLRPC.TL_message();
        stub.id = (int) topicId;
        stub.dialog_id = dialogId;
        return new MessageObject(account, stub, false, false);
    }

    private static double probeDurationSeconds(String path) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(path);
            long ms = parseLongMeta(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), 1000L);
            return Math.max(0.5, ms / 1000.0);
        } catch (Exception ignored) {
            return 1.0;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    private static void copyFile(File src, File dst) throws IOException {
        byte[] buf = new byte[16 * 1024];
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
        }
    }

    private static int parseIntMeta(String value, int fallback) {
        if (TextUtils.isEmpty(value)) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static long parseLongMeta(String value, long fallback) {
        if (TextUtils.isEmpty(value)) {
            return fallback;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static void dismissQuietly(AlertDialog dialog) {
        if (dialog != null) {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            try {
                file.delete();
            } catch (Exception ignored) {
            }
        }
    }
}
