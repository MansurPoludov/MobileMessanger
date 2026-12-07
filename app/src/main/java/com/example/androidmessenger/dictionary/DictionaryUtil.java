package com.example.androidmessenger.dictionary;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class DictionaryUtil {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    public interface OnResultListener {
        void onResult(boolean success);
    }

    // Мой словарь: Dictionary/{мой uid}. Нет входа - null
    public static DatabaseReference myRef() {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return null;
        return FirebaseDatabase.getInstance(DB_URL).getReference().child("Dictionary").child(me.getUid());
    }

    /**
     * Добавляет фразу в словарь. Идентификатор записи делаем из самого текста: сохранили то же
     * сообщение второй раз - запись обновится, а не задвоится.
     */
    public static void add(String original, String translation, String lang, OnResultListener listener) {
        DatabaseReference ref = myRef();
        if (ref == null) {
            listener.onResult(false);
            return;
        }

        String id = Integer.toHexString(original.trim().toLowerCase(Locale.ROOT).hashCode());

        Map<String, Object> data = new HashMap<>();
        data.put("original", original);
        data.put("translation", translation);
        data.put("lang", lang);
        data.put("createdAt", ServerValue.TIMESTAMP);

        // updateChildren (а не setValue): отметка "выучено" у уже существующей записи не сбросится
        ref.child(id).updateChildren(data).addOnCompleteListener(t -> listener.onResult(t.isSuccessful()));
    }

    public static void delete(String entryId) {
        DatabaseReference ref = myRef();
        if (ref != null) {
            ref.child(entryId).removeValue();
        }
    }

    public static void setLearned(String entryId, boolean learned) {
        DatabaseReference ref = myRef();
        if (ref != null) {
            ref.child(entryId).child("learned").setValue(learned);
        }
    }
}
