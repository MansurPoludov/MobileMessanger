package com.example.androidmessenger.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * Настройки приложения, которые хранятся на телефоне (SharedPreferences):
 *  - тема: светлая / тёмная / как в системе;
 *  - язык, на который переводятся сообщения;
 *  - автоперевод: по умолчанию и для каждого чата отдельно.
 */
public class AppSettings {

    public static final String THEME_SYSTEM = "system";
    public static final String THEME_LIGHT = "light";
    public static final String THEME_DARK = "dark";

    public static final String LANG_SYSTEM = "system";

    private static SharedPreferences prefs;

    // Вызывается один раз в MyApp.onCreate()
    public static void init(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    // ---------- тема ----------

    public static String getTheme() {
        return prefs == null ? THEME_SYSTEM : prefs.getString("theme", THEME_SYSTEM);
    }

    public static void setTheme(String theme) {
        if (prefs != null) prefs.edit().putString("theme", theme).apply();
        applyTheme();   // открытые экраны сами пересоздадутся в новой теме
    }

    public static void applyTheme() {
        switch (getTheme()) {
            case THEME_LIGHT:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            case THEME_DARK:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            default:
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        }
    }

    // ---------- язык перевода ----------

    // LANG_SYSTEM или код языка ML Kit ("en", "ru", ...)
    public static String getTranslateLang() {
        return prefs == null ? LANG_SYSTEM : prefs.getString("translate_lang", LANG_SYSTEM);
    }

    public static void setTranslateLang(String lang) {
        if (prefs != null) prefs.edit().putString("translate_lang", lang).apply();
    }

    // ---------- язык речи (на каком языке человек говорит в голосовых) ----------

    public static final String SPEECH_NONE = "none";   // не распознавать речь, отправлять голосовые без текста

    // Код языка ML Kit, SPEECH_NONE или null, если человек ещё не выбирал.
    // Он может отличаться от языка перевода: говорить по-русски, а читать на английском
    public static String getSpeechLang() {
        return prefs == null ? null : prefs.getString("speech_lang", null);
    }

    public static void setSpeechLang(String lang) {
        if (prefs != null) prefs.edit().putString("speech_lang", lang).apply();
    }

    // ---------- автоперевод ----------

    // Значение по умолчанию для всех чатов
    public static boolean isAutoTranslateDefault() {
        return prefs != null && prefs.getBoolean("auto_translate_default", false);
    }

    public static void setAutoTranslateDefault(boolean on) {
        if (prefs != null) prefs.edit().putBoolean("auto_translate_default", on).apply();
    }

    // Для конкретного чата: если человек его включал или выключал сам, берём его выбор
    public static boolean isAutoTranslate(String chatId) {
        if (prefs == null) return false;
        String key = "auto_translate_" + chatId;
        return prefs.contains(key) ? prefs.getBoolean(key, false) : isAutoTranslateDefault();
    }

    public static void setAutoTranslate(String chatId, boolean on) {
        if (prefs != null) prefs.edit().putBoolean("auto_translate_" + chatId, on).apply();
    }
}
