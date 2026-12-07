package com.example.androidmessenger.utils;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

public class PresenceUtil {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    private static int startedActivities = 0;          // сколько экранов приложения сейчас на виду
    private static DatabaseReference connectedRef;
    private static ValueEventListener connectionListener;

    // Вызывать из onStart() каждой Activity
    public static void onActivityStarted() {
        startedActivities++;
        if (startedActivities == 1) goOnline();
    }

    // Вызывать из onStop() каждой Activity
    public static void onActivityStopped() {
        startedActivities--;
        if (startedActivities <= 0) {
            startedActivities = 0;
            goOffline();
        }
    }

    private static void goOnline() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || connectionListener != null) return;

        FirebaseDatabase db = FirebaseDatabase.getInstance(DB_URL);
        DatabaseReference userRef = db.getReference().child("Users").child(user.getUid());
        connectedRef = db.getReference(".info/connected"); // специальный узел: есть ли связь с Firebase

        connectionListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (Boolean.TRUE.equals(snapshot.getValue(Boolean.class))) {
                    // Сначала просим СЕРВЕР: "если я пропаду, поставь offline и время"
                    userRef.child("online").onDisconnect().setValue(false);
                    userRef.child("lastSeen").onDisconnect().setValue(ServerValue.TIMESTAMP);
                    // Потом отмечаемся онлайн
                    userRef.child("online").setValue(true);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        connectedRef.addValueEventListener(connectionListener);
    }

    // Публичный: ещё понадобится при выходе из аккаунта
    public static void goOffline() {
        if (connectedRef != null && connectionListener != null) {
            connectedRef.removeEventListener(connectionListener);
        }
        connectionListener = null;

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;

        DatabaseReference userRef = FirebaseDatabase.getInstance(DB_URL)
                .getReference().child("Users").child(user.getUid());
        userRef.child("online").setValue(false);
        userRef.child("lastSeen").setValue(ServerValue.TIMESTAMP);
    }
}