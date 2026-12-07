package com.example.androidmessenger.utils;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * Запись голосового сообщения с микрофона в файл .wav (16 кГц, моно).
 *
 * Если передан языковой пакет Vosk, речь распознаётся прямо во время записи (на телефоне, без интернета):
 * звук идёт в файл и одновременно в распознаватель, поэтому текст готов почти сразу после остановки.
 * start() -> ... -> stop(callback) вернёт файл, длительность и текст; cancel() всё выбросит.
 */
public class VoiceRecorder {

    private static final int SAMPLE_RATE = 16000;                       // нужен и для записи, и для Vosk
    private static final int BYTES_PER_SECOND = SAMPLE_RATE * 2;        // 16 бит, моно
    private static final byte[] END = new byte[0];                      // метка "запись закончилась"
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static class Result {
        public final File file;
        public final long durationMs;
        public final String transcript;   // null, если речь не распознавалась или текст пустой
        public final String language;     // язык, на котором распознавали (код ML Kit) или null

        Result(File file, long durationMs, String transcript, String language) {
            this.file = file;
            this.durationMs = durationMs;
            this.transcript = transcript;
            this.language = language;
        }
    }

    private AudioRecord audioRecord;
    private File file;
    private long startedAt;
    private volatile boolean recording = false;
    private volatile boolean writeFailed = false;
    private long dataBytes = 0;
    private Thread recordThread;

    // распознавание
    private String language;
    private Thread recognitionThread;
    private LinkedBlockingQueue<byte[]> queue;
    private volatile boolean recognitionDead = false;
    private volatile String recognized = "";

    public boolean isRecording() {
        return recording;
    }

    public boolean hasRecognition() {
        return recognitionThread != null;
    }

