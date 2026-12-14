package app.helixgram.privacy;

import android.text.TextUtils;

import androidx.exifinterface.media.ExifInterface;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;

import java.io.File;
import java.util.Locale;

import app.helixgram.HelixConfig;

public final class ExifStripper {

    private static final String[] SUPPORTED_EXTENSIONS = {
            ".jpg", ".jpeg", ".webp", ".png", ".heic"
    };

    private static final String[] TAGS_TO_STRIP = {
            // GPS & location
            ExifInterface.TAG_GPS_VERSION_ID,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_SATELLITES,
            ExifInterface.TAG_GPS_STATUS,
            ExifInterface.TAG_GPS_MEASURE_MODE,
            ExifInterface.TAG_GPS_DOP,
            ExifInterface.TAG_GPS_SPEED_REF,
            ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_TRACK_REF,
            ExifInterface.TAG_GPS_TRACK,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
            ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_MAP_DATUM,
            ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
            ExifInterface.TAG_GPS_DEST_LATITUDE,
            ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
            ExifInterface.TAG_GPS_DEST_LONGITUDE,
            ExifInterface.TAG_GPS_DEST_BEARING_REF,
            ExifInterface.TAG_GPS_DEST_BEARING,
            ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
            ExifInterface.TAG_GPS_DEST_DISTANCE,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_DIFFERENTIAL,
            ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
            // Device, camera, lens & software
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_SOFTWARE,
            ExifInterface.TAG_LENS_MAKE,
            ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_LENS_SPECIFICATION,
            ExifInterface.TAG_LENS_SERIAL_NUMBER,
            ExifInterface.TAG_BODY_SERIAL_NUMBER,
            ExifInterface.TAG_CAMERA_OWNER_NAME,
            ExifInterface.TAG_MAKER_NOTE,
            ExifInterface.TAG_IMAGE_UNIQUE_ID,
            // Timestamps & timezone offsets
            ExifInterface.TAG_DATETIME,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME,
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
            ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
            ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            // Author, comments, description & XMP
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_IMAGE_DESCRIPTION,
            ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_XMP
    };

    private ExifStripper() {
    }

    public static String stripMetadataToTempCopy(String inputPath) {
        if (TextUtils.isEmpty(inputPath) || !HelixConfig.stripExifOnSend.Bool()) {
            return inputPath;
        }

        File src = new File(inputPath);
        if (!src.isFile() || !src.canRead()) {
            return inputPath;
        }

        String ext = extractSupportedExtension(src.getName());
        if (ext == null) {
            return inputPath;
        }

        File cacheDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
        if (cacheDir == null || (!cacheDir.exists() && !cacheDir.mkdirs())) {
            return inputPath;
        }

        File tempFile = null;
        try {
            tempFile = File.createTempFile("helix_clean_", ext, cacheDir);
            if (!AndroidUtilities.copyFile(src, tempFile)) {
                deleteQuietly(tempFile);
                return inputPath;
            }

            ExifInterface exif = new ExifInterface(tempFile.getAbsolutePath());
            String orientation = exif.getAttribute(ExifInterface.TAG_ORIENTATION);

            for (String tag : TAGS_TO_STRIP) {
                exif.setAttribute(tag, null);
            }
            if (!TextUtils.isEmpty(orientation)) {
                exif.setAttribute(ExifInterface.TAG_ORIENTATION, orientation);
            }
            exif.saveAttributes();
            return tempFile.getAbsolutePath();
        } catch (Throwable t) {
            FileLog.e(t);
            deleteQuietly(tempFile);
            return inputPath;
        }
    }

    private static String extractSupportedExtension(String fileName) {
        if (TextUtils.isEmpty(fileName)) {
            return null;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (String ext : SUPPORTED_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                return ext;
            }
        }
        return null;
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
