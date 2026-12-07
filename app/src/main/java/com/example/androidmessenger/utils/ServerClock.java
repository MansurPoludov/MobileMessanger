package com.example.androidmessenger.utils;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

/**
 * Общее "точное время" для всех телефонов.
 *
 * Часы на телефонах отличаются: у одного спешат, у другого отстают. Если каждый телефон сравнивает
 * срок задачи со своими часами, они спорят, просрочена ли задача. Поэтому все сравнения делаем по
 * времени сервера Firebase: он сообщает, на сколько часы этого телефона отличаются от серверных
 * (служебный узел .info/serverTimeOffset), и мы вносим эту поправку.
 */
public class ServerClock {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";
    private static final String PREFS = "server_clock";
    private static final String KEY_OFFSET = "offset";

    private static volatile long offset = 0;   // серверное время минус время этого телефона, мс
    private static boolean started = false;

    // Запускается один раз при старте приложения (см. MyApp)
    public static void start(Context context) {
        if (started) return;
        started = true;

        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        offset = prefs.getLong(KEY_OFFSET, 0);   // последняя известная поправка: пригодится, пока нет сети

        FirebaseDatabase.getInstance(DB_URL).getReference(".info/serverTimeOffset")
                .addValueEventListener(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        Double value = snapshot.getValue(Double.class);
                        if (value == null) return;
                        offset = Math.round(value);
                        prefs.edit().putLong(KEY_OFFSET, offset).apply();
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) { }
                });
    }

    // Текущее точное время (мс). Используйте вместо System.currentTimeMillis()
    public static long now() {
        return System.currentTimeMillis() + offset;
    }

    // Переводит точное время в "время по часам этого телефона" (нужно для будильника Android)
    public static long toDeviceTime(long serverTime) {
        return serverTime - offset;
    }
}
