package com.example.androidmessenger.translate;

import com.example.androidmessenger.utils.AppSettings;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.Locale;

/**
 * Перевод сообщения прямо на телефоне (ML Kit), без отправки текста на сервер.
 * Шаги: 1) определить язык сообщения, 2) при необходимости скачать языковую модель, 3) перевести.
 */
public class TranslationHelper {

    public interface Callback {
        void onSuccess(String sourceLang, String targetLang, String translation);
        void onError(String message);
    }

    public interface DetectCallback {
        // sourceLang == null: переводить не нужно (язык не определён, не поддерживается или совпадает с вашим)
        void onResult(String sourceLang);
    }

    // Один общий определитель языка: сообщений в чате много, создавать клиент на каждое дорого
    private static LanguageIdentifier sharedIdentifier;

    private static synchronized LanguageIdentifier identifier() {
        if (sharedIdentifier == null) {
            // Порог по умолчанию 0.5: короткие фразы вроде "Hello bruh" он не распознаёт.
            // С 0.3 ссылка «Увидеть перевод» появляется и под ними.
            sharedIdentifier = LanguageIdentification.getClient(
                    new LanguageIdentificationOptions.Builder()
                            .setConfidenceThreshold(0.3f)
                            .build());
        }
        return sharedIdentifier;
    }

    /**
     * Тихо определяет язык сообщения (на телефоне, без интернета). Нужен, чтобы показывать
     * ссылку «Увидеть перевод» только под сообщениями на чужом языке, как в Instagram.
     */
    public static void detectLanguage(String text, DetectCallback callback) {
        identifier().identifyLanguage(text)
                .addOnSuccessListener(code -> {
                    if ("und".equals(code)) {
                        callback.onResult(null);
                        return;
                    }
                    String source = TranslateLanguage.fromLanguageTag(code);
                    if (source == null || source.equals(targetLanguage())) {
                        callback.onResult(null);
                        return;
                    }
                    callback.onResult(source);
                })
                .addOnFailureListener(e -> callback.onResult(null));
    }

    // Переводим на язык из настроек; если там «как в системе», то на язык телефона;
    // если ML Kit такого языка не знает, то на английский
    public static String targetLanguage() {
        String chosen = AppSettings.getTranslateLang();
        if (!AppSettings.LANG_SYSTEM.equals(chosen)) return chosen;
        String tag = TranslateLanguage.fromLanguageTag(Locale.getDefault().getLanguage());
        return tag != null ? tag : TranslateLanguage.ENGLISH;
    }

    public static void translate(String text, Callback callback) {
        LanguageIdentifier identifier = LanguageIdentification.getClient();

        identifier.identifyLanguage(text)
                .addOnSuccessListener(code -> {
                    identifier.close();

                    if ("und".equals(code)) {   // "und" = язык определить не удалось
                        callback.onError("Не удалось определить язык сообщения");
                        return;
                    }
                    String source = TranslateLanguage.fromLanguageTag(code);
                    if (source == null) {
                        callback.onError("Этот язык пока не поддерживается");
                        return;
                    }
                    String target = targetLanguage();
                    if (source.equals(target)) {
                        callback.onError("Сообщение уже на вашем языке");
                        return;
                    }
                    translateText(text, source, target, callback);
                })
                .addOnFailureListener(e -> {
                    identifier.close();
                    callback.onError("Не удалось определить язык сообщения");
                });
    }

    public static void translateText(String text, String source, String target, Callback callback) {
        TranslatorOptions options = new TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(target)
                .build();
        Translator translator = Translation.getClient(options);

        // Языковая модель (около 30 МБ) скачивается один раз, дальше перевод работает без интернета
        DownloadConditions conditions = new DownloadConditions.Builder().build();

        translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener(unused -> translator.translate(text)
                        .addOnSuccessListener(result -> {
                            translator.close();
                            callback.onSuccess(source, target, result);
                        })
                        .addOnFailureListener(e -> {
                            translator.close();
                            callback.onError("Не удалось перевести сообщение");
                        }))
                .addOnFailureListener(e -> {
                    translator.close();
                    callback.onError("Не удалось загрузить языковую модель. Проверьте интернет");
                });
    }
}
