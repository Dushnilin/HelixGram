package app.helixgram.freedom;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.Stories.StoriesController;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import app.helixgram.HelixConfig;

public final class StorySaverHelper {

    private static final long DOWNLOAD_TIMEOUT_SEC = 45L;
    private static final int COPY_BUFFER_SIZE = 64 * 1024;
    private static final Set<String> SAVED_TTL_KEYS = Collections.synchronizedSet(new HashSet<>());

    private StorySaverHelper() {
    }

    public static void saveStory(Context ctx, int account, TL_stories.StoryItem storyItem) {
        if (ctx == null || storyItem == null || storyItem.media == null) {
            return;
        }
        Context appCtx = ctx.getApplicationContext();

        TLRPC.Document doc = resolveStoryDocument(account, storyItem);
        TLRPC.Photo photo = storyItem.media.photo;
        boolean isVideo = doc != null && (MessageObject.isVideoDocument(doc)
                || (doc.mime_type != null && doc.mime_type.toLowerCase(Locale.US).startsWith("video/")));
        int mediaType = isVideo ? 1 : 0;

        File existing = findExistingStoryFile(account, storyItem, doc, photo);
        if (existing != null && existing.isFile() && existing.length() > 0) {
            saveStoryToGallery(appCtx, existing, mediaType);
            return;
        }

        AndroidUtilities.runOnUIThread(() ->
                Toast.makeText(appCtx, LocaleController.getString(R.string.HelixStoryDownloading), Toast.LENGTH_SHORT).show()
        );

        Utilities.globalQueue.postRunnable(() -> {
            File downloaded = downloadStoryMediaBlocking(account, storyItem, doc, photo);
            if (downloaded != null && downloaded.isFile() && downloaded.length() > 0) {
                saveStoryToGallery(appCtx, downloaded, mediaType);
            } else {
                AndroidUtilities.runOnUIThread(() ->
                        Toast.makeText(appCtx, LocaleController.getString(R.string.HelixStorySaveFailed), Toast.LENGTH_SHORT).show()
                );
            }
        });
    }

    public static void maybeAutoSaveTtl(Context ctx, int account, MessageObject messageObject) {
        HelixConfig.ensureLoaded();
        if (!HelixConfig.autoSaveTtlMedia.Bool()) {
            return;
        }
        if (ctx == null || messageObject == null || messageObject.messageOwner == null) {
            return;
        }
        long dialogId = messageObject.getDialogId();
        int msgId = messageObject.getId();
        String key = account + ":" + dialogId + ":" + msgId;
        if (!SAVED_TTL_KEYS.add(key)) {
            return;
        }

        Context appCtx = ctx.getApplicationContext();
        Utilities.globalQueue.postRunnable(() -> {
            try {
                File source = TtlMediaSaver.resolveDecryptedMediaFile(account, messageObject);
                if (source == null || !source.isFile() || source.length() <= 0) {
                    SAVED_TTL_KEYS.remove(key);
                    return;
                }
                String ext = resolveExtension(messageObject, source);
                String mime = resolveMimeType(messageObject, ext);
                String fileName = "HelixTTL_" + dialogId + "_" + msgId + "." + ext;
                if (!copyToDownloadsTtl(appCtx, source, fileName, mime)) {
                    SAVED_TTL_KEYS.remove(key);
                }
            } catch (Throwable t) {
                SAVED_TTL_KEYS.remove(key);
                FileLog.e("HelixStorySaver maybeAutoSaveTtl error", t);
            }
        });
    }

    private static void saveStoryToGallery(Context ctx, File file, int mediaType) {
        MediaController.saveFile(file.getAbsolutePath(), ctx, mediaType, null, null, uri ->
                AndroidUtilities.runOnUIThread(() -> {
                    int msgRes = uri != null ? R.string.HelixStorySaved : R.string.HelixStorySaveFailed;
                    Toast.makeText(ctx, LocaleController.getString(msgRes), Toast.LENGTH_SHORT).show();
                })
        );
    }

    private static TLRPC.Document resolveStoryDocument(int account, TL_stories.StoryItem storyItem) {
        if (storyItem.media == null) {
            return null;
        }
        TLRPC.Document videoDoc = StoriesController.getStoryVideoDocument(account, storyItem);
        if (videoDoc != null) {
            return videoDoc;
        }
        if (storyItem.media.document != null) {
            return storyItem.media.document;
        }
        return storyItem.media.getDocument();
    }

