package com.example.androidmessenger.bottomnav.profile;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;
import android.graphics.drawable.Drawable;
import android.util.Log;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.example.androidmessenger.R;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.bumptech.glide.Glide;
import com.cloudinary.android.MediaManager;
import com.cloudinary.android.callback.ErrorInfo;
import com.cloudinary.android.callback.UploadCallback;
import com.example.androidmessenger.LoginActivity;
import com.example.androidmessenger.MyApp;
import com.example.androidmessenger.databinding.FragmentProfileBinding;
import com.example.androidmessenger.utils.AppSettings;
import com.example.androidmessenger.utils.PresenceUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.mlkit.nl.translate.TranslateLanguage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.Map;

public class ProfileFragment extends Fragment {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    private FragmentProfileBinding binding;

    // Системный выбор фото. Разрешения на доступ к галерее не нужны.
    // Результат (Uri выбранной картинки) приходит в лямбду; если пользователь передумал - uri == null
    private final ActivityResultLauncher<PickVisualMediaRequest> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    uploadAvatar(uri);
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view,
                              @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Нажатие и на аватарку, и на значок камеры открывает выбор фото
        binding.profileImageView.setOnClickListener(v -> selectImage());
        binding.avatarBadge.setOnClickListener(v -> selectImage());

        binding.logoutBtn.setOnClickListener(v -> {

            PresenceUtil.goOffline();
            // Выходим из аккаунта Firebase
            FirebaseAuth.getInstance().signOut();

            // Переходим на экран входа/регистрации
            Intent intent = new Intent(requireActivity(), LoginActivity.class);

            // Запрещаем возвращаться назад в профиль
            intent.setFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK |
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
            );

            startActivity(intent);
        });

        setupSettings();
        loadUserInfo();
    }

    // ---------- настройки ----------

    private void setupSettings() {
        renderSettings();

        // Тема
        binding.themeRow.setOnClickListener(v -> {
            String[] names = {"Как в системе", "Светлая", "Тёмная"};
            String[] values = {AppSettings.THEME_SYSTEM, AppSettings.THEME_LIGHT, AppSettings.THEME_DARK};
            int checked = 0;
            for (int i = 0; i < values.length; i++) {
                if (values[i].equals(AppSettings.getTheme())) checked = i;
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Тема оформления")
                    .setSingleChoiceItems(names, checked, (dialog, which) -> {
                        dialog.dismiss();
                        // приложение пересоздастся в новой теме само
                        AppSettings.setTheme(values[which]);
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        });

        // Язык, на который переводятся сообщения
        binding.langRow.setOnClickListener(v -> {
            List<String> tags = new ArrayList<>(TranslateLanguage.getAllLanguages());
            tags.sort((a, b) -> languageName(a).compareToIgnoreCase(languageName(b)));
            tags.add(0, AppSettings.LANG_SYSTEM);

            String[] names = new String[tags.size()];
            int checked = 0;
            for (int i = 0; i < tags.size(); i++) {
                names[i] = AppSettings.LANG_SYSTEM.equals(tags.get(i))
                        ? "Как в системе (" + languageName(systemLanguage()) + ")"
                        : languageName(tags.get(i));
                if (tags.get(i).equals(AppSettings.getTranslateLang())) checked = i;
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Переводить на")
                    .setSingleChoiceItems(names, checked, (dialog, which) -> {
                        AppSettings.setTranslateLang(tags.get(which));
                        com.example.androidmessenger.utils.UserLocale.publish();
                        dialog.dismiss();
                        renderSettings();
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        });

        // Язык, на котором вы говорите в голосовых
        binding.speechLangRow.setOnClickListener(v ->
                com.example.androidmessenger.speech.SpeechLanguageDialog.show(requireContext(), this::renderSettings));

        // Автоперевод по умолчанию
        binding.autoTranslateSwitch.setOnCheckedChangeListener((button, isChecked) ->
                AppSettings.setAutoTranslateDefault(isChecked));
    }

    // Подписи значений в строках настроек
    private void renderSettings() {
        if (binding == null) return;
        switch (AppSettings.getTheme()) {
            case AppSettings.THEME_LIGHT:
                binding.themeValueTv.setText("Светлая");
                break;
            case AppSettings.THEME_DARK:
                binding.themeValueTv.setText("Тёмная");
                break;
            default:
                binding.themeValueTv.setText("Как в системе");
        }
        String lang = AppSettings.getTranslateLang();
        binding.langValueTv.setText(AppSettings.LANG_SYSTEM.equals(lang)
                ? "Как в системе" : languageName(lang));
        String speech = AppSettings.getSpeechLang();
        binding.speechLangValueTv.setText(speech == null
                ? "Не выбран" : com.example.androidmessenger.speech.SpeechLanguageDialog.languageName(speech));
        binding.autoTranslateSwitch.setChecked(AppSettings.isAutoTranslateDefault());
    }

    // Язык телефона в виде кода ML Kit (или английский, если такого языка в переводчике нет)
    private String systemLanguage() {
        String tag = TranslateLanguage.fromLanguageTag(Locale.getDefault().getLanguage());
        return tag != null ? tag : TranslateLanguage.ENGLISH;
    }

    // "en" -> "Английский" (на языке телефона, с большой буквы)
    private String languageName(String tag) {
        String name = Locale.forLanguageTag(tag).getDisplayLanguage(Locale.getDefault());
        if (name.isEmpty()) return tag;
        return name.substring(0, 1).toUpperCase(Locale.getDefault()) + name.substring(1);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Экран закрыт - обращаться к его view больше нельзя
        binding = null;
    }

    private void loadUserInfo() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;

        FirebaseDatabase.getInstance(DB_URL).getReference().child("Users").child(user.getUid())
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        // ответ мог прийти уже после ухода с вкладки
                        if (binding == null || !isAdded()) return;

                        String username = snapshot.child("username").getValue(String.class);
                        String profileImage = snapshot.child("profileImage").getValue(String.class);

                        binding.usernameTv.setText(username != null ? username : "");
                        if (profileImage != null && !profileImage.isEmpty()) {
                            showAvatar(profileImage);
                        }
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {

                    }
                });
    }

    // Открывает системный выбор фото (только картинки)
    private void selectImage() {
        pickImageLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build());
    }

    /**
     * 1) показываем выбранное фото сразу, 2) загружаем его в Cloudinary,
     * 3) полученную ссылку записываем в Users/{uid}/profileImage - так её увидят и остальные экраны.
     */
    private void uploadAvatar(Uri uri) {
        if (!MyApp.isConfigured()) {
            Toast.makeText(requireContext(),
                    "Впишите CLOUD_NAME и UPLOAD_PRESET в классе MyApp", Toast.LENGTH_LONG).show();
            return;
        }
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;
        String uid = user.getUid();

        showAvatar(uri);   // сразу показываем выбранное фото
        setUploading(true);

        MediaManager.get().upload(uri)
                .unsigned(MyApp.UPLOAD_PRESET)
                // уникальное имя при каждой загрузке: иначе Cloudinary может вернуть старую картинку
                .option("public_id", "avatar_" + uid + "_" + System.currentTimeMillis())
                .callback(new UploadCallback() {
                    @Override
                    public void onStart(String requestId) {
                    }

                    @Override
                    public void onProgress(String requestId, long bytes, long totalBytes) {
                    }

                    @Override
                    public void onSuccess(String requestId, Map resultData) {
                        String url = (String) resultData.get("secure_url");

                        // Ссылки нет - записывать нечего: setValue(null) УДАЛИЛ бы аватарку из базы
                        if (url == null) {
                            runOnUi(() -> {
                                setUploading(false);
                                Toast.makeText(requireContext(),
                                        "Cloudinary не вернул ссылку на фото", Toast.LENGTH_LONG).show();
                                loadUserInfo();
                            });
                            return;
                        }

                        FirebaseDatabase.getInstance(DB_URL).getReference()
                                .child("Users").child(uid).child("profileImage")
                                .setValue(url)
                                .addOnCompleteListener(task -> runOnUi(() -> {
                                    setUploading(false);
                                    if (task.isSuccessful()) {
                                        showAvatar(url);   // показываем уже загруженную картинку из облака
                                    }
                                    Toast.makeText(requireContext(),
                                            task.isSuccessful() ? "Фото обновлено" : "Не удалось сохранить фото",
                                            Toast.LENGTH_SHORT).show();
                                }));
                    }

                    @Override
                    public void onError(String requestId, ErrorInfo error) {
                        runOnUi(() -> {
                            setUploading(false);
                            Toast.makeText(requireContext(),
                                    "Ошибка загрузки: " + error.getDescription(), Toast.LENGTH_LONG).show();
                            loadUserInfo(); // возвращаем прежнюю аватарку
                        });
                    }

                    @Override
                    public void onReschedule(String requestId, ErrorInfo error) {
                    }
                })
                .dispatch();
    }

    /**
     * Показывает аватарку в профиле. source - это либо Uri (только что выбранное фото),
     * либо String (ссылка на картинку из Cloudinary).
     * CircleImageView не рисует вообще ничего, если у него нет картинки, поэтому задаём запасной
     * значок (placeholder/error): при сбое сети человек увидит значок, а не пустое место.
     */
    private void showAvatar(Object source) {
        if (binding == null || !isAdded()) return;

        Glide.with(requireContext())
                .load(source)
                .placeholder(R.drawable.baseline_person_24)
                .error(R.drawable.baseline_person_24)
                .dontAnimate()   // CircleImageView плохо дружит с плавным появлением
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, Object model,
                                                @NonNull Target<Drawable> target, boolean isFirstResource) {
                        Log.e("Avatar", "Не удалось загрузить аватарку: " + model, e);   // причина видна в Logcat
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model,
                                                   Target<Drawable> target, @NonNull DataSource dataSource,
                                                   boolean isFirstResource) {
                        return false;
                    }
                })
                .into(binding.profileImageView);
    }

    // Пока идёт загрузка: крутится индикатор, аватарка бледнеет, повторное нажатие отключено
    private void setUploading(boolean uploading) {
        if (binding == null) return;
        binding.avatarProgress.setVisibility(uploading ? View.VISIBLE : View.GONE);
        binding.profileImageView.setAlpha(uploading ? 0.5f : 1f);
        binding.profileImageView.setEnabled(!uploading);
        binding.avatarBadge.setEnabled(!uploading);
    }

    // Выполняет код в главном потоке, но только если экран ещё жив
    private void runOnUi(Runnable action) {
        Activity activity = getActivity();
        if (activity == null) return;
        activity.runOnUiThread(() -> {
            if (binding != null && isAdded()) {
                action.run();
            }
        });
    }
}
