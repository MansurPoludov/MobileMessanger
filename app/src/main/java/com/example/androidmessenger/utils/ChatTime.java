package com.example.androidmessenger.utils;

import com.google.firebase.database.DataSnapshot;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Время сообщений в миллисекундах - нужно, чтобы выстраивать чаты по свежести.
 */
public class ChatTime {

    /**
     * Время одного сообщения. У новых сообщений есть числовое поле "time" (время сервера).
     * У старых (отправленных до этого обновления) его нет, поэтому разбираем текст даты "dd.MM.yyyy HH:mm".
     */
    public static long messageTime(DataSnapshot message) {
        Long time = message.child("time").getValue(Long.class);
        if (time != null) return time;

        String date = message.child("date").getValue(String.class);
        if (date != null) {
            try {
                Date parsed = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).parse(date);
                if (parsed != null) return parsed.getTime();
            } catch (ParseException ignored) {
                // не получилось разобрать - считаем, что времени нет
            }
        }
        return 0;
    }

    /**
     * Время ПОСЛЕДНЕГО сообщения чата (идентификаторы сообщений идут по порядку отправки,
     * поэтому последний элемент узла messages - самое новое сообщение). Нет сообщений - 0.
     */
    public static long lastMessageTime(DataSnapshot chatSnapshot) {
        long last = 0;
        for (DataSnapshot message : chatSnapshot.child("messages").getChildren()) {
            last = messageTime(message);
        }
        return last;
    }
}