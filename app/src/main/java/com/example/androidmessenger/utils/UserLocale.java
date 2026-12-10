package com.example.androidmessenger.utils;

import com.example.androidmessenger.translate.TranslationHelper;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.FirebaseDatabase;

import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;

/**
 * Публикует в профиле на каком языке человек читает и в каком он часовом поясе.
 * Собеседник увидит это в его профиле: сразу понятно, на каком языке писать и можно ли звонить сейчас.
 */
public class UserLocale {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    public static void publish() {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return;

        Map<String, Object> data = new HashMap<>();
        data.put("language", TranslationHelper.targetLanguage());   // на этот язык переводятся сообщения
        data.put("timezone", TimeZone.getDefault().getID());        // например "Asia/Almaty"
        FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Users").child(me.getUid()).updateChildren(data);
    }
}