    /**
     * modelPath и language - путь к установленному пакету Vosk и код языка (или null, null: без текста).
     * false, если микрофон занят или запись не запустилась.
     */
    @SuppressLint("MissingPermission")   // разрешение на микрофон проверяет вызывающий экран
    public boolean start(Context context, String modelPath, String language) {
        cancel();
        try {
            int minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuffer <= 0) return false;

            audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuffer, BYTES_PER_SECOND));
            if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                releaseAudio();
                return false;
            }

            file = File.createTempFile("voice_", ".wav", context.getCacheDir());
            dataBytes = 0;
            writeFailed = false;
            recognized = "";
            recognitionDead = false;
            this.language = null;
            queue = null;
            recognitionThread = null;

            if (modelPath != null && language != null) {
                this.language = language;
                LinkedBlockingQueue<byte[]> q = new LinkedBlockingQueue<>();
                queue = q;
                recognitionThread = new Thread(() -> recognize(modelPath, q), "voice-recognition");
                recognitionThread.start();
            }

            // Потоки получают всё нужное в параметрах: поля к концу записи уже сброшены
            AudioRecord record = audioRecord;
            File out = file;
            LinkedBlockingQueue<byte[]> q = queue;
            audioRecord.startRecording();
            startedAt = SystemClock.elapsedRealtime();
            recording = true;
            recordThread = new Thread(() -> recordLoop(record, out, q), "voice-record");
            recordThread.start();
            return true;
        } catch (IOException | RuntimeException e) {
            cancel();
            return false;
        }
    }

    public long elapsedMs() {
        return recording ? SystemClock.elapsedRealtime() - startedAt : 0;
    }

    // Читает микрофон: пишет звук в файл и отдаёт тот же звук распознавателю
    private void recordLoop(AudioRecord record, File target, LinkedBlockingQueue<byte[]> q) {
        byte[] buffer = new byte[4096];
        try (FileOutputStream out = new FileOutputStream(target)) {
            out.write(new byte[44]);   // место под заголовок WAV: его заполняем в конце, когда известна длина
            while (recording) {
                int read = record.read(buffer, 0, buffer.length);
                if (read > 0) {
                    out.write(buffer, 0, read);
                    dataBytes += read;
                    if (q != null && !recognitionDead) q.offer(Arrays.copyOf(buffer, read));
                } else if (read < 0) {
                    writeFailed = true;   // микрофон отключился
                    break;
                }
            }
        } catch (IOException e) {
            writeFailed = true;
        }
    }

    // Распознаватель работает в своём потоке: если телефон медленный, запись из-за него не страдает.
    // Пока пакет загружается в память (секунда-две), звук копится в очереди
    private void recognize(String modelPath, LinkedBlockingQueue<byte[]> q) {
        StringBuilder text = new StringBuilder();
        Model model = null;
        Recognizer recognizer = null;
        try {
            model = new Model(modelPath);
            recognizer = new Recognizer(model, SAMPLE_RATE);
            while (true) {
                byte[] chunk = q.take();
                if (chunk == END) break;
                if (recognizer.acceptWaveForm(chunk, chunk.length)) {
                    appendText(text, recognizer.getResult());
                }
            }
            appendText(text, recognizer.getFinalResult());
        } catch (Throwable t) {   // в том числе нехватка памяти и ошибки родной библиотеки
            recognitionDead = true;
            text.setLength(0);
        } finally {
            try {
                if (recognizer != null) recognizer.close();
                if (model != null) model.close();   // пакет занимает много памяти: не держим его
            } catch (Throwable ignored) {
            }
        }
        recognized = text.toString().trim();
    }

    private static void appendText(StringBuilder text, String json) {
        try {
            String part = new JSONObject(json).optString("text", "").trim();
            if (!part.isEmpty()) {
                if (text.length() > 0) text.append(' ');
                text.append(part);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Останавливает запись и ждёт, пока распознаватель доработает последние секунды.
     * callback вызывается в главном потоке; null - запись не получилась.
     */
    public void stop(Consumer<Result> callback) {
        if (!recording) {
            callback.accept(null);
            return;
        }
        recording = false;
        long elapsed = SystemClock.elapsedRealtime() - startedAt;

        Thread recordT = recordThread;
        Thread recognitionT = recognitionThread;
        AudioRecord record = audioRecord;
        LinkedBlockingQueue<byte[]> q = queue;
        File out = file;
        String lang = language;

        new Thread(() -> {
            try {
                if (recordT != null) recordT.join(2000);
            } catch (InterruptedException ignored) {
            }
            try {
                record.stop();
            } catch (IllegalStateException ignored) {
            }
            record.release();

            boolean ok = !writeFailed && writeWavHeader(out, dataBytes);

            String transcript = null;
            if (recognitionT != null) {
                if (q != null) q.offer(END);
                try {
                    recognitionT.join(120_000);
                } catch (InterruptedException ignored) {
                }
                String text = recognized;
                if (!recognitionDead && text != null && !text.isEmpty()) {
                    // Vosk выдаёт текст маленькими буквами без знаков: делаем начало предложения заглавным
                    transcript = Character.toUpperCase(text.charAt(0)) + text.substring(1);
                }
            }

            long duration = Math.min(elapsed, dataBytes * 1000L / BYTES_PER_SECOND);
            Result result = ok ? new Result(out, duration, transcript, transcript != null ? lang : null) : null;
            if (!ok && out != null) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
            }
            MAIN.post(() -> callback.accept(result));
        }, "voice-finish").start();

        // Поля относятся к этой записи; следующая запись начнёт с чистого листа
        audioRecord = null;
        recordThread = null;
        recognitionThread = null;
        queue = null;
        file = null;
    }

    // Прерывает запись и удаляет файл
    public void cancel() {
        recording = false;
        if (recordThread != null) {
            try {
                recordThread.join(1000);
            } catch (InterruptedException ignored) {
            }
            recordThread = null;
        }
        releaseAudio();
        if (recognitionThread != null) {
            recognitionDead = true;
            recognitionThread.interrupt();
            recognitionThread = null;
        }
        queue = null;
        if (file != null) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            file = null;
        }
    }

    private void releaseAudio() {
        if (audioRecord != null) {
            try {
                audioRecord.stop();
            } catch (IllegalStateException ignored) {
            }
            try {
                audioRecord.release();
            } catch (RuntimeException ignored) {
            }
            audioRecord = null;
        }
    }

    // Заголовок WAV: 44 байта (формат PCM, 16 бит, моно, 16 кГц) с настоящей длиной данных
    private static boolean writeWavHeader(File wav, long dataLength) {
        try (RandomAccessFile f = new RandomAccessFile(wav, "rw")) {
            byte[] h = new byte[44];
            putText(h, 0, "RIFF");
            putInt(h, 4, (int) (36 + dataLength));
            putText(h, 8, "WAVE");
            putText(h, 12, "fmt ");
            putInt(h, 16, 16);                          // размер блока fmt
            h[20] = 1;                                  // PCM
            h[22] = 1;                                  // каналов: 1
            putInt(h, 24, SAMPLE_RATE);
            putInt(h, 28, BYTES_PER_SECOND);
            h[32] = 2;                                  // байт на отсчёт
            h[34] = 16;                                 // бит на отсчёт
            putText(h, 36, "data");
            putInt(h, 40, (int) dataLength);
            f.seek(0);
            f.write(h);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void putText(byte[] target, int offset, String text) {
        for (int i = 0; i < text.length(); i++) target[offset + i] = (byte) text.charAt(i);
    }

    // Число в WAV хранится "младшим байтом вперёд"
    private static void putInt(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >> 8);
        target[offset + 2] = (byte) (value >> 16);
        target[offset + 3] = (byte) (value >> 24);
    }
}
