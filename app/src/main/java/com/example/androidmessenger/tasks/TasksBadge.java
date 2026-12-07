package com.example.androidmessenger.tasks;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.activity.ComponentActivity;
import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.example.androidmessenger.R;
import com.example.androidmessenger.utils.ServerClock;
import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

/**
 * Цифра на вкладке "Tasks": сколько задач, поручённых другими, пришло с тех пор, как вы
 * в последний раз открывали эту вкладку. Открыли вкладку - цифра исчезает.
 */
public class TasksBadge {

    private static final String PREFS = "tasks_badge";

    // Пересчёт цифры. Его задаёт активный экран, а вызывает markSeen()
    private static Runnable refresh;

    private static String seenKey(String uid) {
        return "seen_" + uid;
    }

    public static void attach(ComponentActivity activity, BottomNavigationView bottomNav) {
        Context appContext = activity.getApplicationContext();

        activity.getLifecycle().addObserver(new DefaultLifecycleObserver() {
            private DatabaseReference tasksRef;
            private ValueEventListener listener;
            private DataSnapshot lastSnapshot;
            private Runnable update;

            @Override
            public void onCreate(@NonNull LifecycleOwner owner) {
                tasksRef = TaskUtil.myTasksRef();
                if (tasksRef == null) return;   // не вошли в аккаунт

                String myUid = tasksRef.getKey();
                SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

                // Первый запуск: всё, что уже есть, считаем увиденным, считаем только новое
                if (!prefs.contains(seenKey(myUid))) {
                    prefs.edit().putLong(seenKey(myUid), ServerClock.now()).apply();
                }

                update = () -> {
                    if (lastSnapshot == null) return;

                    // Вкладка "Tasks" открыта прямо сейчас: всё, что приходит, сразу считается увиденным
                    if (bottomNav.getSelectedItemId() == R.id.tasks) {
                        prefs.edit().putLong(seenKey(myUid), ServerClock.now()).apply();
                    }
                    long seenAt = prefs.getLong(seenKey(myUid), 0);

                    int count = 0;
                    for (DataSnapshot child : lastSnapshot.getChildren()) {
                        String creatorId = child.child("creatorId").getValue(String.class);
                        Long createdAt = child.child("createdAt").getValue(Long.class);
                        Boolean done = child.child("done").getValue(Boolean.class);

                        // Считаем только задачи от других людей, появившиеся после последнего просмотра
                        if (creatorId != null && !creatorId.equals(myUid)
                                && createdAt != null && createdAt > seenAt
                                && !Boolean.TRUE.equals(done)) {
                            count++;
                        }
                    }
                    showBadge(bottomNav, count);
                };
                refresh = update;

                listener = new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        lastSnapshot = snapshot;
                        update.run();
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
                if (refresh == update) {
                    refresh = null;
                }
            }
        });
    }

    // Вызывается, когда пользователь открыл вкладку "Tasks": запоминаем время просмотра и убираем цифру
    public static void markSeen(Context context) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return;

        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(seenKey(me.getUid()), ServerClock.now()).apply();
        if (refresh != null) {
            refresh.run();
        }
    }

    private static void showBadge(BottomNavigationView bottomNav, int count) {
        if (count > 0) {
            BadgeDrawable badge = bottomNav.getOrCreateBadge(R.id.tasks);
            badge.setVisible(true);
            badge.setNumber(count);
        } else {
            bottomNav.removeBadge(R.id.tasks);
        }
    }
}
