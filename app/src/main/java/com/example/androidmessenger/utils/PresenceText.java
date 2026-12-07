package com.example.androidmessenger.utils;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Текст статуса человека: "в сети" или "был(а) сегодня в 14:05". Общий для шапки чата и экрана профиля.
 */
public class PresenceText {

    // Индекс = Calendar.DAY_OF_WEEK (1 = воскресенье). Формы сразу с предлогом: "в среду", "во вторник"
    private static final String[] WEEKDAY_PHRASES = {
            "", "в воскресенье", "в понедельник", "во вторник", "в среду",
            "в четверг", "в пятницу", "в субботу"
    };

    public static String status(Boolean online, Long lastSeen) {
        if (Boolean.TRUE.equals(online)) return "в сети";
        if (lastSeen != null) return lastSeen(lastSeen);
        return "не в сети";
    }

    // сегодня -> "был(а) сегодня в 14:05", вчера -> "был(а) вчера в 14:05",
    // до недели -> "был(а) во вторник в 14:05", раньше -> "был(а) 11.10.2026 в 14:05"
    public static String lastSeen(long lastSeenMillis) {
        Locale locale = Locale.getDefault();
        String time = new SimpleDateFormat("HH:mm", locale).format(new Date(lastSeenMillis));

        Calendar seen = Calendar.getInstance();
        seen.setTimeInMillis(lastSeenMillis);
        Calendar nowCal = Calendar.getInstance();
        nowCal.setTimeInMillis(ServerClock.now());   // "сейчас" по точному времени, а не по часам телефона
        long daysAgo = daysBetween(seen, nowCal);

        if (daysAgo <= 0) {
            return "был(а) сегодня в " + time;
        } else if (daysAgo == 1) {
            return "был(а) вчера в " + time;
        } else if (daysAgo < 7) {
            return "был(а) " + WEEKDAY_PHRASES[seen.get(Calendar.DAY_OF_WEEK)] + " в " + time;
        } else {
            String date = new SimpleDateFormat("dd.MM.yyyy", locale).format(new Date(lastSeenMillis));
            return "был(а) " + date + " в " + time;
        }
    }

    // Сколько календарных дней прошло между датами (считаем по полуночи, а не по 24 часам)
    private static long daysBetween(Calendar from, Calendar to) {
        Calendar a = (Calendar) from.clone();
        Calendar b = (Calendar) to.clone();
        for (Calendar c : new Calendar[]{a, b}) {
            c.set(Calendar.HOUR_OF_DAY, 0);
            c.set(Calendar.MINUTE, 0);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
        }
        return Math.round((b.getTimeInMillis() - a.getTimeInMillis()) / (24.0 * 60 * 60 * 1000));
    }
}