    private static File findExistingStoryFile(int account, TL_stories.StoryItem storyItem, TLRPC.Document doc, TLRPC.Photo photo) {
        if (!TextUtils.isEmpty(storyItem.attachPath)) {
            File f = new File(storyItem.attachPath);
            if (f.isFile() && f.length() > 0) {
                return f;
            }
        }
        FileLoader loader = FileLoader.getInstance(account);
        if (doc != null) {
            File f = loader.getPathToAttach(doc, true);
            if (f.isFile() && f.length() > 0) {
                return f;
            }
            f = loader.getPathToAttach(doc, false);
            if (f.isFile() && f.length() > 0) {
                return f;
            }
            if (storyItem.media != null && storyItem.media.alt_documents != null) {
                for (TLRPC.Document alt : storyItem.media.alt_documents) {
                    if (alt != null) {
                        File altFile = loader.getPathToAttach(alt, true);
                        if (altFile.isFile() && altFile.length() > 0) {
                            return altFile;
                        }
                    }
                }
            }
        } else if (photo != null && photo.sizes != null && !photo.sizes.isEmpty()) {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, Integer.MAX_VALUE);
            if (size != null) {
                File f = loader.getPathToAttach(size, true);
                if (f.isFile() && f.length() > 0) {
                    return f;
                }
                f = loader.getPathToAttach(size, false);
                if (f.isFile() && f.length() > 0) {
                    return f;
                }
            }
        }
        return null;
    }

    private static File downloadStoryMediaBlocking(int account, TL_stories.StoryItem storyItem, TLRPC.Document doc, TLRPC.Photo photo) {
        FileLoader loader = FileLoader.getInstance(account);
        String expectedName = null;
        TLRPC.PhotoSize targetPhotoSize = null;

        if (doc != null) {
            expectedName = FileLoader.getAttachFileName(doc);
        } else if (photo != null && photo.sizes != null && !photo.sizes.isEmpty()) {
            targetPhotoSize = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, Integer.MAX_VALUE);
            if (targetPhotoSize != null) {
                expectedName = FileLoader.getAttachFileName(targetPhotoSize);
            }
        }

        if (TextUtils.isEmpty(expectedName)) {
            return null;
        }

        final String targetName = expectedName;
        final TLRPC.PhotoSize finalPhotoSize = targetPhotoSize;
        final CountDownLatch latch = new CountDownLatch(1);
        final NotificationCenter.NotificationCenterDelegate delegate = (id, acc, args) -> {
            if (args != null && args.length > 0 && targetName.equals(args[0])) {
                latch.countDown();
            }
        };

        AndroidUtilities.runOnUIThread(() -> {
            NotificationCenter nc = NotificationCenter.getInstance(account);
            nc.addObserver(delegate, NotificationCenter.fileLoaded);
            nc.addObserver(delegate, NotificationCenter.fileLoadFailed);
            if (doc != null) {
                loader.loadFile(doc, storyItem, FileLoader.PRIORITY_HIGH, 1);
            } else if (finalPhotoSize != null && photo != null) {
                loader.loadFile(ImageLocation.getForPhoto(finalPhotoSize, photo), storyItem, null, FileLoader.PRIORITY_HIGH, 1);
            }
        });

        try {
            latch.await(DOWNLOAD_TIMEOUT_SEC, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter nc = NotificationCenter.getInstance(account);
                nc.removeObserver(delegate, NotificationCenter.fileLoaded);
                nc.removeObserver(delegate, NotificationCenter.fileLoadFailed);
            });
        }

        return findExistingStoryFile(account, storyItem, doc, photo);
    }

    private static boolean copyToDownloadsTtl(Context ctx, File source, String fileName, String mime) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentResolver resolver = ctx.getContentResolver();
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + File.separator + "HelixGram" + File.separator + "TTL" + File.separator);
                Uri uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
                if (uri != null) {
                    try (InputStream in = new BufferedInputStream(new FileInputStream(source), COPY_BUFFER_SIZE);
                         OutputStream out = resolver.openOutputStream(uri)) {
                        if (out != null) {
                            byte[] buf = new byte[COPY_BUFFER_SIZE];
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                out.write(buf, 0, n);
                            }
                            out.flush();
                            return true;
                        }
                    } catch (Throwable e) {
                        try {
                            resolver.delete(uri, null, null);
                        } catch (Throwable ignored) {
                        }
                        throw e;
                    }
                }
            } catch (Throwable t) {
                FileLog.e("HelixTTL MediaStore save error", t);
            }
            return false;
        } else {
            try {
                File ttlDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HelixGram/TTL");
                if (!ttlDir.exists() && !ttlDir.mkdirs()) {
                    return false;
                }
                File dest = new File(ttlDir, fileName);
                try (InputStream in = new BufferedInputStream(new FileInputStream(source), COPY_BUFFER_SIZE);
                     OutputStream out = new BufferedOutputStream(new FileOutputStream(dest), COPY_BUFFER_SIZE)) {
                    byte[] buf = new byte[COPY_BUFFER_SIZE];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                    out.flush();
                }
                return true;
            } catch (Throwable t) {
                FileLog.e("HelixTTL file save error", t);
                return false;
            }
        }
    }

    private static String resolveExtension(MessageObject msg, File source) {
        if (msg.isPhoto()) {
            return "jpg";
        }
        if (msg.isVideo() || msg.isRoundVideo()) {
            return "mp4";
        }
        if (msg.isVoice()) {
            return "ogg";
        }
        TLRPC.Document doc = msg.getDocument();
        if (doc != null) {
            String ext = FileLoader.getDocumentExtension(doc);
            if (!TextUtils.isEmpty(ext)) {
                return ext.startsWith(".") ? ext.substring(1) : ext;
            }
        }
        String name = source.getName();
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            return name.substring(dot + 1);
        }
        return "bin";
    }

    private static String resolveMimeType(MessageObject msg, String ext) {
        if (msg.isPhoto()) {
            return "image/jpeg";
        }
        if (msg.isVideo() || msg.isRoundVideo()) {
            return "video/mp4";
        }
        TLRPC.Document doc = msg.getDocument();
        if (doc != null && !TextUtils.isEmpty(doc.mime_type)) {
            return doc.mime_type;
        }
        if ("ogg".equalsIgnoreCase(ext)) {
            return "audio/ogg";
        }
        return "application/octet-stream";
    }
}
