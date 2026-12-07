package com.example.androidmessenger.tasks;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.util.HashSet;
import java.util.Set;

/**
 * Следит за моими задачами и держит напоминания в актуальном состоянии: есть новая задача - ставим
 * будильник, задачу выполнили или удалили - отменяем. Подключается к экрану одной строкой:
 * ReminderSync.attach(this).
 */
public class ReminderSync {

    public static void attach(ComponentActivity activity) {
        // Android 13+: просим разрешение на уведомления (без него напоминания не покажутся)
        ActivityResultLauncher<String> permissionLauncher = activity.registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> { });
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(activity,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }

        Context appContext = activity.getApplicationContext();

        // Подписка живёт, пока жив экран: её включает onCreate, выключает onDestroy
        activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
            private DatabaseReference tasksRef;
            private ValueEventListener listener;
            private final Set<String> knownIds = new HashSet<>();   // задачи, которые были в прошлый раз

            @Override
            public void onCreate(@NonNull LifecycleOwner owner) {
                tasksRef = TaskUtil.myTasksRef();
                if (tasksRef == null) return;   // не вошли в аккаунт

                String myUid = tasksRef.getKey();   // последний сегмент пути Tasks/{uid} - это и есть мой uid
                listener = new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        syncReminders(appContext, myUid, snapshot, knownIds);
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) { }
                };
                tasksRef.addValueEventListener(listener);
            }

            @Override
            public void onDestroy(@NonNull LifecycleOwner owner) {
                if (tasksRef != null && listener != null) {
                    tasksRef.removeEventListener(listener);
                }
            }
        });
    }

    private static void syncReminders(Context context, String myUid, DataSnapshot snapshot,
                                      Set<String> knownIds) {
        Set<String> currentIds = new HashSet<>();

        for (DataSnapshot child : snapshot.getChildren()) {
            String taskId = child.getKey();
            String text = child.child("text").getValue(String.class);
            Long dueTime = child.child("dueTime").getValue(Long.class);
            Boolean done = child.child("done").getValue(Boolean.class);
            if (taskId == null || text == null || dueTime == null) continue;
            currentIds.add(taskId);

            if (Boolean.TRUE.equals(done)) {
                ReminderScheduler.cancel(context, taskId);   // уже сделано - напоминать не надо
            } else {
                ReminderScheduler.schedule(context, myUid, taskId, text, dueTime);
            }
        }

        // Задачи, которые были и исчезли (их удалили): снимаем их будильники
        for (String oldId : knownIds) {
            if (!currentIds.contains(oldId)) {
                ReminderScheduler.cancel(context, oldId);
            }
        }
        knownIds.clear();
        knownIds.addAll(currentIds);
    }
}
