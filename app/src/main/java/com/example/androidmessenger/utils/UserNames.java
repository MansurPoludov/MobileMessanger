package com.example.androidmessenger.utils;

import com.google.firebase.database.FirebaseDatabase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Имена пользователей по uid с запоминанием: в группе над сообщениями показывается имя автора,
 * и ходить за ним в базу при каждой перерисовке не нужно. Работает только из главного потока.
 */
public class UserNames {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    public interface Callback {
        void onName(String name);
    }

    private static final Map<String, String> cache = new HashMap<>();
    private static final Map<String, List<Callback>> pending = new HashMap<>();

    // Имя, если оно уже загружено, иначе null
    public static String cached(String uid) {
        return uid == null ? null : cache.get(uid);
    }

    public static void get(String uid, Callback callback) {
        if (uid == null) {
            callback.onName("");
            return;
        }
        String known = cache.get(uid);
        if (known != null) {
            callback.onName(known);
            return;
        }
        List<Callback> waiting = pending.get(uid);
        if (waiting != null) {   // такой запрос уже идёт - просто встаём в очередь
            waiting.add(callback);
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(callback);
        pending.put(uid, waiting);

        FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Users").child(uid).child("username").get()
                .addOnCompleteListener(task -> {
                    String name = task.isSuccessful() ? task.getResult().getValue(String.class) : null;
                    if (name != null && !name.isEmpty()) {
                        cache.put(uid, name);
                    }
                    String result = (name != null && !name.isEmpty()) ? name : "Пользователь";
                    List<Callback> callbacks = pending.remove(uid);
                    if (callbacks != null) {
                        for (Callback c : callbacks) c.onName(result);
                    }
                });
    }
}
