package com.example.androidmessenger.speech;

import android.content.Context;

import com.example.androidmessenger.utils.AppSettings;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Выбор языка, на котором человек говорит в голосовых. Распознаётся речь именно на этом языке,
 * поэтому он не должен зависеть от языка перевода (читать можно на английском, а говорить по-русски).
 */
public class SpeechLanguageDialog {

    // "ru" -> "Русский" (на языке телефона, с большой буквы)
    public static String languageName(String tag) {
        if (AppSettings.SPEECH_NONE.equals(tag)) return "Без текста";
        String name = Locale.forLanguageTag(tag).getDisplayLanguage(Locale.getDefault());
        if (name.isEmpty()) return tag;
        return name.substring(0, 1).toUpperCase(Locale.getDefault()) + name.substring(1);
    }

    // onChosen вызывается после того, как язык выбран и сохранён (если нажали "Отмена" - не вызывается)
    public static void show(Context context, Runnable onChosen) {
        List<String> tags = new ArrayList<>();
        tags.add(AppSettings.SPEECH_NONE);
        for (SpeechModels.Entry e : SpeechModels.all()) tags.add(e.lang);

        String[] names = new String[tags.size()];
        int checked = -1;
        String current = AppSettings.getSpeechLang();
        for (int i = 0; i < tags.size(); i++) {
            names[i] = AppSettings.SPEECH_NONE.equals(tags.get(i))
                    ? "Без текста (не распознавать речь)" : languageName(tags.get(i));
            if (tags.get(i).equals(current)) checked = i;
        }

        new MaterialAlertDialogBuilder(context)
                .setTitle("На каком языке вы говорите?")
                .setSingleChoiceItems(names, checked, (dialog, which) -> {
                    AppSettings.setSpeechLang(tags.get(which));
                    dialog.dismiss();
                    if (onChosen != null) onChosen.run();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}
