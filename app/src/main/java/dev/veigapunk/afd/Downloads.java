package dev.veigapunk.afd;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Locale;

/** Puts finished files into the phone's Downloads folder. */
final class Downloads {
    private Downloads() { }

    /** Null when the file is neither video nor sound: a page must not be able to drop anything else there. */
    static Job.Saved save(Context c, File file) throws IOException {
        String type = type(file.getName());
        if (type == null) return null;
        ContentResolver r = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, file.getName());
        v.put(MediaStore.MediaColumns.MIME_TYPE, type);
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Downloads is not available");
        try {
            try (OutputStream out = r.openOutputStream(uri)) {
                if (out == null) throw new IOException("Downloads is not available");
                Files.copy(file.toPath(), out);
            }
            v.clear();
            v.put(MediaStore.MediaColumns.IS_PENDING, 0);
            r.update(uri, v, null, null);
        } catch (IOException | RuntimeException e) {
            r.delete(uri, null, null);
            throw e;
        }
        return new Job.Saved(uri, file.getName(), type, file.length());
    }

    private static String type(String name) {
        String end = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (end.equals("opus")) return "audio/ogg";
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(end);
        return type != null && (type.startsWith("video/") || type.startsWith("audio/")) ? type : null;
    }
}
