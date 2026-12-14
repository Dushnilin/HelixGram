package app.helixgram.notes;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.text.TextUtils;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import app.helixgram.HelixConfig;

public final class ProfileHistoryDb extends SQLiteOpenHelper {

    public static final String FIELD_NAME = "name";
    public static final String FIELD_USERNAME = "username";
    public static final String FIELD_BIO = "bio";
    public static final String FIELD_PHOTO = "photo";

    private static final String DB_NAME = "helix_profile_history.db";
    private static final int DB_VERSION = 1;
    private static final int MAX_HISTORY_LIMIT = 100;

    private static final String TABLE_SNAPSHOT = "profile_snapshot";
    private static final String TABLE_CHANGES = "profile_changes";

    private static final Object INSTANCE_LOCK = new Object();
    private static final Object DB_LOCK = new Object();
    private static volatile ProfileHistoryDb instance;

    private static final ConcurrentHashMap<Long, String> USER_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Long, String> BIO_CACHE = new ConcurrentHashMap<>();

    public static class ChangeEntry {
        public long id;
        public long userId;
        public String field;
        public String oldValue;
        public String newValue;
        public long changedAt;
    }

    private ProfileHistoryDb(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    public static ProfileHistoryDb getInstance() {
        ProfileHistoryDb current = instance;
        if (current != null) {
            return current;
        }
        synchronized (INSTANCE_LOCK) {
            if (instance == null) {
                Context ctx = ApplicationLoader.applicationContext;
                if (ctx == null) {
                    return null;
                }
                instance = new ProfileHistoryDb(ctx);
            }
            return instance;
        }
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_SNAPSHOT + " ("
                        + "user_id INTEGER PRIMARY KEY, "
                        + "full_name TEXT, "
                        + "username TEXT, "
                        + "bio TEXT, "
                        + "photo_id INTEGER, "
                        + "updated_at INTEGER"
                        + ")"
        );
        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE_CHANGES + " ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + "user_id INTEGER, "
                        + "field TEXT, "
                        + "old_value TEXT, "
                        + "new_value TEXT, "
                        + "changed_at INTEGER"
                        + ")"
        );
        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_profile_changes_user_time ON "
                        + TABLE_CHANGES + "(user_id, changed_at DESC)"
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    public static void recordUserAsync(TLRPC.User user) {
        HelixConfig.ensureLoaded();
        if (!HelixConfig.enableProfileHistory.Bool()) {
            return;
        }
        if (user == null || user.min || user.id <= 0 || user.deleted || user instanceof TLRPC.TL_userEmpty) {
            return;
        }

        final long userId = user.id;
        final String fullName = buildFullName(user);
        final String username = resolveUsernameString(user);
        final long photoId = user.photo != null ? user.photo.photo_id : 0L;

        final String cacheToken = fullName + "\u0000" + username + "\u0000" + photoId;
        if (cacheToken.equals(USER_CACHE.get(userId))) {
            return;
        }
        USER_CACHE.put(userId, cacheToken);

        Utilities.globalQueue.postRunnable(() -> {
            ProfileHistoryDb helper = getInstance();
            if (helper == null) {
                USER_CACHE.remove(userId, cacheToken);
                return;
            }
            synchronized (DB_LOCK) {
                SQLiteDatabase db = helper.getWritableDatabase();
                long now = System.currentTimeMillis();
                db.beginTransaction();
                try (Cursor cursor = db.rawQuery(
                        "SELECT full_name, username, photo_id FROM " + TABLE_SNAPSHOT + " WHERE user_id = ?",
                        new String[]{String.valueOf(userId)}
                )) {
                    if (!cursor.moveToFirst()) {
                        ContentValues snap = new ContentValues();
                        snap.put("user_id", userId);
                        snap.put("full_name", fullName);
                        snap.put("username", username);
                        snap.putNull("bio");
                        snap.put("photo_id", photoId);
                        snap.put("updated_at", now);
                        db.insertWithOnConflict(TABLE_SNAPSHOT, null, snap, SQLiteDatabase.CONFLICT_REPLACE);
                    } else {
                        boolean hasPriorUserFields = !cursor.isNull(0);
                        if (hasPriorUserFields) {
                            String oldName = safe(cursor.getString(0));
                            String oldUsername = safe(cursor.getString(1));
                            long oldPhotoId = cursor.isNull(2) ? 0L : cursor.getLong(2);

                            if (!TextUtils.equals(oldName, fullName)) {
                                insertChange(db, userId, FIELD_NAME, oldName, fullName, now);
                            }
                            if (!TextUtils.equals(oldUsername, username)) {
                                insertChange(db, userId, FIELD_USERNAME, oldUsername, username, now);
                            }
                            if (oldPhotoId != photoId) {
                                insertChange(db, userId, FIELD_PHOTO, String.valueOf(oldPhotoId), String.valueOf(photoId), now);
                            }
                        }

                        ContentValues update = new ContentValues();
                        update.put("full_name", fullName);
                        update.put("username", username);
                        update.put("photo_id", photoId);
                        update.put("updated_at", now);
                        db.update(TABLE_SNAPSHOT, update, "user_id = ?", new String[]{String.valueOf(userId)});
                    }
                    db.setTransactionSuccessful();
                } catch (Throwable t) {
                    FileLog.e("HelixProfileHistory recordUserAsync failed", t);
                    USER_CACHE.remove(userId, cacheToken);
                } finally {
                    db.endTransaction();
                }
            }
        });
    }

