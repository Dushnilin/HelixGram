package app.helixgram.freedom;

import android.content.Context;
import android.text.TextUtils;
import android.widget.Toast;

import com.radolyn.ayugram.proprietary.AyuMessageUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;

import java.io.File;

import tw.nekomimi.nekogram.helpers.MessageHelper;

public final class TtlMediaSaver {
    private TtlMediaSaver() {
    }

    public static File resolveDecryptedMediaFile(int currentAccount, MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return null;
        }
        try {
            FileLoader loader = FileLoader.getInstance(currentAccount);
            if (!TextUtils.isEmpty(messageObject.messageOwner.attachPath)) {
                File f = new File(messageObject.messageOwner.attachPath);
                if (f.exists() && f.length() > 0) {
                    return f;
                }
            }
            if (messageObject.isPhoto()) {
                TLRPC.PhotoSize sizeFull = FileLoader.getClosestPhotoSizeWithSize(messageObject.photoThumbs, AndroidUtilities.getPhotoSize());
                if (sizeFull != null) {
                    File photoFile = loader.getPathToAttach(sizeFull, true);
                    File encFile = new File(photoFile.getAbsolutePath() + ".enc");
                    if (encFile.exists() && encFile.length() > 0) {
                        File decrypted = AyuMessageUtils.decryptAndSaveMedia(photoFile.getName(), encFile, messageObject);
                        if (decrypted != null && decrypted.exists()) {
                            return decrypted;
                        }
                    }
                    if (photoFile.exists() && photoFile.length() > 0) {
                        return photoFile;
                    }
                }
            } else {
                File mediaFile = loader.getPathToMessage(messageObject.messageOwner);
                if (mediaFile != null) {
                    File encFile = new File(mediaFile.getAbsolutePath() + ".enc");
                    if (encFile.exists() && encFile.length() > 0) {
                        File decrypted = AyuMessageUtils.decryptAndSaveMedia(mediaFile.getName(), encFile, messageObject);
                        if (decrypted != null && decrypted.exists()) {
                            return decrypted;
                        }
                    }
                    if (mediaFile.exists() && mediaFile.length() > 0) {
                        return mediaFile;
                    }
                }
            }
            String fallback = MessageHelper.getPathToMessage(messageObject, currentAccount);
            if (!TextUtils.isEmpty(fallback)) {
                File f = new File(fallback);
                if (f.exists() && f.length() > 0) {
                    return f;
                }
            }
        } catch (Throwable t) {
            FileLog.e("HelixGram TtlMediaSaver resolve error", t);
        }
        return null;
    }

    public static void saveTtlMedia(Context context, int currentAccount, MessageObject messageObject) {
        if (context == null || messageObject == null) {
            return;
        }
        File file = resolveDecryptedMediaFile(currentAccount, messageObject);
        if (file == null || !file.exists()) {
            AndroidUtilities.runOnUIThread(() ->
                    Toast.makeText(context, LocaleController.getString(R.string.HelixTtlSaveNotLoaded), Toast.LENGTH_SHORT).show()
            );
            return;
        }
        int mediaType;
        String mime;
        if (messageObject.isPhoto()) {
            mediaType = 0;
            mime = "image/jpeg";
        } else if (messageObject.isVideo() || messageObject.isRoundVideo()) {
            mediaType = 1;
            mime = "video/mp4";
        } else if (messageObject.isVoice() || messageObject.isMusic()) {
            mediaType = 3;
            mime = messageObject.getDocument() != null && !TextUtils.isEmpty(messageObject.getDocument().mime_type)
                    ? messageObject.getDocument().mime_type
                    : "audio/ogg";
        } else {
            mediaType = 2;
            mime = messageObject.getDocument() != null && !TextUtils.isEmpty(messageObject.getDocument().mime_type)
                    ? messageObject.getDocument().mime_type
                    : "application/octet-stream";
        }
        String ext = mediaType == 0 ? ".jpg" : (mediaType == 1 ? ".mp4" : (mediaType == 3 ? ".ogg" : ""));
        String outName = "HelixTTL_" + messageObject.getId() + "_" + System.currentTimeMillis() + ext;
        MediaController.saveFile(file.getAbsolutePath(), context, mediaType, outName, mime, uri ->
                AndroidUtilities.runOnUIThread(() ->
                        Toast.makeText(context, LocaleController.getString(R.string.HelixTtlSaved), Toast.LENGTH_SHORT).show()
                )
        );
    }
}
