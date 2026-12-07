package com.example.androidmessenger.utils;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import com.cloudinary.android.MediaManager;
import com.cloudinary.android.callback.ErrorInfo;
import com.cloudinary.android.callback.UploadCallback;
import com.example.androidmessenger.MyApp;
import com.example.androidmessenger.message.Message;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Вложения: чтение выбранного файла, загрузка в Cloudinary и мелкие помощники для показа.
 */
public class MediaUtil {

    // Ограничения бесплатного тарифа Cloudinary: до 10 МБ на картинку и документ, до 100 МБ на видео
    public static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    public static final long MAX_VIDEO_BYTES = 100L * 1024 * 1024;

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static class FileInfo {
        public String name = "file";
        public String mime = "application/octet-stream";
        public long size = -1;
    }

    public interface CopyCallback {
        void onReady(File file);

        void onError(String message);
    }

    public interface UploadListener {
        void onProgress(int percent);

        void onSuccess(String url);

        void onError(String message);
    }

    private static class TooBigException extends IOException {
    }

    // Имя, тип и размер файла по его Uri (быстрый запрос, можно из главного потока)
    public static FileInfo queryInfo(Context context, Uri uri) {
        FileInfo info = new FileInfo();
        String mime = context.getContentResolver().getType(uri);
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIdx >= 0 && !c.isNull(nameIdx)) info.name = c.getString(nameIdx);
                int sizeIdx = c.getColumnIndex(OpenableColumns.SIZE);
                if (sizeIdx >= 0 && !c.isNull(sizeIdx)) info.size = c.getLong(sizeIdx);
            }
        } catch (Exception ignored) {
            // имя и размер останутся по умолчанию
        }
        info.mime = mime != null ? mime : guessMime(info.name);
        return info;
    }

    private static String guessMime(String name) {
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
        }
        return "application/octet-stream";
    }

    // По типу файла решаем, как его показывать в чате
    public static String typeForMime(String mime) {
        if (mime == null) return Message.TYPE_FILE;
        if (mime.startsWith("image/") && !mime.contains("svg")) return Message.TYPE_IMAGE;
        if (mime.startsWith("video/")) return Message.TYPE_VIDEO;
        return Message.TYPE_FILE;
    }

    /**
     * Копирует выбранный файл в кэш приложения (в фоне). Так загрузка не зависит от того,
     * сколько живёт доступ к исходному Uri. Файл больше maxBytes отклоняется.
     */
    public static void copyToCache(Context context, Uri uri, long maxBytes, CopyCallback callback) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            File dir = new File(app.getCacheDir(), "upload");
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File out = new File(dir, "u" + System.nanoTime());
            try (InputStream in = app.getContentResolver().openInputStream(uri);
                 OutputStream os = new FileOutputStream(out)) {
                if (in == null) throw new IOException("Не удалось открыть файл");
                byte[] buffer = new byte[16 * 1024];
                long total = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) throw new TooBigException();
                    os.write(buffer, 0, read);
                }
            } catch (TooBigException e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                MAIN.post(() -> callback.onError("Файл слишком большой (не больше "
                        + formatSize(maxBytes) + ")"));
                return;
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                MAIN.post(() -> callback.onError("Не удалось прочитать файл"));
                return;
            }
            MAIN.post(() -> callback.onReady(out));
        });
    }

    // Имя файла в облаке: уникальное, для документов с исходным расширением (чтобы открывался как .docx, .pdf ...)
    public static String publicId(String type, String uid, String originalName) {
        String shortUid = uid.length() > 8 ? uid.substring(0, 8) : uid;
        String base = type + "_" + shortUid + "_" + System.currentTimeMillis();
        if (!Message.TYPE_FILE.equals(type)) return base;

        String safe = originalName.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.length() > 40) safe = safe.substring(safe.length() - 40);   // хвост, чтобы расширение не потерялось
        return base + "_" + safe;
    }

    /**
     * Загружает файл в Cloudinary. resourceType: "image", "video" (в том числе для звука) или "raw" (документы).
     * Возвращает id запроса - по нему загрузку можно отменить.
     */
    public static String upload(File file, String resourceType, String publicId, UploadListener listener) {
        return MediaManager.get().upload(file.getAbsolutePath())
                .unsigned(MyApp.UPLOAD_PRESET)
                .option("resource_type", resourceType)
                .option("public_id", publicId)
                .callback(new UploadCallback() {
                    @Override
                    public void onStart(String requestId) {
                    }

                    @Override
                    public void onProgress(String requestId, long bytes, long totalBytes) {
                        if (totalBytes <= 0) return;
                        int percent = (int) (bytes * 100 / totalBytes);
                        MAIN.post(() -> listener.onProgress(percent));
                    }

                    @Override
                    public void onSuccess(String requestId, Map resultData) {
                        Object url = resultData.get("secure_url");
                        String link = url != null ? url.toString() : null;
                        MAIN.post(() -> {
                            if (link != null) {
                                listener.onSuccess(link);
                            } else {
                                listener.onError("Cloudinary не вернул ссылку на файл");
                            }
                        });
                    }

                    @Override
                    public void onError(String requestId, ErrorInfo error) {
                        String description = error.getDescription();
                        MAIN.post(() -> listener.onError(description));
                    }

                    @Override
                    public void onReschedule(String requestId, ErrorInfo error) {
                    }
                })
                .dispatch();
    }

    // Превью видео: Cloudinary отдаёт кадр, если у ссылки заменить расширение на .jpg
    public static String videoThumb(String url) {
        if (url == null) return null;
        int slash = url.lastIndexOf('/');
        int dot = url.lastIndexOf('.');
        if (url.contains("/video/upload/") && dot > slash) {
            return url.substring(0, dot) + ".jpg";
        }
        return url;
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " Б";
        if (bytes < 1024 * 1024) return Math.round(bytes / 1024f) + " КБ";
        return String.format(Locale.getDefault(), "%.1f МБ", bytes / (1024f * 1024f));
    }

    // 75000 -> "1:15"
    public static String formatDuration(long millis) {
        long seconds = Math.max(0, millis / 1000);
        return String.format(Locale.getDefault(), "%d:%02d", seconds / 60, seconds % 60);
    }
}
