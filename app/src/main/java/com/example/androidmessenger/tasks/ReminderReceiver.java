package com.example.androidmessenger.tasks;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.example.androidmessenger.MainActivity;
import com.example.androidmessenger.R;
import com.example.androidmessenger.utils.ServerClock;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Срабатывает, когда наступило время напоминания (его запустил AlarmManager), и показывает уведомление.
 */
public class ReminderReceiver extends BroadcastReceiver {

    private static final String CHANNEL_ID = "task_reminders";
    private static final long CHECK_TIMEOUT_MS = 8000;   // сколько ждём ответа базы, потом напоминаем в любом случае

    @Override
    public void onReceive(Context context, Intent intent) {
        String ownerUid = intent.getStringExtra(ReminderScheduler.EXTRA_OWNER_UID);
        String taskId = intent.getStringExtra(ReminderScheduler.EXTRA_TASK_ID);
        String text = intent.getStringExtra(ReminderScheduler.EXTRA_TEXT);
        long dueTime = intent.getLongExtra(ReminderScheduler.EXTRA_DUE_TIME, 0);
        if (taskId == null || text == null) return;

        // Вышли из аккаунта или зашёл другой человек: чужие напоминания не показываем
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null || !me.getUid().equals(ownerUid)) return;

        // Android 13+ не покажет уведомление без разрешения пользователя
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        DatabaseReference myTasks = TaskUtil.myTasksRef();
        if (myTasks == null) return;

        // Перед показом уточняем в базе: задачу могли удалить или выполнить с другого устройства.
        // goAsync() позволяет приёмнику подождать ответа базы, а не завершиться сразу
        PendingResult pending = goAsync();
        Handler handler = new Handler(Looper.getMainLooper());
        AtomicBoolean handled = new AtomicBoolean(false);

        // Нет интернета или база не отвечает: напоминаем всё равно, лучше лишнее, чем пропущенное
        Runnable onTimeout = () -> {
            if (handled.compareAndSet(false, true)) {
                showNotification(context, taskId, text, dueTime);
                pending.finish();
            }
        };
        handler.postDelayed(onTimeout, CHECK_TIMEOUT_MS);

        myTasks.child(taskId).get().addOnCompleteListener(result -> {
            if (!handled.compareAndSet(false, true)) return;   // таймаут уже сработал
            handler.removeCallbacks(onTimeout);

            boolean stillNeeded = true;
            if (result.isSuccessful()) {
                DataSnapshot snapshot = result.getResult();
                boolean done = Boolean.TRUE.equals(snapshot.child("done").getValue(Boolean.class));
                if (!snapshot.exists() || done) {
                    stillNeeded = false;   // удалена или уже выполнена
                }
            }
            if (stillNeeded) {
                showNotification(context, taskId, text, dueTime);
            }
            pending.finish();
        });
    }

    @SuppressLint("MissingPermission")   // разрешение проверено выше, для Android 13+
    private void showNotification(Context context, String taskId, String text, long dueTime) {
        createChannel(context);

        // Нажатие на уведомление открывает приложение
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        // Если напоминание сработало в момент срока (или позже) - пишем, что срок наступил
        boolean dueNow = ServerClock.now() >= dueTime - 60_000;
        String title = dueNow ? "Срок задачи наступил" : "Скоро срок задачи";
        String dueText = new SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(new Date(dueTime));

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.baseline_task_24)
                .setContentTitle(title)
                .setContentText(text)
                .setSubText("до " + dueText)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))   // длинный текст виден целиком
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)                                             // исчезает после нажатия
                .setContentIntent(contentIntent);

        // id уведомления из id задачи: повторное напоминание заменит прежнее, а не добавит второе
        NotificationManagerCompat.from(context).notify(taskId.hashCode(), builder.build());
    }

    // С Android 8 уведомления должны принадлежать "каналу" - его настройки пользователь видит в системе
    private void createChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "Напоминания о задачах", NotificationManager.IMPORTANCE_HIGH);
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);   // повторный вызов безопасен
            }
        }
    }
}
