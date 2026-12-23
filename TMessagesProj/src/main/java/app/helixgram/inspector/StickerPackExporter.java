package app.helixgram.inspector;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class StickerPackExporter {

    private static final int BUFFER_SIZE = 32 * 1024;
    private static final long PER_FILE_TIMEOUT_MS = 25_000L;

    private StickerPackExporter() {
    }

    public static void exportStickerSet(Context ctx, int account, TLRPC.TL_messages_stickerSet set, Theme.ResourcesProvider rp) {
        if (ctx == null || set == null || set.documents == null || set.documents.isEmpty()) {
            return;
        }
        String title = set.set != null ? set.set.title : "";
        String shortName = set.set != null ? set.set.short_name : "";
        exportDocumentsInternal(ctx, account, title, shortName, set.documents, set, rp);
    }

    public static void exportDocuments(Context ctx, int account, String title, String shortName, List<TLRPC.Document> documents, Theme.ResourcesProvider rp) {
        exportDocumentsInternal(ctx, account, title, shortName, documents, null, rp);
    }

    private static void exportDocumentsInternal(
            Context ctx,
            int account,
            String title,
            String shortName,
            List<TLRPC.Document> documents,
            Object parentObject,
            Theme.ResourcesProvider rp
    ) {
        if (ctx == null || documents == null || documents.isEmpty()) {
            return;
        }
        List<TLRPC.Document> docsCopy = new ArrayList<>(documents);
        int total = docsCopy.size();
        AtomicBoolean cancelled = new AtomicBoolean(false);

        AlertDialog progressDialog = new AlertDialog.Builder(ctx, rp)
                .setTitle(!TextUtils.isEmpty(title) ? title : LocaleController.getString(R.string.HelixExportStickerPackZip))
                .setMessage(LocaleController.formatString(R.string.HelixExportStickerProgress, 0, total))
                .setNegativeButton(LocaleController.getString(R.string.Cancel), (d, w) -> cancelled.set(true))
                .create();
        progressDialog.setOnCancelListener(d -> cancelled.set(true));
        progressDialog.setCanceledOnTouchOutside(false);
        progressDialog.show();

        Context appCtx = ctx.getApplicationContext();
        Utilities.globalQueue.postRunnable(() -> {
            File tempZip = null;
            try {
                String safeShort = sanitizeFileName(shortName, "stickers_" + System.currentTimeMillis());
                String zipName = safeShort + ".zip";
                tempZip = File.createTempFile("hx_stickers_", ".zip", appCtx.getCacheDir());

                JSONObject manifest = new JSONObject();
                manifest.put("title", title != null ? title : "");
                manifest.put("short_name", shortName != null ? shortName : "");
                manifest.put("total_count", total);
                manifest.put("exported_at_ms", System.currentTimeMillis());
                JSONArray items = new JSONArray();

                int exportedCount = 0;
                try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tempZip), BUFFER_SIZE))) {
                    byte[] buf = new byte[BUFFER_SIZE];
                    for (int i = 0; i < total; i++) {
                        if (cancelled.get()) {
                            return;
                        }
                        final int cur = i + 1;
                        AndroidUtilities.runOnUIThread(() -> {
                            if (progressDialog.isShowing()) {
                                progressDialog.setMessage(LocaleController.formatString(R.string.HelixExportStickerProgress, cur, total));
                            }
                        });

                        TLRPC.Document doc = docsCopy.get(i);
                        if (doc == null) {
                            continue;
                        }
                        File file = resolveOrDownloadDocument(account, doc, parentObject != null ? parentObject : doc, cancelled);
                        if (cancelled.get()) {
                            return;
                        }
                        if (file == null || !file.isFile() || file.length() <= 0) {
                            continue;
                        }

                        String ext = resolveStickerExtension(doc, file);
                        String entryName = String.format(Locale.US, "%03d.%s", cur, ext);
                        ZipEntry entry = new ZipEntry(entryName);
                        zos.putNextEntry(entry);
                        try (InputStream in = new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE)) {
                            int n;
                            while ((n = in.read(buf)) != -1) {
                                zos.write(buf, 0, n);
                            }
                        }
                        zos.closeEntry();
                        exportedCount++;

                        JSONObject itemObj = new JSONObject();
                        itemObj.put("index", cur);
                        itemObj.put("id", doc.id);
                        itemObj.put("file", entryName);
                        itemObj.put("mime_type", doc.mime_type != null ? doc.mime_type : "");
                        itemObj.put("size", file.length());
                        String emoji = MessageObject.findAnimatedEmojiEmoticon(doc, null);
                        if (!TextUtils.isEmpty(emoji)) {
                            itemObj.put("emoji", emoji);
                        }
                        items.put(itemObj);
                    }

                    manifest.put("exported_count", exportedCount);
                    manifest.put("items", items);
                    ZipEntry manifestEntry = new ZipEntry("manifest.json");
                    zos.putNextEntry(manifestEntry);
                    zos.write(manifest.toString(2).getBytes(StandardCharsets.UTF_8));
                    zos.closeEntry();
                }

                if (cancelled.get()) {
                    return;
                }

                saveToDownloadsStickers(appCtx, tempZip, zipName);
                final int finalCount = exportedCount;
                AndroidUtilities.runOnUIThread(() -> {
                    if (progressDialog.isShowing()) {
                        progressDialog.dismiss();
                    }
                    Toast.makeText(ctx, LocaleController.formatString(R.string.HelixExportStickerDone, finalCount), Toast.LENGTH_LONG).show();
                });
            } catch (Throwable t) {
                FileLog.e("HelixStickerPackExporter error", t);
                if (!cancelled.get()) {
                    String err = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                    AndroidUtilities.runOnUIThread(() -> {
                        if (progressDialog.isShowing()) {
                            progressDialog.dismiss();
                        }
                        Toast.makeText(ctx, LocaleController.formatString(R.string.HelixExportStickerFailed, err), Toast.LENGTH_LONG).show();
                    });
                }
            } finally {
                if (tempZip != null && tempZip.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    tempZip.delete();
                }
                if (cancelled.get()) {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (progressDialog.isShowing()) {
                            progressDialog.dismiss();
                        }
                    });
                }
            }
        });
    }

    private static File resolveOrDownloadDocument(int account, TLRPC.Document doc, Object parentObject, AtomicBoolean cancelled) {
        FileLoader loader = FileLoader.getInstance(account);
        File f = loader.getPathToAttach(doc, true);
        if (f.isFile() && f.length() > 0) {
            return f;
        }
        f = loader.getPathToAttach(doc, false);
        if (f.isFile() && f.length() > 0) {
            return f;
        }

        String expectedName = FileLoader.getAttachFileName(doc);
        if (TextUtils.isEmpty(expectedName)) {
            return null;
        }

        CountDownLatch latch = new CountDownLatch(1);
        NotificationCenter.NotificationCenterDelegate delegate = (id, acc, args) -> {
            if (args != null && args.length > 0 && expectedName.equals(args[0])) {
                latch.countDown();
            }
        };

        AndroidUtilities.runOnUIThread(() -> {
            NotificationCenter nc = NotificationCenter.getInstance(account);
            nc.addObserver(delegate, NotificationCenter.fileLoaded);
            nc.addObserver(delegate, NotificationCenter.fileLoadFailed);
            loader.loadFile(doc, parentObject, FileLoader.PRIORITY_HIGH, 1);
        });

        try {
            long deadline = System.currentTimeMillis() + PER_FILE_TIMEOUT_MS;
            while (!cancelled.get() && System.currentTimeMillis() < deadline) {
                if (latch.await(250L, TimeUnit.MILLISECONDS)) {
                    break;
                }
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter nc = NotificationCenter.getInstance(account);
                nc.removeObserver(delegate, NotificationCenter.fileLoaded);
                nc.removeObserver(delegate, NotificationCenter.fileLoadFailed);
            });
        }

        f = loader.getPathToAttach(doc, true);
        if (f.isFile() && f.length() > 0) {
            return f;
        }
        f = loader.getPathToAttach(doc, false);
        return (f.isFile() && f.length() > 0) ? f : null;
    }

    private static String resolveStickerExtension(TLRPC.Document doc, File file) {
        if (MessageObject.isAnimatedStickerDocument(doc, true)
                || "application/x-tgsticker".equalsIgnoreCase(doc.mime_type)) {
            return "tgs";
        }
        if (MessageObject.isVideoStickerDocument(doc)
                || "video/webm".equalsIgnoreCase(doc.mime_type)) {
            return "webm";
        }
        if ("image/webp".equalsIgnoreCase(doc.mime_type)) {
            return "webp";
        }
        String ext = FileLoader.getDocumentExtension(doc);
        if (!TextUtils.isEmpty(ext)) {
            return ext.startsWith(".") ? ext.substring(1) : ext;
        }
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            return name.substring(dot + 1);
        }
        return "webp";
    }

    private static void saveToDownloadsStickers(Context ctx, File zipFile, String zipName) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = ctx.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, zipName);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/zip");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + File.separator + "HelixGram" + File.separator + "Stickers" + File.separator);
            Uri uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), cv);
            if (uri == null) {
                throw new IOException("Failed to create MediaStore Downloads entry");
            }
            try (InputStream in = new BufferedInputStream(new FileInputStream(zipFile), BUFFER_SIZE);
                 OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) {
                    throw new IOException("Failed to open MediaStore output stream");
                }
                byte[] buf = new byte[BUFFER_SIZE];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                out.flush();
            } catch (Throwable e) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Throwable ignored) {
                }
                if (e instanceof IOException) {
                    throw (IOException) e;
                }
                throw new IOException(e);
            }
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HelixGram/Stickers");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("Failed to create Stickers directory");
            }
            File dest = new File(dir, zipName);
            try (InputStream in = new BufferedInputStream(new FileInputStream(zipFile), BUFFER_SIZE);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(dest), BUFFER_SIZE)) {
                byte[] buf = new byte[BUFFER_SIZE];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                out.flush();
            }
        }
    }

    private static String sanitizeFileName(String raw, String fallback) {
        if (TextUtils.isEmpty(raw)) {
            return fallback;
        }
        String cleaned = raw.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", "_").trim();
        if (cleaned.length() > 64) {
            cleaned = cleaned.substring(0, 64);
        }
        return cleaned.isEmpty() ? fallback : cleaned;
    }
}
