package app.helixgram.backup;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.DocumentSelectActivity;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import javax.crypto.AEADBadTagException;

public final class HelixBackupDialog {

    private static final int REQUEST_PICK_BACKUP = 74211;
    private static final String BACKUP_EXT = ".helixbackup";

    private static final class BackupCandidate {
        final String displayName;
        final String subtitle;
        final File file;
        final Uri uri;
        final long modifiedTime;

        BackupCandidate(String displayName, String subtitle, File file, Uri uri, long modifiedTime) {
            this.displayName = displayName;
            this.subtitle = subtitle;
            this.file = file;
            this.uri = uri;
            this.modifiedTime = modifiedTime;
        }
    }

    private HelixBackupDialog() {
    }

    public static void show(BaseFragment fragment, Context ctx, Theme.ResourcesProvider rp) {
        Context context = ctx != null ? ctx : (fragment != null ? fragment.getParentActivity() : null);
        if (context == null) {
            return;
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context, rp);
        builder.setTitle("Резервное копирование HelixGram");
        builder.setItems(new CharSequence[]{
                "Экспорт .helixbackup",
                "Импорт .helixbackup"
        }, (dialog, which) -> {
            if (which == 0) {
                showExportDialog(fragment, context, rp);
            } else if (which == 1) {
                showImportPicker(fragment, context, rp);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialogSafe(fragment, builder.create());
    }

    private static void showExportDialog(BaseFragment fragment, Context ctx, Theme.ResourcesProvider rp) {
        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(8), dp(22), dp(4));

        EditText passwordInput = createPasswordInput(ctx, "Пароль шифрования (мин. 4 символа)", rp);
        container.addView(passwordInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));

        CheckBoxCell includeSecretsCell = new CheckBoxCell(ctx, CheckBoxCell.TYPE_CHECK_BOX_DEFAULT, 4, rp);
        includeSecretsCell.setText("Включить API-ключи", "", false, false);
        includeSecretsCell.setBackground(Theme.getSelectorDrawable(false));
        includeSecretsCell.setOnClickListener(v -> includeSecretsCell.setChecked(!includeSecretsCell.isChecked(), true));
        container.addView(includeSecretsCell, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle("Экспорт .helixbackup");
        builder.setMessage("Контейнер шифруется AES-256-GCM (PBKDF2-SHA256, 120 000 итераций).");
        builder.setView(container);
        builder.setPositiveButton("Экспортировать", null);
        builder.setNegativeButton(getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            View positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (positiveBtn != null) {
                positiveBtn.setOnClickListener(v -> {
                    String password = passwordInput.getText() != null ? passwordInput.getText().toString() : "";
                    if (password.length() < 4) {
                        AndroidUtilities.shakeView(passwordInput);
                        Toast.makeText(ctx, "Пароль должен быть не короче 4 символов", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean includeSecrets = includeSecretsCell.isChecked();
                    dialog.dismiss();
                    runExport(fragment, ctx, rp, password, includeSecrets);
                });
            }
            passwordInput.requestFocus();
            AndroidUtilities.showKeyboard(passwordInput);
        });
        showDialogSafe(fragment, dialog);
    }

    private static void runExport(
            BaseFragment fragment,
            Context ctx,
            Theme.ResourcesProvider rp,
            String password,
            boolean includeSecrets
    ) {
        AlertDialog progressDialog = new AlertDialog(ctx, AlertDialog.ALERT_TYPE_SPINNER);
        progressDialog.setCanCancel(false);
        progressDialog.show();

        Utilities.globalQueue.postRunnable(() -> {
            try {
                File backupFile = HelixBackupManager.exportBackup(ctx, password, includeSecrets);
                AndroidUtilities.runOnUIThread(() -> {
                    dismissQuietly(progressDialog);
                    showExportSuccessDialog(fragment, ctx, rp, backupFile);
                });
            } catch (Throwable t) {
                FileLog.e("HelixBackupDialog export failed", t);
                AndroidUtilities.runOnUIThread(() -> {
                    dismissQuietly(progressDialog);
                    String msg = !TextUtils.isEmpty(t.getMessage()) ? t.getMessage() : t.getClass().getSimpleName();
                    showMessageDialog(fragment, ctx, rp, "Ошибка экспорта", msg);
                });
            }
        });
    }

    private static void showExportSuccessDialog(
            BaseFragment fragment,
            Context ctx,
            Theme.ResourcesProvider rp,
            File backupFile
    ) {
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle("Резервная копия создана");
        builder.setMessage("Файл сохранён в:\nDownloads/HelixGram/Backups/" + backupFile.getName()
                + "\n\nЛокальная копия:\n" + backupFile.getAbsolutePath());
        builder.setPositiveButton("Отправить в Избранное", (dialog, which) -> {
            int account = fragment != null ? fragment.getCurrentAccount() : UserConfig.selectedAccount;
            long selfUserId = UserConfig.getInstance(account).getClientUserId();
            if (selfUserId == 0) {
                Toast.makeText(ctx, "Не найден текущий аккаунт", Toast.LENGTH_SHORT).show();
                return;
            }
            SendMessagesHelper.prepareSendingDocument(
                    AccountInstance.getInstance(account),
                    backupFile.getAbsolutePath(),
                    backupFile.getAbsolutePath(),
                    null,
                    "HelixGram Backup: " + backupFile.getName(),
                    "application/octet-stream",
                    selfUserId,
                    null,
                    null,
                    null,
                    null,
                    null,
                    true,
                    0,
                    null,
                    null,
                    false
            );
            Toast.makeText(ctx, "Отправлено в Избранное", Toast.LENGTH_SHORT).show();
        });
        builder.setNegativeButton("Закрыть", null);
        showDialogSafe(fragment, builder.create());
    }

    private static void showImportPicker(BaseFragment fragment, Context ctx, Theme.ResourcesProvider rp) {
        AlertDialog progressDialog = new AlertDialog(ctx, AlertDialog.ALERT_TYPE_SPINNER);
        progressDialog.setCanCancel(false);
        progressDialog.show();

        Utilities.globalQueue.postRunnable(() -> {
            List<BackupCandidate> candidates = scanBackupFiles(ctx);
            AndroidUtilities.runOnUIThread(() -> {
                dismissQuietly(progressDialog);

                ArrayList<CharSequence> labels = new ArrayList<>();
                for (int i = 0; i < candidates.size(); i++) {
                    BackupCandidate c = candidates.get(i);
                    labels.add(c.displayName + " (" + c.subtitle + ")");
                }
                labels.add("Выбрать любой файл...");

                AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
                builder.setTitle("Выберите резервную копию");
                builder.setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> {
                    if (which >= 0 && which < candidates.size()) {
                        BackupCandidate chosen = candidates.get(which);
                        promptPasswordAndImport(fragment, ctx, rp, chosen.file, chosen.uri, chosen.displayName);
                    } else {
                        launchExternalFilePicker(fragment, ctx, rp);
                    }
                });
                builder.setNegativeButton(getString(R.string.Cancel), null);
                showDialogSafe(fragment, builder.create());
            });
        });
    }

    private static void launchExternalFilePicker(BaseFragment fragment, Context ctx, Theme.ResourcesProvider rp) {
        Activity activity = fragment != null ? fragment.getParentActivity() : (ctx instanceof Activity ? (Activity) ctx : null);
        if (activity != null) {
            final NotificationCenter.NotificationCenterDelegate[] holder = new NotificationCenter.NotificationCenterDelegate[1];
            holder[0] = (id, account, args) -> {
                if (id != NotificationCenter.onActivityResultReceived || args == null || args.length < 3) {
                    return;
                }
                int reqCode = (int) args[0];
                if (reqCode != REQUEST_PICK_BACKUP) {
                    return;
                }
                NotificationCenter.getGlobalInstance().removeObserver(holder[0], NotificationCenter.onActivityResultReceived);
                int resultCode = (int) args[1];
                Intent data = (Intent) args[2];
                if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                    Uri uri = data.getData();
                    promptPasswordAndImport(fragment, ctx, rp, null, uri, uri.getLastPathSegment());
                }
            };
            NotificationCenter.getGlobalInstance().addObserver(holder[0], NotificationCenter.onActivityResultReceived);

            try {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                if (fragment != null) {
                    fragment.startActivityForResult(intent, REQUEST_PICK_BACKUP);
                } else {
                    activity.startActivityForResult(intent, REQUEST_PICK_BACKUP);
                }
                return;
            } catch (Throwable t) {
                NotificationCenter.getGlobalInstance().removeObserver(holder[0], NotificationCenter.onActivityResultReceived);
                FileLog.e("HelixBackupDialog SAF picker failed, trying DocumentSelectActivity", t);
            }
        }

        if (fragment != null) {
            DocumentSelectActivity docActivity = new DocumentSelectActivity(false);
            docActivity.setAllowPhoto(false);
            docActivity.setMaxSelectedFiles(1);
            docActivity.setDelegate(new DocumentSelectActivity.DocumentSelectActivityDelegate() {
                @Override
                public void didSelectFiles(DocumentSelectActivity act, ArrayList<String> files, String caption, boolean notify, int scheduleDate) {
                    act.finishFragment();
                    if (files != null && !files.isEmpty()) {
                        File f = new File(files.get(0));
                        promptPasswordAndImport(fragment, ctx, rp, f, null, f.getName());
                    }
                }

                @Override
                public void didSelectPhotos(ArrayList<SendMessagesHelper.SendingMediaInfo> photos, boolean notify, int scheduleDate) {
                }

                @Override
                public void startDocumentSelectActivity() {
                }
            });
            fragment.presentFragment(docActivity);
        } else {
            Toast.makeText(ctx, "Не удалось открыть выбор файла", Toast.LENGTH_SHORT).show();
        }
    }

    private static void promptPasswordAndImport(
            BaseFragment fragment,
            Context ctx,
            Theme.ResourcesProvider rp,
            File file,
            Uri uri,
            String displayName
    ) {
        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(8), dp(22), dp(4));

        EditText passwordInput = createPasswordInput(ctx, "Пароль от резервной копии", rp);
        container.addView(passwordInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle("Импорт .helixbackup");
        if (!TextUtils.isEmpty(displayName)) {
            builder.setSubtitle(displayName);
        }
        builder.setView(container);
        builder.setPositiveButton("Восстановить", null);
        builder.setNegativeButton(getString(R.string.Cancel), null);

        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            View positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (positiveBtn != null) {
                positiveBtn.setOnClickListener(v -> {
                    String password = passwordInput.getText() != null ? passwordInput.getText().toString() : "";
                    if (password.isEmpty()) {
                        AndroidUtilities.shakeView(passwordInput);
                        Toast.makeText(ctx, "Введите пароль", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    dialog.dismiss();
                    runImport(fragment, ctx, rp, file, uri, password);
                });
            }
            passwordInput.requestFocus();
            AndroidUtilities.showKeyboard(passwordInput);
        });
        showDialogSafe(fragment, dialog);
    }

    private static void runImport(
            BaseFragment fragment,
            Context ctx,
            Theme.ResourcesProvider rp,
            File file,
            Uri uri,
            String password
    ) {
        AlertDialog progressDialog = new AlertDialog(ctx, AlertDialog.ALERT_TYPE_SPINNER);
        progressDialog.setCanCancel(false);
        progressDialog.show();

        Utilities.globalQueue.postRunnable(() -> {
            try (InputStream in = openBackupStream(ctx, file, uri)) {
                if (in == null) {
                    throw new IllegalStateException("Не удалось открыть выбранный файл");
                }
                HelixBackupManager.ImportReport report = HelixBackupManager.importBackup(ctx, in, password);
                AndroidUtilities.runOnUIThread(() -> {
                    dismissQuietly(progressDialog);
                    String summary = "Восстановлено:\n"
                            + "• Настройки: " + report.settingsCount + "\n"
                            + "• Заметки о чатах: " + report.notesCount + "\n"
                            + "• Скрытые чаты (Vault): " + report.vaultCount + "\n"
                            + "• Закладки: " + report.bookmarksCount + "\n"
                            + "• Быстрые ответы: " + report.snippetsCount + "\n"
                            + "• Фильтры и правила: " + report.filtersCount;
                    showMessageDialog(fragment, ctx, rp, "Импорт завершён", summary);
                });
            } catch (Throwable t) {
                FileLog.e("HelixBackupDialog import failed", t);
                AndroidUtilities.runOnUIThread(() -> {
                    dismissQuietly(progressDialog);
                    String msg;
                    if (t instanceof AEADBadTagException) {
                        msg = "Неверный пароль или файл повреждён.";
                    } else if (!TextUtils.isEmpty(t.getMessage())) {
                        msg = t.getMessage();
                    } else {
                        msg = t.getClass().getSimpleName();
                    }
                    showMessageDialog(fragment, ctx, rp, "Ошибка импорта", msg);
                });
            }
        });
    }

    private static InputStream openBackupStream(Context ctx, File file, Uri uri) throws Exception {
        if (file != null) {
            return new FileInputStream(file);
        }
        if (uri != null) {
            return ctx.getContentResolver().openInputStream(uri);
        }
        return null;
    }

    private static List<BackupCandidate> scanBackupFiles(Context ctx) {
        LinkedHashMap<String, BackupCandidate> found = new LinkedHashMap<>();

        File publicDir = new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "HelixGram/Backups"
        );
        collectFromDirectory(publicDir, "Downloads", found);

        File privateDir = ctx.getExternalFilesDir("Backups");
        collectFromDirectory(privateDir, "App Backups", found);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                String[] projection = {
                        MediaStore.Downloads._ID,
                        MediaStore.Downloads.DISPLAY_NAME,
                        MediaStore.Downloads.DATE_MODIFIED
                };
                String selection = MediaStore.Downloads.DISPLAY_NAME + " LIKE ?";
                String[] selectionArgs = {"%" + BACKUP_EXT};
                String sortOrder = MediaStore.Downloads.DATE_MODIFIED + " DESC";
                try (Cursor c = ctx.getContentResolver().query(collection, projection, selection, selectionArgs, sortOrder)) {
                    if (c != null) {
                        int idCol = c.getColumnIndexOrThrow(MediaStore.Downloads._ID);
                        int nameCol = c.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME);
                        int modCol = c.getColumnIndexOrThrow(MediaStore.Downloads.DATE_MODIFIED);
                        while (c.moveToNext()) {
                            long id = c.getLong(idCol);
                            String name = c.getString(nameCol);
                            long modMs = c.getLong(modCol) * 1000L;
                            if (!TextUtils.isEmpty(name) && !found.containsKey(name)) {
                                Uri itemUri = ContentUris.withAppendedId(collection, id);
                                found.put(name, new BackupCandidate(name, "Downloads", null, itemUri, modMs));
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                FileLog.e("HelixBackupDialog MediaStore scan failed", t);
            }
        }

        ArrayList<BackupCandidate> result = new ArrayList<>(found.values());
        Collections.sort(result, (a, b) -> Long.compare(b.modifiedTime, a.modifiedTime));
        return result;
    }

    private static void collectFromDirectory(File dir, String label, LinkedHashMap<String, BackupCandidate> out) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        for (int i = 0; i < files.length; i++) {
            File f = files[i];
            if (f.isFile() && f.getName().toLowerCase().endsWith(BACKUP_EXT)) {
                if (!out.containsKey(f.getName())) {
                    out.put(f.getName(), new BackupCandidate(f.getName(), label, f, null, f.lastModified()));
                }
            }
        }
    }

    private static EditText createPasswordInput(Context ctx, String hint, Theme.ResourcesProvider rp) {
        EditText editText = new EditText(ctx);
        editText.setHint(hint);
        editText.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, rp));
        editText.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, rp));
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        editText.setSingleLine(true);
        editText.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        editText.setPadding(dp(12), dp(10), dp(12), dp(10));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextBlack, rp), 12));
        bg.setStroke(dp(1), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_dialogTextGray3, rp), 64));
        editText.setBackground(bg);
        return editText;
    }

    private static void showMessageDialog(
            BaseFragment fragment,
            Context ctx,
            Theme.ResourcesProvider rp,
            String title,
            String message
    ) {
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, rp);
        builder.setTitle(title);
        builder.setMessage(message);
        builder.setPositiveButton("OK", null);
        showDialogSafe(fragment, builder.create());
    }

    private static void showDialogSafe(BaseFragment fragment, AlertDialog dialog) {
        if (fragment != null) {
            fragment.showDialog(dialog);
        } else {
            dialog.show();
        }
    }

    private static void dismissQuietly(AlertDialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable ignored) {
        }
    }
}
