package app.helixgram.archive;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class ChatArchiveService extends Service {

    public static final String ACTION_START = "app.helixgram.archive.START";
    public static final String ACTION_CANCEL = "app.helixgram.archive.CANCEL";

    private static final String CHANNEL_ID = "helix_archive";
    private static final int NOTIF_PROGRESS_ID = 74201;
    private static final int NOTIF_RESULT_ID = 74202;
    private static final long NOTIFY_THROTTLE_MS = 400L;

    private static final ConcurrentLinkedQueue<ArchiveModels.ArchiveOptions> PENDING_QUEUE = new ConcurrentLinkedQueue<>();

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean activeCancelFlag = new AtomicBoolean(false);
    private volatile boolean workerRunning = false;
    private volatile long lastNotifyTimeMs = 0L;
    private volatile boolean lastIndeterminate = true;

    public static void startArchive(Context context, ArchiveModels.ArchiveOptions options) {
        if (context == null || options == null) {
            return;
        }
        PENDING_QUEUE.offer(options);
        Intent intent = new Intent(context, ChatArchiveService.class);
        intent.setAction(ACTION_START);
        ContextCompat.startForegroundService(context, intent);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_CANCEL.equals(action)) {
            activeCancelFlag.set(true);
            return START_NOT_STICKY;
        }

        Notification initialNotif = buildProgressNotification(
                LocaleController.getString(R.string.HelixArchiveRunning),
                LocaleController.getString(R.string.HelixArchiveRunning),
                0,
                0,
                true
        );
        startForegroundCompat(initialNotif);
        drainQueueIfNeeded();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        activeCancelFlag.set(true);
        executor.shutdownNow();
        super.onDestroy();
    }

    private void startForegroundCompat(Notification notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_PROGRESS_ID, notification);
        }
    }

    private synchronized void drainQueueIfNeeded() {
        if (workerRunning) {
            return;
        }
        if (PENDING_QUEUE.isEmpty()) {
            stopForegroundCompat();
            stopSelf();
            return;
        }
        workerRunning = true;
        executor.execute(() -> {
            try {
                ArchiveModels.ArchiveOptions opts;
                while ((opts = PENDING_QUEUE.poll()) != null) {
                    activeCancelFlag.set(false);
                    runSingleExport(opts);
                }
            } finally {
                synchronized (ChatArchiveService.this) {
                    workerRunning = false;
                    if (PENDING_QUEUE.isEmpty()) {
                        stopForegroundCompat();
                        stopSelf();
                    } else {
                        drainQueueIfNeeded();
                    }
                }
            }
        });
    }

    private void runSingleExport(ArchiveModels.ArchiveOptions opts) {
        String title = !TextUtils.isEmpty(opts.chatTitle)
                ? opts.chatTitle
                : LocaleController.getString(R.string.HelixArchiveRunning);

        updateProgressNotification(title, LocaleController.getString(R.string.HelixArchiveRunning), 0, 0, true, true);

        ArchiveModels.ProgressListener listener = new ArchiveModels.ProgressListener() {
            @Override
            public void onStatus(String status, int current, int total, boolean indeterminate) {
                updateProgressNotification(title, status, current, total, indeterminate, false);
            }

            @Override
            public boolean isCancelled() {
                return activeCancelFlag.get();
            }
        };

        try {
            File zipFile = ChatArchiveEngine.runExport(getApplicationContext(), opts, listener);
            String doneText = LocaleController.formatString(R.string.HelixArchiveDone, zipFile.getName());
            postCompletionNotification(zipFile, doneText);
            showToast(doneText);
        } catch (CancellationException ce) {
            String cancelledText = LocaleController.getString(R.string.HelixArchiveCancelled);
            showToast(cancelledText);
        } catch (Throwable t) {
            FileLog.e("HelixArchiveService export failed", t);
            String reason = !TextUtils.isEmpty(t.getMessage()) ? t.getMessage() : t.getClass().getSimpleName();
            String failText = LocaleController.formatString(R.string.HelixArchiveFailed, reason);
            postErrorNotification(failText);
            showToast(failText);
        }
    }

    private void ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ID);
            if (existing == null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        LocaleController.getString(R.string.HelixArchiveChannelName),
                        NotificationManager.IMPORTANCE_LOW
                );
                channel.enableLights(false);
                channel.enableVibration(false);
                channel.setSound(null, null);
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildProgressNotification(String title, String text, int current, int total, boolean indeterminate) {
        Intent cancelIntent = new Intent(this, ChatArchiveService.class);
        cancelIntent.setAction(ACTION_CANCEL);
        PendingIntent cancelPending = PendingIntent.getService(
                this,
                1,
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(Math.max(0, total), Math.max(0, current), indeterminate)
                .addAction(0, LocaleController.getString(R.string.HelixArchiveCancel), cancelPending)
                .build();
    }

    private void updateProgressNotification(String title, String text, int current, int total, boolean indeterminate, boolean force) {
        long now = System.currentTimeMillis();
        if (!force && indeterminate == lastIndeterminate && (now - lastNotifyTimeMs) < NOTIFY_THROTTLE_MS) {
            return;
        }
        lastNotifyTimeMs = now;
        lastIndeterminate = indeterminate;

        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_PROGRESS_ID, buildProgressNotification(title, text, current, total, indeterminate));
        }
    }

    private void postCompletionNotification(File zipFile, String doneText) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(LocaleController.getString(R.string.HelixArchiveTitle))
                .setContentText(doneText)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(doneText))
                .setAutoCancel(true);

        PendingIntent sharePending = buildSharePendingIntent(zipFile);
        if (sharePending != null) {
            builder.setContentIntent(sharePending);
            builder.addAction(0, LocaleController.getString(R.string.HelixArchiveShare), sharePending);
        }

        nm.notify(NOTIF_RESULT_ID, builder.build());
    }

    private void postErrorNotification(String failText) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        Notification notif = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(LocaleController.getString(R.string.HelixArchiveTitle))
                .setContentText(failText)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(failText))
                .setAutoCancel(true)
                .build();
        nm.notify(NOTIF_RESULT_ID, notif);
    }

    @Nullable
    private PendingIntent buildSharePendingIntent(File zipFile) {
        if (zipFile == null || !zipFile.isFile()) {
            return null;
        }
        try {
            File shareable = ensureFileProviderReachable(zipFile);
            String authority = ApplicationLoader.getApplicationId() + ".provider";
            Uri uri = FileProvider.getUriForFile(this, authority, shareable);

            Intent shareIntent = new Intent(Intent.ACTION_SEND);
            shareIntent.setType("application/zip");
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(shareIntent, LocaleController.getString(R.string.HelixArchiveShare));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);

            return PendingIntent.getActivity(
                    this,
                    2,
                    chooser,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
        } catch (Throwable t) {
            FileLog.e("HelixArchive share PendingIntent error", t);
            return null;
        }
    }

    private File ensureFileProviderReachable(File zipFile) throws IOException {
        String authority = ApplicationLoader.getApplicationId() + ".provider";
        try {
            FileProvider.getUriForFile(this, authority, zipFile);
            return zipFile;
        } catch (IllegalArgumentException ignored) {
            File cacheTarget = new File(getCacheDir(), zipFile.getName());
            try (InputStream in = new BufferedInputStream(new FileInputStream(zipFile), 65536);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(cacheTarget), 65536)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
            }
            return cacheTarget;
        }
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                //noinspection deprecation
                stopForeground(true);
            }
        } catch (Throwable ignored) {
        }
    }

    private void showToast(String message) {
        if (TextUtils.isEmpty(message)) {
            return;
        }
        AndroidUtilities.runOnUIThread(() ->
                Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show()
        );
    }
}
