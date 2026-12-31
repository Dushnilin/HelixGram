package app.helixgram.archive;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.LayoutHelper;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;

public class ArchiveViewerActivity extends BaseNekoSettingsActivity {

    private static final String TEMP_DIR_NAME = "helix_archive_view";

    private final List<ArchiveItem> archives = new ArrayList<>();
    private boolean loading = true;

    private int emptyRow = -1;
    private int itemsStartRow = -1;
    private int itemsEndRow = -1;
    private int footerShadowRow = -1;

    private static final class ArchiveItem {
        final String name;
        final File file;
        final Uri contentUri;
        final long size;
        final long modifiedMs;
        final boolean encrypted;

        ArchiveItem(String name, File file, Uri contentUri, long size, long modifiedMs, boolean encrypted) {
            this.name = name;
            this.file = file;
            this.contentUri = contentUri;
            this.size = size;
            this.modifiedMs = modifiedMs;
            this.encrypted = encrypted;
        }
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        loadArchivesAsync();
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        Context ctx = getParentActivity();
        if (ctx != null) {
            File root = new File(ctx.getCacheDir(), TEMP_DIR_NAME);
            Utilities.globalQueue.postRunnable(() -> deleteRecursively(root));
        }
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.HelixArchiveViewer);
    }

    @Override
    protected void updateRows() {
        super.updateRows();
        emptyRow = -1;
        itemsStartRow = -1;
        itemsEndRow = -1;
        footerShadowRow = -1;

        if (archives.isEmpty()) {
            if (!loading) {
                emptyRow = addRow();
            }
        } else {
            itemsStartRow = rowCount;
            for (int i = 0; i < archives.size(); i++) {
                addRow();
            }
            itemsEndRow = rowCount;
            footerShadowRow = addRow();
        }
    }

    @Override
    protected void onItemClick(View view, int position, float x, float y) {
        if (position < itemsStartRow || position >= itemsEndRow) {
            return;
        }
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        ArchiveItem item = archives.get(position - itemsStartRow);
        if (item.encrypted) {
            promptPasswordAndOpen(ctx, item);
        } else {
            extractAndOpen(ctx, item, null);
        }
    }

    @Override
    protected BaseListAdapter createAdapter(Context context) {
        return new ListAdapter(context);
    }

    @SuppressLint("NotifyDataSetChanged")
    private void loadArchivesAsync() {
        Context ctx = getParentActivity();
        if (ctx == null) {
            return;
        }
        Context appCtx = ctx.getApplicationContext();
        loading = true;
        Utilities.globalQueue.postRunnable(() -> {
            List<ArchiveItem> discovered = scanArchives(appCtx);
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished) {
                    return;
                }
                loading = false;
                archives.clear();
                archives.addAll(discovered);
                updateRows();
                if (listAdapter != null) {
                    listAdapter.notifyDataSetChanged();
                }
            });
        });
    }

    private List<ArchiveItem> scanArchives(Context ctx) {
        Map<String, ArchiveItem> byKey = new HashMap<>();

        List<File> dirs = new ArrayList<>();
        File downloadsDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "HelixGram/Archives");
        dirs.add(downloadsDir);
        File extFiles = ctx.getExternalFilesDir("Archives");
        if (extFiles != null) {
            dirs.add(extFiles);
        }
        dirs.add(new File(ctx.getCacheDir(), "Archives"));

        for (File dir : dirs) {
            if (dir == null || !dir.isDirectory()) {
                continue;
            }
            File[] files = dir.listFiles();
            if (files == null) {
                continue;
            }
            for (File f : files) {
                if (f != null && f.isFile() && f.getName().toLowerCase(Locale.US).endsWith(".zip")) {
                    String dedupKey = f.getName().toLowerCase(Locale.US) + "|" + f.length();
                    if (!byKey.containsKey(dedupKey)) {
                        boolean encrypted = EncryptedZipReader.isEncrypted(f);
                        byKey.put(dedupKey, new ArchiveItem(f.getName(), f, null, f.length(), f.lastModified(), encrypted));
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = ctx.getContentResolver();
            Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            String[] projection = {
                    MediaStore.MediaColumns._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED,
                    MediaStore.MediaColumns.RELATIVE_PATH
            };
            String selection = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?";
            String[] selectionArgs = {"%HelixGram/Archives%", "%.zip"};
            try (Cursor cursor = resolver.query(collection, projection, selection, selectionArgs, MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
                if (cursor != null) {
                    int idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
                    int nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
                    int sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
                    int modCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED);
                    while (cursor.moveToNext()) {
                        long id = cursor.getLong(idCol);
                        String name = cursor.getString(nameCol);
                        long size = cursor.getLong(sizeCol);
                        long modMs = cursor.getLong(modCol) * 1000L;
                        if (TextUtils.isEmpty(name)) {
                            continue;
                        }
                        String dedupKey = name.toLowerCase(Locale.US) + "|" + size;
                        if (!byKey.containsKey(dedupKey)) {
                            Uri uri = ContentUris.withAppendedId(collection, id);
                            boolean encrypted = probeMediaStoreEncrypted(resolver, uri, ctx);
                            byKey.put(dedupKey, new ArchiveItem(name, null, uri, size, modMs, encrypted));
                        }
                    }
                }
            } catch (Throwable t) {
                FileLog.e("HelixArchiveViewer MediaStore scan error", t);
            }
        }

        List<ArchiveItem> list = new ArrayList<>(byKey.values());
        Collections.sort(list, (a, b) -> Long.compare(b.modifiedMs, a.modifiedMs));
        return list;
    }

    private boolean probeMediaStoreEncrypted(ContentResolver resolver, Uri uri, Context ctx) {
        File tmp = null;
        try {
            tmp = File.createTempFile("hx_probe_", ".zip", ctx.getCacheDir());
            try (InputStream in = resolver.openInputStream(uri);
                 OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 32768)) {
                if (in == null) {
                    return false;
                }
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
            }
            return EncryptedZipReader.isEncrypted(tmp);
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (tmp != null && tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private void promptPasswordAndOpen(Context ctx, ArchiveItem item) {
        AlertDialog.Builder builder = new AlertDialog.Builder(ctx, resourcesProvider);
        builder.setTitle(getString(R.string.HelixArchiveViewerPasswordTitle));

        FrameLayout container = new FrameLayout(ctx);
        EditText passwordInput = new EditText(ctx);
        passwordInput.setSingleLine(true);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setHint(getString(R.string.HelixArchiveViewerPasswordHint));
        passwordInput.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        passwordInput.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        container.addView(passwordInput, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 8, 24, 8));
        builder.setView(container);

        builder.setPositiveButton(getString(R.string.OK), (dialog, which) -> {
            String pwd = passwordInput.getText() != null ? passwordInput.getText().toString() : "";
            extractAndOpen(ctx, item, pwd.toCharArray());
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void extractAndOpen(Context ctx, ArchiveItem item, char[] password) {
        AlertDialog progressDialog = new AlertDialog(ctx, AlertDialog.ALERT_TYPE_SPINNER, resourcesProvider);
        progressDialog.setCanCancel(false);
        showDialog(progressDialog);

        Context appCtx = ctx.getApplicationContext();
        Utilities.globalQueue.postRunnable(() -> {
            File extractDir = null;
            File copiedSource = null;
            try {
                File zipFile = item.file;
                if (zipFile == null && item.contentUri != null) {
                    copiedSource = File.createTempFile("hx_src_", ".zip", appCtx.getCacheDir());
                    try (InputStream in = appCtx.getContentResolver().openInputStream(item.contentUri);
                         OutputStream out = new BufferedOutputStream(new FileOutputStream(copiedSource), 65536)) {
                        if (in == null) {
                            throw new IOException("Cannot open archive stream");
                        }
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            out.write(buf, 0, n);
                        }
                    }
                    zipFile = copiedSource;
                }
                if (zipFile == null || !zipFile.isFile()) {
                    throw new IOException("Archive file unavailable");
                }

                String hash = computeHash(item.name + "_" + item.size + "_" + item.modifiedMs);
                extractDir = new File(new File(appCtx.getCacheDir(), TEMP_DIR_NAME), hash);
                deleteRecursively(extractDir);
                EncryptedZipReader.extractAll(zipFile, extractDir, password);

                File finalExtractDir = extractDir;
                AndroidUtilities.runOnUIThread(() -> {
                    progressDialog.dismiss();
                    if (!isFinished) {
                        presentFragment(new ArchiveContentFragment(item.name, finalExtractDir));
                    } else {
                        Utilities.globalQueue.postRunnable(() -> deleteRecursively(finalExtractDir));
                    }
                });
            } catch (EncryptedZipReader.WrongPasswordException wpe) {
                File failedDir = extractDir;
                Utilities.globalQueue.postRunnable(() -> deleteRecursively(failedDir));
                AndroidUtilities.runOnUIThread(() -> {
                    progressDialog.dismiss();
                    Toast.makeText(ctx, getString(R.string.HelixArchiveViewerWrongPassword), Toast.LENGTH_SHORT).show();
                });
            } catch (Throwable t) {
                FileLog.e("HelixArchiveViewer extract error", t);
                File failedDir = extractDir;
                Utilities.globalQueue.postRunnable(() -> deleteRecursively(failedDir));
                AndroidUtilities.runOnUIThread(() -> {
                    progressDialog.dismiss();
                    String msg = item.encrypted
                            ? getString(R.string.HelixArchiveViewerWrongPassword)
                            : LocaleController.formatString(R.string.HelixArchiveFailed, t.getMessage() != null ? t.getMessage() : "Error");
                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
                });
            } finally {
                if (copiedSource != null && copiedSource.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    copiedSource.delete();
                }
            }
        });
    }

    private static String computeHash(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8 && i < bytes.length; i++) {
                sb.append(String.format(Locale.US, "%02x", bytes[i] & 0xFF));
            }
            return sb.toString();
        } catch (Exception ignored) {
            return Long.toHexString(System.currentTimeMillis());
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, boolean partial) {
            int type = holder.getItemViewType();
            if (type == TYPE_DETAIL_SETTINGS && position >= itemsStartRow && position < itemsEndRow) {
                TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                ArchiveItem item = archives.get(position - itemsStartRow);
                boolean divider = position < itemsEndRow - 1;
                String title = item.encrypted ? ("\uD83D\uDD12 " + item.name) : item.name;
                String dateStr = item.modifiedMs > 0L ? LocaleController.formatDateTime(item.modifiedMs / 1000L, true) : "";
                String subtitle = AndroidUtilities.formatFileSize(item.size)
                        + (TextUtils.isEmpty(dateStr) ? "" : (" • " + dateStr))
                        + (item.encrypted ? " • AES-256" : "");
                cell.setTextAndValue(title, subtitle, divider);
            } else if (type == TYPE_INFO_PRIVACY && position == emptyRow) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setText(getString(R.string.HelixArchiveViewerEmpty));
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == TYPE_DETAIL_SETTINGS;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == emptyRow) {
                return TYPE_INFO_PRIVACY;
            }
            if (position >= itemsStartRow && position < itemsEndRow) {
                return TYPE_DETAIL_SETTINGS;
            }
            return TYPE_SHADOW;
        }
    }

    private static final class ArchiveContentFragment extends BaseFragment {

        private static final int MENU_SEARCH = 1;

        private final String archiveTitle;
        private final File extractDir;

        private WebView webView;
        private TextView textPreview;
        private String fullFallbackText;

        ArchiveContentFragment(String archiveTitle, File extractDir) {
            this.archiveTitle = archiveTitle;
            this.extractDir = extractDir;
        }

        @Override
        public void onFragmentDestroy() {
            if (webView != null) {
                webView.stopLoading();
                ViewGroup parent = (ViewGroup) webView.getParent();
                if (parent != null) {
                    parent.removeView(webView);
                }
                webView.destroy();
                webView = null;
            }
            Utilities.globalQueue.postRunnable(() -> deleteRecursively(extractDir));
            super.onFragmentDestroy();
        }

        @Override
        public boolean isSupportEdgeToEdge() {
            return true;
        }

        @Override
        public void onInsets(int left, int top, int right, int bottom) {
            if (fragmentView != null) {
                fragmentView.setPadding(left, 0, right, bottom);
            }
        }

        @Override
        public ActionBar createActionBar(Context context) {
            ActionBar bar = super.createActionBar(context);
            bar.setBackButtonImage(R.drawable.ic_ab_back);
            bar.setTitle(archiveTitle);
            ActionBarMenu menu = bar.createMenu();
            ActionBarMenuItem searchItem = menu.addItem(MENU_SEARCH, R.drawable.ic_ab_search_solar)
                    .setIsSearchField(true)
                    .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                        @Override
                        public void onSearchCollapse() {
                            if (webView != null) {
                                webView.clearMatches();
                            } else if (textPreview != null && fullFallbackText != null) {
                                textPreview.setText(fullFallbackText);
                            }
                        }

                        @Override
                        public void onTextChanged(EditText editText) {
                            String query = editText.getText() != null ? editText.getText().toString() : "";
                            if (webView != null) {
                                if (TextUtils.isEmpty(query)) {
                                    webView.clearMatches();
                                } else {
                                    webView.findAllAsync(query);
                                }
                            } else if (textPreview != null) {
                                filterFallbackText(query);
                            }
                        }

                        @Override
                        public void onSearchPressed(EditText editText) {
                            if (webView != null) {
                                webView.findNext(true);
                            }
                        }
                    });
            searchItem.setSearchFieldHint(getString(R.string.HelixArchiveViewerSearchHint));
            bar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
                @Override
                public void onItemClick(int id) {
                    if (id == -1) {
                        finishFragment();
                    }
                }
            });
            return bar;
        }

        @SuppressLint("SetJavaScriptEnabled")
        @Override
        public View createView(Context context) {
            FrameLayout root = new FrameLayout(context);
            root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, getResourceProvider()));
            fragmentView = root;

            File indexFile = new File(extractDir, "index.html");
            if (indexFile.isFile()) {
                webView = new WebView(context);
                WebSettings settings = webView.getSettings();
                settings.setJavaScriptEnabled(true);
                settings.setAllowFileAccess(true);
                settings.setAllowFileAccessFromFileURLs(true);
                settings.setDomStorageEnabled(true);
                settings.setBuiltInZoomControls(true);
                settings.setDisplayZoomControls(false);
                webView.loadUrl(Uri.fromFile(indexFile).toString());
                root.addView(webView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            } else {
                ScrollView scrollView = new ScrollView(context);
                LinearLayout layout = new LinearLayout(context);
                layout.setOrientation(LinearLayout.VERTICAL);
                layout.setPadding(dp(16), dp(12), dp(16), dp(24));

                textPreview = new TextView(context);
                textPreview.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                textPreview.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, getResourceProvider()));
                textPreview.setTextIsSelectable(true);
                fullFallbackText = buildFallbackContent();
                textPreview.setText(fullFallbackText);
                layout.addView(textPreview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                scrollView.addView(layout, LayoutHelper.createScroll(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.TOP));
                root.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            }
            return fragmentView;
        }

        private String buildFallbackContent() {
            StringBuilder sb = new StringBuilder();
            List<File> allFiles = new ArrayList<>();
            collectFiles(extractDir, allFiles);
            sb.append("Files (").append(allFiles.size()).append("):\n");
            for (File f : allFiles) {
                String rel = f.getAbsolutePath().substring(extractDir.getAbsolutePath().length());
                if (rel.startsWith(File.separator)) {
                    rel = rel.substring(1);
                }
                sb.append("• ").append(rel).append(" (").append(AndroidUtilities.formatFileSize(f.length())).append(")\n");
            }
            File jsonFile = new File(extractDir, "messages.json");
            if (jsonFile.isFile()) {
                sb.append("\n--- messages.json ---\n");
                sb.append(readTextTruncated(jsonFile, 256 * 1024));
            } else {
                File mdFile = new File(extractDir, "chat.md");
                if (mdFile.isFile()) {
                    sb.append("\n--- chat.md ---\n");
                    sb.append(readTextTruncated(mdFile, 256 * 1024));
                }
            }
            return sb.toString();
        }

        private void filterFallbackText(String query) {
            if (fullFallbackText == null || textPreview == null) {
                return;
            }
            if (TextUtils.isEmpty(query)) {
                textPreview.setText(fullFallbackText);
                return;
            }
            String lowerQ = query.toLowerCase(Locale.ROOT);
            StringBuilder filtered = new StringBuilder();
            String[] lines = fullFallbackText.split("\n");
            for (String line : lines) {
                if (line.toLowerCase(Locale.ROOT).contains(lowerQ)) {
                    filtered.append(line).append('\n');
                }
            }
            textPreview.setText(filtered.length() > 0 ? filtered.toString() : fullFallbackText);
        }

        private static void collectFiles(File dir, List<File> out) {
            if (dir == null || !dir.isDirectory()) {
                return;
            }
            File[] children = dir.listFiles();
            if (children == null) {
                return;
            }
            for (File child : children) {
                if (child.isDirectory()) {
                    collectFiles(child, out);
                } else {
                    out.add(child);
                }
            }
        }

        private static String readTextTruncated(File file, int maxBytes) {
            try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int total = 0;
                int n;
                while (total < maxBytes && (n = in.read(buf, 0, Math.min(buf.length, maxBytes - total))) != -1) {
                    baos.write(buf, 0, n);
                    total += n;
                }
                return new String(baos.toByteArray(), StandardCharsets.UTF_8);
            } catch (IOException e) {
                return "Failed to read file: " + e.getMessage();
            }
        }
    }
}
