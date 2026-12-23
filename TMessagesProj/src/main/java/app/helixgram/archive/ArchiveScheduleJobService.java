package app.helixgram.archive;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.text.TextUtils;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.util.List;

import app.helixgram.HelixConfig;

public class ArchiveScheduleJobService extends JobService {

    public static final int JOB_ID = 74290;
    private static final long JOB_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final long DAY_MS = 86_400_000L;

    public static void syncSchedule(Context ctx) {
        if (ctx == null) {
            return;
        }
        Context appCtx = ctx.getApplicationContext();
        JobScheduler scheduler = (JobScheduler) appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) {
            return;
        }
        boolean hasEnabled = false;
        List<ArchiveScheduleStore.ScheduleEntry> entries = ArchiveScheduleStore.getEntries();
        for (ArchiveScheduleStore.ScheduleEntry entry : entries) {
            if (entry != null && entry.enabled) {
                hasEnabled = true;
                break;
            }
        }
        if (!hasEnabled) {
            scheduler.cancel(JOB_ID);
            return;
        }

        ComponentName component = new ComponentName(appCtx, ArchiveScheduleJobService.class);
        JobInfo jobInfo = new JobInfo.Builder(JOB_ID, component)
                .setPeriodic(JOB_INTERVAL_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPersisted(true)
                .build();
        try {
            scheduler.schedule(jobInfo);
        } catch (Throwable t) {
            FileLog.e("HelixArchiveScheduleJobService schedule failed", t);
        }
    }

    public static void runEntryNow(Context ctx, ArchiveScheduleStore.ScheduleEntry entry) {
        if (ctx == null || entry == null) {
            return;
        }
        HelixConfig.ensureLoaded();
        ArchiveModels.ArchiveOptions opts = buildOptionsForEntry(entry);
        ChatArchiveService.startArchive(ctx.getApplicationContext(), opts);
        ArchiveScheduleStore.markRan(entry.dialogId, entry.topicId, System.currentTimeMillis());
    }

    private static ArchiveModels.ArchiveOptions buildOptionsForEntry(ArchiveScheduleStore.ScheduleEntry entry) {
        ArchiveModels.ArchiveOptions opts = new ArchiveModels.ArchiveOptions();
        opts.account = entry.account;
        opts.dialogId = entry.dialogId;
        opts.topicId = entry.topicId;
        opts.chatTitle = !TextUtils.isEmpty(entry.title) ? entry.title : ("chat_" + entry.dialogId);
        opts.includePhotos = entry.includeMedia;
        opts.includeVideos = entry.includeMedia;
        opts.includeRounds = entry.includeMedia;
        opts.includeVoices = entry.includeMedia;
        opts.includeFiles = entry.includeMedia;
        opts.includeStickers = false;
        opts.maxFileMb = HelixConfig.archiveMaxFileMb.Int();
        opts.formatHtml = true;
        opts.formatJson = true;
        opts.formatMarkdown = false;
        opts.includeDeletedAndEdits = HelixConfig.archiveIncludeDeleted.Bool();

        if (entry.incremental) {
            int lastMsgId = ArchiveIncrementalStore.getLastMessageId(entry.dialogId, entry.topicId);
            long lastExportMs = ArchiveIncrementalStore.getLastExportTime(entry.dialogId, entry.topicId);
            if (lastExportMs > 0L) {
                opts.dateFromSec = (int) (lastExportMs / 1000L);
            } else if (lastMsgId > 0) {
                opts.dateFromSec = 0;
            }
        }
        return opts;
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                long now = System.currentTimeMillis();
                List<ArchiveScheduleStore.ScheduleEntry> entries = ArchiveScheduleStore.getEntries();
                for (ArchiveScheduleStore.ScheduleEntry entry : entries) {
                    if (entry == null || !entry.enabled) {
                        continue;
                    }
                    long intervalMs = Math.max(1, entry.intervalDays) * DAY_MS;
                    if (now - entry.lastRunMs >= intervalMs) {
                        ArchiveModels.ArchiveOptions opts = buildOptionsForEntry(entry);
                        ChatArchiveService.startArchive(getApplicationContext(), opts);
                        ArchiveScheduleStore.markRan(entry.dialogId, entry.topicId, now);
                    }
                }
            } catch (Throwable t) {
                FileLog.e("HelixArchiveScheduleJobService execution error", t);
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
