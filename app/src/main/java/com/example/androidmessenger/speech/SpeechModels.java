package com.example.androidmessenger.speech;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Языковые пакеты для распознавания речи (Vosk). Пакет скачивается один раз (десятки мегабайт)
 * и дальше работает без интернета. Нужен только тому, кто записывает голосовые: на его языке.
 *
 * Список пакетов - на https://alphacephei.com/vosk/models. Если по какой-то ссылке придёт ошибка 404,
 * в этом списке просто устарел номер версии пакета: поправьте его по странице выше.
 */
public class SpeechModels {

    public static class Entry {
        public final String lang;     // код языка в ML Kit: "ru", "en", ...
        public final String name;     // имя пакета Vosk (и папки, и архива)
        public final int sizeMb;      // примерный размер архива

        Entry(String lang, String name, int sizeMb) {
            this.lang = lang;
            this.name = name;
            this.sizeMb = sizeMb;
        }

        public String url() {
            return "https://alphacephei.com/vosk/models/" + name + ".zip";
        }
    }

    private static final Entry[] ENTRIES = {
            new Entry("en", "vosk-model-small-en-us-0.15", 40),
            new Entry("ru", "vosk-model-small-ru-0.22", 45),
            new Entry("kk", "vosk-model-small-kz-0.15", 42),
            new Entry("de", "vosk-model-small-de-0.15", 45),
            new Entry("fr", "vosk-model-small-fr-0.22", 41),
            new Entry("es", "vosk-model-small-es-0.42", 39),
            new Entry("it", "vosk-model-small-it-0.22", 48),
            new Entry("pt", "vosk-model-small-pt-0.3", 31),
            new Entry("tr", "vosk-model-small-tr-0.3", 35),
            new Entry("zh", "vosk-model-small-cn-0.22", 42),
            new Entry("ja", "vosk-model-small-ja-0.22", 48),
            new Entry("ko", "vosk-model-small-ko-0.22", 82),
            new Entry("pl", "vosk-model-small-pl-0.22", 50),
            new Entry("nl", "vosk-model-small-nl-0.22", 39),
            new Entry("hi", "vosk-model-small-hi-0.22", 42),
            new Entry("uk", "vosk-model-small-uk-v3-small", 133),
    };

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // Все языки, для которых есть пакеты распознавания
    public static java.util.List<Entry> all() {
        return java.util.Arrays.asList(ENTRIES);
    }

    // null - для этого языка пакета в списке нет (запись всё равно работает, просто без текста)
    public static Entry forLang(String lang) {
        if (lang == null) return null;
        for (Entry e : ENTRIES) {
            if (e.lang.equals(lang)) return e;
        }
        return null;
    }

    public static File modelDir(Context context, Entry entry) {
        return new File(new File(context.getFilesDir(), "vosk"), entry.name);
    }

    // Пакет считается установленным, только если распаковка дошла до конца (создан файл .ready)
    public static boolean isInstalled(Context context, Entry entry) {
        return new File(modelDir(context, entry), ".ready").exists();
    }

    public interface Listener {
        void onProgress(int percent);

        void onDone();

        void onError(String message);
    }

    public static class Handle {
        private final AtomicBoolean cancelled = new AtomicBoolean(false);

        public void cancel() {
            cancelled.set(true);
        }
    }

    // Скачивает и распаковывает пакет в фоне. Ответы приходят в главном потоке
    public static Handle download(Context context, Entry entry, Listener listener) {
        Context app = context.getApplicationContext();
        Handle handle = new Handle();
        IO.execute(() -> {
            File zip = new File(app.getCacheDir(), entry.name + ".zip");
            File root = new File(app.getFilesDir(), "vosk");
            File tmp = new File(root, entry.name + ".tmp");
            File target = modelDir(app, entry);
            try {
                long needed = entry.sizeMb * 1024L * 1024L * 3;   // архив + распакованное с запасом
                if (app.getFilesDir().getUsableSpace() < needed) {
                    throw new IOException("Недостаточно места на телефоне");
                }
                //noinspection ResultOfMethodCallIgnored
                root.mkdirs();

                downloadZip(entry.url(), zip, handle, listener);
                if (handle.cancelled.get()) return;

                deleteRecursively(tmp);
                deleteRecursively(target);
                unzip(zip, tmp, handle);
                if (handle.cancelled.get()) return;

                // Внутри архива обычно одна папка с пакетом: берём её
                File[] kids = tmp.listFiles();
                File source = (kids != null && kids.length == 1 && kids[0].isDirectory()) ? kids[0] : tmp;
                if (!source.renameTo(target)) throw new IOException("Не удалось установить пакет");
                if (!new File(target, ".ready").createNewFile()) {
                    throw new IOException("Не удалось установить пакет");
                }
                MAIN.post(listener::onDone);
            } catch (IOException e) {
                deleteRecursively(target);
                String message = e.getMessage() != null ? e.getMessage() : "Не удалось скачать языковой пакет";
                MAIN.post(() -> listener.onError(message));
            } finally {
                //noinspection ResultOfMethodCallIgnored
                zip.delete();
                deleteRecursively(tmp);
                if (handle.cancelled.get()) deleteRecursively(target);
            }
        });
        return handle;
    }

    private static void downloadZip(String address, File zip, Handle handle, Listener listener)
            throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("Сервер пакетов ответил ошибкой " + connection.getResponseCode());
            }
            long total = connection.getContentLengthLong();
            try (InputStream in = connection.getInputStream();
                 OutputStream out = new FileOutputStream(zip)) {
                byte[] buffer = new byte[32 * 1024];
                long done = 0;
                int lastPercent = -1;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (handle.cancelled.get()) return;
                    out.write(buffer, 0, read);
                    done += read;
                    if (total > 0) {
                        int percent = (int) (done * 100 / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            MAIN.post(() -> listener.onProgress(percent));
                        }
                    }
                }
            }
        } catch (IOException e) {
            if (e.getMessage() == null || e.getMessage().startsWith("Сервер")
                    || e.getMessage().startsWith("Недостаточно")) {
                throw e;
            }
            throw new IOException("Не удалось скачать языковой пакет. Проверьте интернет");
        } finally {
            connection.disconnect();
        }
    }

    private static void unzip(File zip, File targetDir, Handle handle) throws IOException {
        //noinspection ResultOfMethodCallIgnored
        targetDir.mkdirs();
        String targetPath = targetDir.getCanonicalPath() + File.separator;
        try (ZipInputStream in = new ZipInputStream(new java.io.FileInputStream(zip))) {
            ZipEntry entry;
            byte[] buffer = new byte[32 * 1024];
            while ((entry = in.getNextEntry()) != null) {
                if (handle.cancelled.get()) return;
                File out = new File(targetDir, entry.getName());
                // Защита от архива, который пытается записать файл за пределы нашей папки
                if (!out.getCanonicalPath().startsWith(targetPath)) {
                    throw new IOException("Повреждённый архив");
                }
                if (entry.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
                try (OutputStream os = new FileOutputStream(out)) {
                    int read;
                    while ((read = in.read(buffer)) != -1) os.write(buffer, 0, read);
                }
            }
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] kids = file.listFiles();
        if (kids != null) {
            for (File kid : kids) deleteRecursively(kid);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