    public static void recordBioAsync(long userId, String bio) {
        HelixConfig.ensureLoaded();
        if (!HelixConfig.enableProfileHistory.Bool() || userId <= 0) {
            return;
        }
        final String cleanBio = bio == null ? "" : bio.trim();
        if (cleanBio.equals(BIO_CACHE.get(userId))) {
            return;
        }
        BIO_CACHE.put(userId, cleanBio);

        Utilities.globalQueue.postRunnable(() -> {
            ProfileHistoryDb helper = getInstance();
            if (helper == null) {
                BIO_CACHE.remove(userId, cleanBio);
                return;
            }
            synchronized (DB_LOCK) {
                SQLiteDatabase db = helper.getWritableDatabase();
                long now = System.currentTimeMillis();
                db.beginTransaction();
                try (Cursor cursor = db.rawQuery(
                        "SELECT bio FROM " + TABLE_SNAPSHOT + " WHERE user_id = ?",
                        new String[]{String.valueOf(userId)}
                )) {
                    if (!cursor.moveToFirst()) {
                        ContentValues snap = new ContentValues();
                        snap.put("user_id", userId);
                        snap.putNull("full_name");
                        snap.putNull("username");
                        snap.put("bio", cleanBio);
                        snap.putNull("photo_id");
                        snap.put("updated_at", now);
                        db.insertWithOnConflict(TABLE_SNAPSHOT, null, snap, SQLiteDatabase.CONFLICT_REPLACE);
                    } else {
                        if (!cursor.isNull(0)) {
                            String oldBio = safe(cursor.getString(0));
                            if (!TextUtils.equals(oldBio, cleanBio)) {
                                insertChange(db, userId, FIELD_BIO, oldBio, cleanBio, now);
                            }
                        }
                        ContentValues update = new ContentValues();
                        update.put("bio", cleanBio);
                        update.put("updated_at", now);
                        db.update(TABLE_SNAPSHOT, update, "user_id = ?", new String[]{String.valueOf(userId)});
                    }
                    db.setTransactionSuccessful();
                } catch (Throwable t) {
                    FileLog.e("HelixProfileHistory recordBioAsync failed", t);
                    BIO_CACHE.remove(userId, cleanBio);
                } finally {
                    db.endTransaction();
                }
            }
        });
    }

    public static List<ChangeEntry> getHistory(long userId) {
        List<ChangeEntry> result = new ArrayList<>();
        if (userId <= 0) {
            return result;
        }
        ProfileHistoryDb helper = getInstance();
        if (helper == null) {
            return result;
        }
        synchronized (DB_LOCK) {
            SQLiteDatabase db = helper.getReadableDatabase();
            try (Cursor cursor = db.rawQuery(
                    "SELECT id, user_id, field, old_value, new_value, changed_at FROM " + TABLE_CHANGES
                            + " WHERE user_id = ? ORDER BY changed_at DESC, id DESC LIMIT " + MAX_HISTORY_LIMIT,
                    new String[]{String.valueOf(userId)}
            )) {
                while (cursor.moveToNext()) {
                    ChangeEntry entry = new ChangeEntry();
                    entry.id = cursor.getLong(0);
                    entry.userId = cursor.getLong(1);
                    entry.field = safe(cursor.getString(2));
                    entry.oldValue = safe(cursor.getString(3));
                    entry.newValue = safe(cursor.getString(4));
                    entry.changedAt = cursor.getLong(5);
                    result.add(entry);
                }
            } catch (Throwable t) {
                FileLog.e("HelixProfileHistory getHistory failed", t);
            }
        }
        return result;
    }

    public static void clearHistory(long userId) {
        if (userId <= 0) {
            return;
        }
        ProfileHistoryDb helper = getInstance();
        if (helper == null) {
            return;
        }
        synchronized (DB_LOCK) {
            try {
                SQLiteDatabase db = helper.getWritableDatabase();
                db.delete(TABLE_CHANGES, "user_id = ?", new String[]{String.valueOf(userId)});
            } catch (Throwable t) {
                FileLog.e("HelixProfileHistory clearHistory failed", t);
            }
        }
    }

    private static void insertChange(
            SQLiteDatabase db,
            long userId,
            String field,
            String oldValue,
            String newValue,
            long changedAt
    ) {
        ContentValues cv = new ContentValues();
        cv.put("user_id", userId);
        cv.put("field", field);
        cv.put("old_value", safe(oldValue));
        cv.put("new_value", safe(newValue));
        cv.put("changed_at", changedAt);
        db.insert(TABLE_CHANGES, null, cv);
    }

    private static String buildFullName(TLRPC.User user) {
        String first = user.first_name != null ? user.first_name.trim() : "";
        String last = user.last_name != null ? user.last_name.trim() : "";
        if (!first.isEmpty() && !last.isEmpty()) {
            return first + " " + last;
        }
        return !first.isEmpty() ? first : last;
    }

    private static String resolveUsernameString(TLRPC.User user) {
        List<String> handles = new ArrayList<>();
        List<String> seenLower = new ArrayList<>();
        addHandle(handles, seenLower, user.username);
        if (user.usernames != null) {
            for (int i = 0; i < user.usernames.size(); i++) {
                TLRPC.TL_username item = user.usernames.get(i);
                if (item != null && item.active) {
                    addHandle(handles, seenLower, item.username);
                }
            }
        }
        return TextUtils.join(", ", handles);
    }

    private static void addHandle(List<String> handles, List<String> seenLower, String raw) {
        if (TextUtils.isEmpty(raw)) {
            return;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return;
        }
        String bare = trimmed.startsWith("@") ? trimmed.substring(1) : trimmed;
        if (bare.isEmpty()) {
            return;
        }
        String lower = bare.toLowerCase(Locale.US);
        if (!seenLower.contains(lower)) {
            seenLower.add(lower);
            handles.add("@" + bare);
        }
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }
}
