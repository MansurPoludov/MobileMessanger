package com.example.androidmessenger;

import android.app.Application;

import com.cloudinary.android.MediaManager;
import com.example.androidmessenger.utils.AppSettings;
import com.example.androidmessenger.utils.ServerClock;

import java.util.HashMap;
import java.util.Map;

/**
 * Класс приложения: выполняется один раз при запуске, до любого экрана.
 * Здесь настраивается Cloudinary - сервис, в который загружаются аватарки.
 */
public class MyApp extends Application {

    // ВПИШИТЕ СВОИ ЗНАЧЕНИЯ из личного кабинета Cloudinary:
    //   CLOUD_NAME    - Dashboard -> Cloud name
    //   UPLOAD_PRESET - Settings -> Upload -> Upload presets (режим Signing mode = Unsigned)
    public static final String CLOUD_NAME = "ydh6eam9";
    public static final String UPLOAD_PRESET = "ml_default";

    // true, если значения выше уже заменены на настоящие
    public static boolean isConfigured() {
        return !CLOUD_NAME.startsWith("YOUR_") && !UPLOAD_PRESET.startsWith("YOUR_");
    }

    @Override
    public void onCreate() {
        super.onCreate();
        AppSettings.init(this);
        AppSettings.applyTheme();   // тема, выбранная пользователем (светлая / тёмная / системная)
        ServerClock.start(this);   // общее точное время для всех телефонов
        if (isConfigured()) {
            Map<String, String> config = new HashMap<>();
            config.put("cloud_name", CLOUD_NAME);
            MediaManager.init(this, config);
        }
    }
}
