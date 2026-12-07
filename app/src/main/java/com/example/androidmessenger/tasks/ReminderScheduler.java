package com.example.androidmessenger.tasks;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import com.example.androidmessenger.utils.ServerClock;

/**
 * Ставит и отменяет напоминания о задачах. Напоминание - это будильник Android (AlarmManager):
 * в нужное время система сама запускает ReminderReceiver, даже если приложение закрыто.
 */
public class ReminderScheduler {

    static final String EXTRA_OWNER_UID = "owner_uid";
    static final String EXTRA_TASK_ID = "task_id";
    static final String EXTRA_TEXT = "text";
    static final String EXTRA_DUE_TIME = "due_time";

    private static final long REMIND_BEFORE_MS = 60 * 60 * 1000;   // напоминаем за час до срока

    public static void schedule(Context context, String ownerUid, String taskId, String text, long dueTime) {
        long now = ServerClock.now();
        if (dueTime <= now) return;   // срок уже прошёл - напоминать поздно

        // За час до срока. Если до срока меньше часа, напомним в момент срока
        long triggerAt = dueTime - REMIND_BEFORE_MS;
        if (triggerAt <= now) triggerAt = dueTime;

        // Будильник Android работает по часам телефона, а срок хранится в точном времени,
        // поэтому переводим момент срабатывания в "время этого телефона"
        long deviceTriggerAt = ServerClock.toDeviceTime(triggerAt);

        Intent intent = new Intent(context, ReminderReceiver.class);
        intent.putExtra(EXTRA_OWNER_UID, ownerUid);
        intent.putExtra(EXTRA_TASK_ID, taskId);
        intent.putExtra(EXTRA_TEXT, text);
        intent.putExtra(EXTRA_DUE_TIME, dueTime);

        // requestCode делаем из id задачи: у каждой задачи свой будильник,
        // а повторный вызов для той же задачи просто заменяет прежний (повторы не страшны)
        PendingIntent pendingIntent = PendingIntent.getBroadcast(context, taskId.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) {
            // Неточный будильник: не требует особых разрешений, может сработать с задержкой в несколько минут
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, deviceTriggerAt, pendingIntent);
        }
    }

    public static void cancel(Context context, String taskId) {
        Intent intent = new Intent(context, ReminderReceiver.class);
        // FLAG_NO_CREATE: найти уже существующий будильник этой задачи, а не создавать новый
        PendingIntent pendingIntent = PendingIntent.getBroadcast(context, taskId.hashCode(), intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pendingIntent == null) return;   // будильника не было

        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager != null) {
            alarmManager.cancel(pendingIntent);
        }
        pendingIntent.cancel();
    }
}
