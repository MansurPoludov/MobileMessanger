package com.example.androidmessenger;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.PopupMenu;
import android.widget.Toast;


import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.example.androidmessenger.dictionary.DictionaryUtil;
import com.example.androidmessenger.tasks.TaskUtil;
import com.example.androidmessenger.translate.TranslationHelper;
import com.example.androidmessenger.utils.ServerClock;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.util.function.LongConsumer;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.example.androidmessenger.databinding.ActivityChatBinding;
import com.cloudinary.android.MediaManager;
import com.example.androidmessenger.message.AttachBottomSheet;
import com.example.androidmessenger.message.Message;
import com.example.androidmessenger.speech.SpeechLanguageDialog;
import com.example.androidmessenger.speech.SpeechModels;
import com.example.androidmessenger.translate.TranslationHelper;
import com.example.androidmessenger.message.MessageActionsBottomSheet;

import com.example.androidmessenger.message.MessagesAdapter;
import com.example.androidmessenger.utils.AppSettings;
import com.example.androidmessenger.utils.PresenceUtil;
import com.example.androidmessenger.utils.ChatUtil;
import com.example.androidmessenger.utils.GroupUtil;
import com.example.androidmessenger.utils.MediaUtil;
import com.example.androidmessenger.utils.PresenceText;
import com.example.androidmessenger.utils.UserNames;
import com.example.androidmessenger.utils.VoiceRecorder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public class ChatActivity extends AppCompatActivity
        implements MessageActionsBottomSheet.Callback, AttachBottomSheet.Callback {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";


    private ActivityChatBinding binding;

    private String chatId;                 // id этого чата
    private String otherUserId;            // id собеседника
    private boolean chatVisible = false;   // экран чата сейчас на виду у пользователя

    // Подписка на статус собеседника (в сети / был(а) ...)
    private DatabaseReference statusRef;

    // Блокировка: я заблокировал собеседника / собеседник заблокировал меня
    private boolean iBlocked = false;
    private boolean blockedMe = false;
    private DatabaseReference iBlockedRef, blockedMeRef;
    private ValueEventListener iBlockedListener, blockedMeListener;
    private ValueEventListener statusListener;

    // ---- "печатает..." ----
    private static final long TYPING_TIMEOUT_MS = 3000;   // сколько тишины, чтобы считать: печатать перестали
    private final Handler handler = new Handler(Looper.getMainLooper());
    private DatabaseReference myTypingRef;                 // Chats/{chatId}/typing/{мой uid}
    private DatabaseReference otherTypingRef;              // Chats/{chatId}/typing/{uid собеседника}
    private ValueEventListener typingListener;
    private boolean iAmTyping = false;                     // я сейчас печатаю
    private boolean otherIsTyping = false;                 // собеседник сейчас печатает
    private String baseStatus = "";                        // обычный статус (в сети / был(а) ...)
    private int dots = 0;                                  // сколько точек показывать в анимации
    private final Runnable stopTypingRunnable = this::stopTyping;
    private final Runnable dotsRunnable = new Runnable() {
        @Override
        public void run() {
            dots = (dots + 1) % 4;                         // 0,1,2,3,0,1...
            binding.chatStatusTv.setText(typingLabel + "...".substring(0, dots));
            handler.postDelayed(this, 400);
        }
    };

    // Список создаётся один раз; при новых данных мы его обновляем, а не пересоздаём адаптер
    private final List<Message> messages = new ArrayList<>();
    private MessagesAdapter adapter;
    private boolean autoTranslate = false;   // автоперевод в этом чате

    private DatabaseReference messagesRef;
    private ValueEventListener messagesListener;

    // «Удалить у меня»: id скрытых сообщений хранятся в Chats/{chatId}/hidden/{мой uid}
    // и видны только мне. Сам список messages = все сообщения минус скрытые.
    private final List<Message> allMessages = new ArrayList<>();
    private final java.util.Set<String> hiddenIds = new java.util.HashSet<>();
    private DatabaseReference hiddenRef;
    private ValueEventListener hiddenListener;

    // ---- групповой чат ----
    private boolean isGroup = false;
    private boolean membersLoaded = false;
    private final List<String> memberIds = new ArrayList<>();           // все участники, включая меня
    private final Map<String, String> memberNames = new HashMap<>();    // uid -> имя
    private String typingLabel = "печатает";                             // что написать в шапке, когда кто-то печатает
    private DatabaseReference groupTypingRef;
    private ValueEventListener groupTypingListener;
    private DatabaseReference groupMembersRef, groupNameRef;
    private ValueEventListener groupMembersListener, groupNameListener;
    private boolean removedFromGroup = false;

    // ---- вложения и голосовые ----
    private static final long MAX_VOICE_MS = 3 * 60 * 1000L;   // дольше 3 минут записать нельзя (WAV занимает ~2 МБ в минуту)
    private static final long MIN_VOICE_MS = 800;              // короче - считаем случайным нажатием
    private final VoiceRecorder voiceRecorder = new VoiceRecorder();
    // Человек отказался скачивать языковой пакет: до перезапуска приложения больше не спрашиваем
    private static boolean speechSkippedThisSession = false;
    private SpeechModels.Handle modelDownload = null;      // идёт скачивание языкового пакета
    private boolean recording = false;
    private boolean uploading = false;       // сейчас идёт подготовка или загрузка файла
    private String uploadRequestId = null;   // id загрузки в Cloudinary (нужен для отмены)
    private File uploadingFile = null;
    private int uploadToken = 0;             // меняется при каждой отправке и отмене: старые ответы игнорируются

    // Профиль собеседника: кнопка «Задача» возвращается сюда и открывает окно создания задачи
    private final ActivityResultLauncher<Intent> infoLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null
                        && result.getData().getBooleanExtra(ChatInfoActivity.RESULT_CREATE_TASK, false)) {
                    showCreateTaskDialog("");
                }
            });

    private final ActivityResultLauncher<PickVisualMediaRequest> pickImageLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) handlePickedUri(uri);
            });
    private final ActivityResultLauncher<PickVisualMediaRequest> pickVideoLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) handlePickedUri(uri);
            });
    private final ActivityResultLauncher<String[]> pickFileLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) handlePickedUri(uri);
            });
    private final ActivityResultLauncher<String> micPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    startRecording();
                } else {
                    Toast.makeText(this, "Без доступа к микрофону голосовое не записать",
                            Toast.LENGTH_LONG).show();
                }
            });

    private final Runnable recordTimerRunnable = new Runnable() {
        @Override
        public void run() {
            if (!recording) return;
            long elapsed = voiceRecorder.elapsedMs();
            binding.recordTimeTv.setText(MediaUtil.formatDuration(elapsed));
            binding.recordDot.setAlpha(((elapsed / 500) % 2 == 0) ? 1f : 0.25f);   // красная точка мигает
            if (elapsed >= MAX_VOICE_MS) {
                stopAndSendVoice();
                return;
            }
            handler.postDelayed(this, 200);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        binding = ActivityChatBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Светлые иконки статус-бара (время, батарея) на синей шапке,
        // тёмные иконки навигации на белой панели ввода
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), binding.getRoot());
        controller.setAppearanceLightStatusBars(false);
        boolean nightMode = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        controller.setAppearanceLightNavigationBars(!nightMode);

        setupInsets();

        chatId = getIntent().getStringExtra("chatId");
        otherUserId = getIntent().getStringExtra("userId");
        if (chatId == null) {
            finish();
            return;
        }
        isGroup = ChatUtil.isGroupId(chatId);

        // Пришли из чужого профиля по кнопке «Задача»: сразу открываем создание задачи
        if (getIntent().getBooleanExtra("createTask", false)) {
            binding.getRoot().post(() -> showCreateTaskDialog(""));
        }

        // Шапка: кому пишем
        String chatName = getIntent().getStringExtra("chatName");
        binding.chatTitleTv.setText(chatName != null ? chatName : "Chat");
        if (isGroup) {
            binding.chatAvatarIv.setImageResource(R.drawable.ic_group);
            loadGroupInfo();   // название, участники и статус "N участников"
        } else {
            loadAvatar(getIntent().getStringExtra("userId"));
            observeStatus(getIntent().getStringExtra("userId"));
            observeBlocks(getIntent().getStringExtra("userId"));
        }
        binding.chatBackBtn.setOnClickListener(v -> finish());
        // Нажатие на аватар или имя в шапке открывает профиль (у группы - информацию о ней)
        binding.chatAvatarIv.setOnClickListener(v -> openInfo());
        binding.chatTitleContainer.setOnClickListener(v -> openInfo());

        //реализация очистки чата
        binding.chatMenuBtn.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, binding.chatMenuBtn);
            popup.getMenuInflater().inflate(R.menu.chat_menu, popup.getMenu());
                        popup.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.id.action_clear_chat){
                    confirmClearChat();
                    return true;
                }
                if (item.getItemId() == R.id.action_info){
                    openInfo();
                    return true;
                }
                return false;
            });
            popup.show();

        });





        // Список сообщений: новые внизу, как в мессенджерах
        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        layoutManager.setStackFromEnd(true);
        binding.messageRv.setLayoutManager(layoutManager);
        adapter = new MessagesAdapter(messages);
        adapter.setGroupMode(isGroup);
        adapter.setOnMessageActionListener(clicked -> showMessageActions(clicked));
        binding.messageRv.setAdapter(adapter);

        // Автоперевод этого чата (по умолчанию берётся из настроек профиля)
        autoTranslate = AppSettings.isAutoTranslate(chatId);
        adapter.setAutoTranslate(autoTranslate);
        renderAutoTranslateButton();
        binding.chatTranslateBtn.setOnClickListener(v -> {
            autoTranslate = !autoTranslate;
            AppSettings.setAutoTranslate(chatId, autoTranslate);
            adapter.setAutoTranslate(autoTranslate);
            renderAutoTranslateButton();
            Toast.makeText(this, autoTranslate
                            ? "Автоперевод включён: сообщения на других языках переводятся сами"
                            : "Автоперевод выключен",
                    Toast.LENGTH_SHORT).show();
        });

        loadMessages(chatId);
        setupTyping(chatId, getIntent().getStringExtra("userId"));

        binding.sendBtn.setOnClickListener(v -> {
            if (recording) {   // во время записи стрелка отправляет голосовое
                stopAndSendVoice();
                return;
            }
            String message = binding.messageEt.getText().toString().trim();
            if (message.isEmpty()) {
                Toast.makeText(this, "Message can`t be empty", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!ensureMembersLoaded()) return;
            SimpleDateFormat simpleDateFormat =
                    new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
            String date = simpleDateFormat.format(new Date(ServerClock.now()));

            binding.messageEt.setText("");
            sendMessage(chatId, message, date);
        });

        setupInputBar();
    }

    // ---------------------------------------------------------------------------------------
    // Групповой чат
    // ---------------------------------------------------------------------------------------

    // Название и участники группы берём из базы и слушаем вживую: так чат открывается одинаково
    // и из списка, и из задачи, а добавление, выход и удаление участников видны сразу
    private void loadGroupInfo() {
        if (groupMembersListener != null) return;   // уже слушаем
        DatabaseReference chatRef = FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Chats").child(chatId);
        String myUid = Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid();

        groupNameRef = chatRef.child("name");
        groupNameListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String name = snapshot.getValue(String.class);
                if (name != null) binding.chatTitleTv.setText(name);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        groupNameRef.addValueEventListener(groupNameListener);

        groupMembersRef = chatRef.child("members");
        groupMembersListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<String> ids = new ArrayList<>();
                for (DataSnapshot member : snapshot.getChildren()) {
                    if (member.getKey() != null) ids.add(member.getKey());
                }

                // Меня удалили из группы (или группу удалили): закрываем чат
                boolean removed = !ids.isEmpty() && !ids.contains(myUid);
                boolean deleted = ids.isEmpty() && membersLoaded;
                if (removed || deleted) {
                    leaveRemovedGroup();
                    return;
                }

                memberIds.clear();
                memberIds.addAll(ids);
                membersLoaded = true;
                baseStatus = GroupUtil.participantsText(memberIds.size());
                renderStatus();

                // Имена участников нужны для строки "кто печатает"
                for (String uid : memberIds) {
                    UserNames.get(uid, n -> memberNames.put(uid, n));
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                baseStatus = "группа";
                renderStatus();
            }
        };
        groupMembersRef.addValueEventListener(groupMembersListener);
    }

    // Мы больше не в группе: возвращаемся к списку чатов и обновляем его
    private void leaveRemovedGroup() {
        if (removedFromGroup) return;
        removedFromGroup = true;
        Toast.makeText(this, "Вы больше не участник этой группы", Toast.LENGTH_LONG).show();
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        main.putExtra("open_chats", true);
        startActivity(main);
        finish();
    }

    // Пока участники не загрузились, непонятно, кому прибавлять счётчик непрочитанных
    private boolean ensureMembersLoaded() {
        if (!isGroup || membersLoaded) return true;
        Toast.makeText(this, "Загружаю участников, попробуйте ещё раз", Toast.LENGTH_SHORT).show();
        return false;
    }

    // Профиль собеседника или информация о группе
    private void openInfo() {
        Intent intent = new Intent(this, ChatInfoActivity.class);
        if (isGroup) {
            intent.putExtra(ChatInfoActivity.EXTRA_CHAT_ID, chatId);
        } else {
            String userId = getIntent().getStringExtra("userId");
            if (userId == null) return;
            intent.putExtra(ChatInfoActivity.EXTRA_USER_ID, userId);
            intent.putExtra(ChatInfoActivity.EXTRA_NAME, binding.chatTitleTv.getText().toString());
            intent.putExtra(ChatInfoActivity.EXTRA_FROM_CHAT, true);   // профиль открыт из этого чата
            infoLauncher.launch(intent);
            return;
        }
        startActivity(intent);
    }

    // ---------------------------------------------------------------------------------------
    // Строка ввода: плюсик, микрофон, запись, отправка вложений
    // ---------------------------------------------------------------------------------------

    private void setupInputBar() {
        // Микрофон, пока поле пустое, и стрелка отправки, когда в нём есть текст
        binding.messageEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                renderInputState();
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        binding.attachBtn.setOnClickListener(v -> {
            if (uploading) {
                Toast.makeText(this, "Дождитесь окончания отправки", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!ensureMembersLoaded()) return;
            new AttachBottomSheet().show(getSupportFragmentManager(), "attach");
        });
        binding.voiceBtn.setOnClickListener(v -> onMicClicked());
        binding.recordCancelBtn.setOnClickListener(v -> cancelRecording());
        binding.uploadCancelBtn.setOnClickListener(v -> cancelUpload());

        renderInputState();
    }

    private void renderInputState() {
        boolean hasText = !binding.messageEt.getText().toString().trim().isEmpty();
        binding.recordingBar.setVisibility(recording ? View.VISIBLE : View.GONE);
        binding.messageEt.setVisibility(recording ? View.GONE : View.VISIBLE);
        binding.attachBtn.setVisibility(recording ? View.GONE : View.VISIBLE);
        binding.sendBtn.setVisibility(recording || hasText ? View.VISIBLE : View.GONE);
        binding.voiceBtn.setVisibility(!recording && !hasText ? View.VISIBLE : View.GONE);
        binding.attachBtn.setAlpha(uploading ? 0.4f : 1f);
    }

    // ---- выбор файла (AttachBottomSheet.Callback) ----

    @Override
    public void onPickPhoto() {
        pickImageLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build());
    }

    @Override
    public void onPickVideo() {
        pickVideoLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE)
                .build());
    }

    @Override
    public void onPickFile() {
        pickFileLauncher.launch(new String[]{"*/*"});
    }

    // Файл выбран: проверяем размер, копируем в кэш и загружаем в облако
    private void handlePickedUri(Uri uri) {
        if (uploading) {
            Toast.makeText(this, "Дождитесь окончания отправки", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!MyApp.isConfigured()) {
            Toast.makeText(this, "Впишите CLOUD_NAME и UPLOAD_PRESET в классе MyApp", Toast.LENGTH_LONG).show();
            return;
        }

        MediaUtil.FileInfo info = MediaUtil.queryInfo(this, uri);
        // Тип определяем по самому файлу: фото, выбранное через "Файл", всё равно покажется как фото
        String type = MediaUtil.typeForMime(info.mime);
        long max = Message.TYPE_VIDEO.equals(type) ? MediaUtil.MAX_VIDEO_BYTES : MediaUtil.MAX_FILE_BYTES;
        if (info.size > max) {
            Toast.makeText(this, "Файл слишком большой (не больше " + MediaUtil.formatSize(max) + ")",
                    Toast.LENGTH_LONG).show();
            return;
        }

        final int token = ++uploadToken;
        uploading = true;
        showUploadBar("Подготовка: " + info.name);
        MediaUtil.copyToCache(this, uri, max, new MediaUtil.CopyCallback() {
            @Override
            public void onReady(File file) {
                if (token != uploadToken) {   // пока копировали, отправку отменили
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                    return;
                }
                info.size = file.length();
                startUpload(file, info, type, 0, token);
            }

            @Override
            public void onError(String message) {
                if (token != uploadToken) return;
                finishUpload();
                if (!isDestroyed()) Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    // Загрузка в Cloudinary, потом сообщение в чат со ссылкой на файл
    private void startUpload(File file, MediaUtil.FileInfo info, String type, long durationMs, int token) {
        startUpload(file, info, type, durationMs, token, null, null);
    }

    // transcript и transcriptLang есть только у голосового с распознанной речью
    private void startUpload(File file, MediaUtil.FileInfo info, String type, long durationMs, int token,
                             String transcript, String transcriptLang) {
        String myUid = Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid();
        String resourceType = Message.TYPE_FILE.equals(type) ? "raw"
                : Message.TYPE_IMAGE.equals(type) ? "image" : "video";   // звук в Cloudinary тоже идёт как "video"

        uploading = true;
        uploadingFile = file;
        showUploadBar("Отправка: " + info.name);

        uploadRequestId = MediaUtil.upload(file, resourceType,
                MediaUtil.publicId(type, myUid, info.name), new MediaUtil.UploadListener() {
                    @Override
                    public void onProgress(int percent) {
                        if (token != uploadToken || isDestroyed()) return;
                        binding.uploadProgress.setIndeterminate(false);
                        binding.uploadProgress.setProgress(percent);
                        binding.uploadText.setText("Отправка: " + info.name + " — " + percent + "%");
                    }

                    @Override
                    public void onSuccess(String url) {
                        if (token != uploadToken) return;
                        finishUpload();
                        sendMediaMessage(type, url, info.name, info.size, durationMs, transcript, transcriptLang);
                    }

                    @Override
                    public void onError(String message) {
                        if (token != uploadToken) return;
                        finishUpload();
                        if (!isDestroyed()) {
                            Toast.makeText(ChatActivity.this, "Не удалось отправить: " + message,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private void sendMediaMessage(String type, String url, String fileName, long size, long durationMs,
                                  String transcript, String transcriptLang) {
        Map<String, Object> extra = new HashMap<>();
        extra.put("type", type);
        extra.put("mediaUrl", url);
        extra.put("fileSize", size);
        if (Message.TYPE_FILE.equals(type)) extra.put("fileName", fileName);
        if (Message.TYPE_VOICE.equals(type)) {
            extra.put("duration", durationMs);
            if (transcript != null && !transcript.isEmpty()) {   // текст, распознанный на телефоне отправителя
                extra.put("transcript", transcript);
                if (transcriptLang != null) extra.put("transcriptLang", transcriptLang);
            }
        }

        // text у вложения - короткая подпись: она видна в списке чатов вместо самого файла
        String label;
        switch (type) {
            case Message.TYPE_IMAGE:
                label = "📷 Фото";
                break;
            case Message.TYPE_VIDEO:
                label = "🎬 Видео";
                break;
            case Message.TYPE_VOICE:
                label = "🎤 Голосовое сообщение";
                break;
            default:
                label = "📎 " + fileName;
        }
        String date = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                .format(new Date(ServerClock.now()));
        sendMessage(chatId, label, date, extra);
    }

    // Полоса "Отправка…" над строкой ввода
    private void showUploadBar(String text) {
        binding.uploadText.setText(text);
        binding.uploadProgress.setIndeterminate(true);
        binding.uploadBar.setVisibility(View.VISIBLE);
        renderInputState();
    }

    private void finishUpload() {
        uploading = false;
        uploadRequestId = null;
        if (uploadingFile != null) {
            //noinspection ResultOfMethodCallIgnored
            uploadingFile.delete();
            uploadingFile = null;
        }
        if (!isDestroyed()) {
            binding.uploadBar.setVisibility(View.GONE);
            renderInputState();
        }
    }

    private void cancelUpload() {
        uploadToken++;   // ответы отменённой отправки больше никого не интересуют
        if (modelDownload != null) {
            modelDownload.cancel();
            modelDownload = null;
        }
        if (uploadRequestId != null) {
            try {
                MediaManager.get().cancelRequest(uploadRequestId);
            } catch (Exception ignored) {
            }
        }
        finishUpload();
    }

    // ---- голосовые ----

    private void onMicClicked() {
        if (uploading) {
            Toast.makeText(this, "Дождитесь окончания отправки", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!ensureMembersLoaded()) return;
        if (!MyApp.isConfigured()) {
            Toast.makeText(this, "Впишите CLOUD_NAME и UPLOAD_PRESET в классе MyApp", Toast.LENGTH_LONG).show();
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            startRecording();
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
        }
    }

    // Язык речи - отдельная настройка (профиль -> "Язык речи"): он не обязан совпадать с языком перевода
    private void startRecording() {
        String speechLang = AppSettings.getSpeechLang();
        if (speechLang == null) {   // ещё не выбирали: спрашиваем один раз, потом запись продолжается
            SpeechLanguageDialog.show(this, this::startRecording);
            return;
        }
        SpeechModels.Entry entry = SpeechModels.forLang(speechLang);   // для "Без текста" будет null

        if (entry == null || speechSkippedThisSession || SpeechModels.isInstalled(this, entry)) {
            // Пакета для языка нет в списке, человек отказался или пакет уже установлен
            beginRecording(entry != null && !speechSkippedThisSession ? entry : null);
            return;
        }

        // Пакета ещё нет: предлагаем скачать
        String language = Locale.forLanguageTag(entry.lang).getDisplayLanguage(Locale.getDefault());
        new MaterialAlertDialogBuilder(this)
                .setTitle("Текст для голосовых")
                .setMessage("Чтобы под вашим голосовым сообщением появлялся текст, который собеседник "
                        + "сможет перевести, нужен языковой пакет «" + language + "» (около "
                        + entry.sizeMb + " МБ). Он скачивается один раз и потом работает без интернета.")
                .setPositiveButton("Скачать", (d, w) -> downloadSpeechModel(entry))
                .setNegativeButton("Записать без текста", (d, w) -> {
                    speechSkippedThisSession = true;
                    beginRecording(null);
                })
                .show();
    }

    private void beginRecording(SpeechModels.Entry entry) {
        adapter.stopVoice();   // чужое голосовое не должно попасть в запись
        boolean started = entry != null
                ? voiceRecorder.start(this, SpeechModels.modelDir(this, entry).getAbsolutePath(), entry.lang)
                : voiceRecorder.start(this, null, null);
        if (!started) {
            Toast.makeText(this, "Не удалось начать запись", Toast.LENGTH_SHORT).show();
            return;
        }
        recording = true;
        binding.recordTimeTv.setText("0:00");
        renderInputState();
        handler.post(recordTimerRunnable);
    }

    private void downloadSpeechModel(SpeechModels.Entry entry) {
        final int token = ++uploadToken;
        uploading = true;
        showUploadBar("Загрузка языкового пакета… 0%");
        modelDownload = SpeechModels.download(this, entry, new SpeechModels.Listener() {
            @Override
            public void onProgress(int percent) {
                if (token != uploadToken || isDestroyed()) return;
                binding.uploadProgress.setIndeterminate(false);
                binding.uploadProgress.setProgress(percent);
                binding.uploadText.setText("Загрузка языкового пакета… " + percent + "%");
            }

            @Override
            public void onDone() {
                if (token != uploadToken) return;
                modelDownload = null;
                finishUpload();
                if (!isDestroyed()) {
                    Toast.makeText(ChatActivity.this,
                            "Языковой пакет установлен. Нажмите на микрофон, чтобы записать голосовое",
                            Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onError(String message) {
                if (token != uploadToken) return;
                modelDownload = null;
                finishUpload();
                if (!isDestroyed()) Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void cancelRecording() {
        handler.removeCallbacks(recordTimerRunnable);
        voiceRecorder.cancel();
        recording = false;
        renderInputState();
    }

    private void stopAndSendVoice() {
        handler.removeCallbacks(recordTimerRunnable);
        boolean recognizing = voiceRecorder.hasRecognition();
        recording = false;

        // После остановки распознаватель доделывает последние секунды: показываем, что идёт работа
        final int token = ++uploadToken;
        uploading = true;
        showUploadBar(recognizing ? "Распознаю речь…" : "Подготовка…");

        voiceRecorder.stop(result -> {
            if (token != uploadToken) {   // пока ждали, отправку отменили
                if (result != null) {
                    //noinspection ResultOfMethodCallIgnored
                    result.file.delete();
                }
                return;
            }
            if (result == null || result.durationMs < MIN_VOICE_MS) {
                if (result != null) {
                    //noinspection ResultOfMethodCallIgnored
                    result.file.delete();
                }
                finishUpload();
                if (!isDestroyed()) {
                    Toast.makeText(this, "Слишком короткое сообщение", Toast.LENGTH_SHORT).show();
                }
                return;
            }

            MediaUtil.FileInfo info = new MediaUtil.FileInfo();
            info.name = "Голосовое сообщение";
            info.mime = "audio/wav";
            info.size = result.file.length();
            startUpload(result.file, info, Message.TYPE_VOICE, result.durationMs, token,
                    result.transcript, result.language);
        });
    }

    private void showMessageActions(Message message){
        String myUid = Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid();
        boolean isMine = message.getOwnerId().equals(myUid);
        MessageActionsBottomSheet.newInstance(message.getId(), message.getText(), isMine, message.getType())
                .show(getSupportFragmentManager(), "message_actions");

    }

    @Override
    public void onTranslateClicked(String messageText) {
        showTranslation(messageText);
    }

    @Override
    public void onCopyClicked(String messageText) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("message", messageText));
        Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show();
    }

    /**
     * Удаление. Своё сообщение: на выбор «у меня» или «у всех». Чужое: только «у меня»,
     * потому что стереть переписку у собеседника нельзя.
     */
    @Override
    public void onDeleteClicked(String messageId, boolean isMine) {
        if (messageId == null || messageId.isEmpty()) return;

        if (isMine) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Удалить сообщение?")
                    .setItems(new String[]{"Удалить у меня", "Удалить у всех"}, (dialog, which) -> {
                        if (which == 0) deleteForMe(messageId);
                        else deleteForEveryone(messageId);
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
        } else {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Удалить сообщение?")
                    .setMessage("Оно исчезнет только у вас, у собеседника останется.")
                    .setNegativeButton("Отмена", null)
                    .setPositiveButton("Удалить у меня", (dialog, which) -> deleteForMe(messageId))
                    .show();
        }
    }

    // Сообщение пропадает у обоих участников
    private void deleteForEveryone(String messageId) {
        if (messagesRef == null) return;
        messagesRef.child(messageId).removeValue().addOnFailureListener(e ->
                Toast.makeText(this, "Не удалось удалить сообщение", Toast.LENGTH_SHORT).show());
    }

    // Сообщение скрывается только у меня: в базе остаётся, но я его больше не вижу
    private void deleteForMe(String messageId) {
        if (hiddenRef == null) return;
        hiddenRef.child(messageId).setValue(true).addOnFailureListener(e ->
                Toast.makeText(this, "Не удалось удалить сообщение", Toast.LENGTH_SHORT).show());
    }

    // Кнопка в шапке: яркая, когда автоперевод включён, бледная, когда выключен
    private void renderAutoTranslateButton() {
        binding.chatTranslateBtn.setAlpha(autoTranslate ? 1f : 0.55f);
        binding.chatTranslateBtn.setBackgroundResource(autoTranslate
                ? R.drawable.translate_btn_on_bg : 0);
        binding.chatTranslateBtn.setContentDescription(
                autoTranslate ? "Автоперевод включён" : "Автоперевод выключен");
    }

    // "Перевести": определяем язык, переводим и показываем результат с кнопкой "В словарь"
    private void showTranslation(String original) {
        // Окно ожидания: при первом переводе с нового языка скачивается языковая модель
        View progressView = getLayoutInflater().inflate(R.layout.dialog_progress, null);
        boolean[] cancelled = {false};
        AlertDialog progress = new MaterialAlertDialogBuilder(this)
                .setView(progressView)
                .setOnCancelListener(d -> cancelled[0] = true)
                .create();
        progress.show();

        TranslationHelper.translate(original, new TranslationHelper.Callback() {
            @Override
            public void onSuccess(String sourceLang, String targetLang, String translation) {
                if (cancelled[0] || isDestroyed()) return;
                progress.dismiss();
                showTranslationResult(original, translation, sourceLang, targetLang);
            }

            @Override
            public void onError(String message) {
                if (cancelled[0] || isDestroyed()) return;
                progress.dismiss();
                Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showTranslationResult(String original, String translation,
                                       String sourceLang, String targetLang) {
        View view = getLayoutInflater().inflate(R.layout.dialog_translation, null);
        TextView langTv = view.findViewById(R.id.lang_tv);
        TextView originalTv = view.findViewById(R.id.original_tv);
        TextView translationTv = view.findViewById(R.id.translation_tv);

        langTv.setText(languageName(sourceLang) + " → " + languageName(targetLang));
        originalTv.setText(original);
        translationTv.setText(translation);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Перевод")
                .setView(view)
                .setNegativeButton("Закрыть", null)
                .setPositiveButton("В словарь", (dialog, which) ->
                        DictionaryUtil.add(original, translation, sourceLang, success ->
                                Toast.makeText(this,
                                        success ? "Добавлено в словарь" : "Не удалось добавить",
                                        Toast.LENGTH_SHORT).show()))
                .show();
    }

    // "en" -> "английский" (на языке телефона)
    private String languageName(String tag) {
        return Locale.forLanguageTag(tag).getDisplayLanguage(Locale.getDefault());
    }

    @Override
    public void onMakeTaskClicked(String messageText) {
        showCreateTaskDialog(messageText);
    }

    private void showCreateTaskDialog(String messageText) {
        View view = getLayoutInflater().inflate(R.layout.dialog_create_task, null);
        EditText titleEt = view.findViewById(R.id.task_title_et);
        TextView dueTv = view.findViewById(R.id.task_due_tv);
        RadioGroup assigneeGroup = view.findViewById(R.id.assignee_group);

        titleEt.setText(messageText);                       // текст сообщения подставляем сразу
        if (otherUserId == null) {
            view.findViewById(R.id.rb_partner).setVisibility(View.GONE);   // некому поручать
        }

        // Выбранный срок. Это массив из одного элемента, потому что лямбда может менять
        // только содержимое массива, а саму обычную переменную менять не может
        long[] dueTime = {0};
        dueTv.setOnClickListener(v -> pickDateTime(millis -> {
            dueTime[0] = millis;
            dueTv.setText("Срок: " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                    .format(new Date(millis)));
        }));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Новая задача")
                .setView(view)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Создать", null)   // настоящий обработчик ставим ниже
                .create();
        dialog.show();

        // Обработчик ставим ПОСЛЕ show(): иначе диалог закроется при любом нажатии,
        // даже если поля заполнены неверно, и введённое пропадёт
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = titleEt.getText().toString().trim();
            if (title.isEmpty()) {
                Toast.makeText(this, "Введите текст задачи", Toast.LENGTH_SHORT).show();
                return;   // диалог остаётся открытым
            }
            if (dueTime[0] == 0) {
                Toast.makeText(this, "Выберите срок", Toast.LENGTH_SHORT).show();
                return;
            }
            // Сравниваем с ТОЧНЫМ временем (серверным), а не с часами телефона.
            // Выбор даты разрешает "сегодня", а время внутри дня мог оказаться прошлым
            if (dueTime[0] <= ServerClock.now()) {
                Toast.makeText(this, "Срок должен быть в будущем", Toast.LENGTH_SHORT).show();
                return;
            }

            String myUid = Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid();
            boolean toPartner = assigneeGroup.getCheckedRadioButtonId() == R.id.rb_partner;
            String assigneeId = toPartner ? otherUserId : myUid;

            TaskUtil.createTask(title, assigneeId, chatId, otherUserId, dueTime[0], success -> {
                Toast.makeText(this, success ? "Задача создана" : "Не удалось создать задачу",
                        Toast.LENGTH_SHORT).show();

                // Задачу поручили собеседнику: сообщаем ему прямо в чате. Сообщение идёт обычным путём,
                // поэтому у него появится счётчик непрочитанных, а чат поднимется наверх списка
                if (success && toPartner) {
                    SimpleDateFormat format = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());
                    String dueText = format.format(new Date(dueTime[0]));
                    String sentAt = format.format(new Date(ServerClock.now()));
                    sendMessage(chatId, "📌 Задача: " + title + "\nСрок: " + dueText, sentAt);
                }
            });
            dialog.dismiss();
        });
    }

    // Сначала выбор даты, потом времени. Результат отдаём в миллисекундах
    private void pickDateTime(LongConsumer onPicked) {
        // Окна выбора открываем на "сейчас" по точному времени
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(ServerClock.now());

        DatePickerDialog datePicker = new DatePickerDialog(this, (picker, year, month, day) ->
                new TimePickerDialog(this, (timePicker, hour, minute) -> {
                    Calendar chosen = Calendar.getInstance();
                    chosen.set(year, month, day, hour, minute, 0);
                    chosen.set(Calendar.MILLISECOND, 0);
                    onPicked.accept(chosen.getTimeInMillis());
                }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show(),
                now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH));

        datePicker.getDatePicker().setMinDate(ServerClock.now() - 1000);   // прошлые дни выбирать нельзя
        datePicker.show();
    }


    @Override
    protected void onStart() {
        super.onStart();
        chatVisible = true;
        markAsRead();   // зашли в чат - все сообщения считаются прочитанными
        PresenceUtil.onActivityStarted();
    }

    @Override
    protected void onStop() {
        super.onStop();
        chatVisible = false;
        if (recording) cancelRecording();   // микрофон не должен писать, когда экран не на виду
        if (adapter != null) {
            adapter.stopVoice();
            adapter.stopSpeaking();
        }
        stopTyping();   // ушли с экрана - собеседнику "печатает" показывать больше не нужно
        PresenceUtil.onActivityStopped();
    }

    /**
     * Приложение рисуется под статус-баром и навигацией (edge-to-edge),
     * поэтому отступы нужно задать вручную:
     *  - шапка опускается ниже статус-бара,
     *  - панель ввода поднимается над навигацией и клавиатурой.
     */
    private void setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());

            binding.chatHeader.setPadding(bars.left, bars.top, bars.right, 0);
            binding.inputContainer.setPadding(
                    bars.left, 0, bars.right, Math.max(bars.bottom, ime.bottom));

            // Когда открылась клавиатура — показываем последнее сообщение
            if (insets.isVisible(WindowInsetsCompat.Type.ime())) {
                binding.messageRv.post(() -> {
                    if (adapter != null && adapter.getItemCount() > 0) {
                        binding.messageRv.scrollToPosition(adapter.getItemCount() - 1);
                    }
                });
            }
            return insets;
        });
    }

    private void loadAvatar(String userId) {
        if (userId == null) return;
        FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Users").child(userId).child("profileImage")
                .get()
                .addOnSuccessListener(snapshot -> {
                    String url = snapshot.getValue(String.class);
                    if (url != null && !url.isEmpty() && !isDestroyed()) {
                        Glide.with(this).load(url).into(binding.chatAvatarIv);
                    }
                });
    }

    // ---- блокировка ----

    private void observeBlocks(String other) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (other == null || me == null) return;
        DatabaseReference root = FirebaseDatabase.getInstance(DB_URL).getReference();

        iBlockedRef = root.child("Blocked").child(me.getUid()).child(other);
        iBlockedListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                iBlocked = snapshot.exists();
                renderBlocked(other);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        iBlockedRef.addValueEventListener(iBlockedListener);

        blockedMeRef = root.child("BlockedBy").child(me.getUid()).child(other);
        blockedMeListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                blockedMe = snapshot.exists();
                renderBlocked(other);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        blockedMeRef.addValueEventListener(blockedMeListener);
    }

    // Строку ввода закрывает плашка: "Вы заблокировали..." с кнопкой, либо просто пояснение
    private void renderBlocked(String other) {
        boolean blocked = iBlocked || blockedMe;
        binding.blockedBar.setVisibility(blocked ? View.VISIBLE : View.GONE);
        if (!blocked) return;
        if (recording) voiceRecorder.cancel();

        if (iBlocked) {
            binding.blockedTextTv.setText("Вы заблокировали этого пользователя");
            binding.unblockTv.setVisibility(View.VISIBLE);
            binding.unblockTv.setOnClickListener(v ->
                    com.example.androidmessenger.utils.BlockUtil.setBlocked(other, false, ok -> {
                        if (!ok) Toast.makeText(this, "Не удалось разблокировать", Toast.LENGTH_SHORT).show();
                    }));
        } else {
            binding.blockedTextTv.setText("Вы не можете писать этому пользователю");
            binding.unblockTv.setVisibility(View.GONE);
        }
    }

    private void sendMessage(String chatId, String message, String date) {
        sendMessage(chatId, message, date, null);
    }

    // extra - дополнительные поля вложения (type, mediaUrl, ...). У обычного текста их нет
    private void sendMessage(String chatId, String message, String date, Map<String, Object> extra) {
        if (iBlocked || blockedMe) {   // на всякий случай: сюда сходятся все способы отправки
            Toast.makeText(this, "Отправка недоступна", Toast.LENGTH_SHORT).show();
            return;
        }
        DatabaseReference chatRef = FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Chats").child(chatId);

        String myUid = Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid();
        HashMap<String, Object> messageInfo = new HashMap<>();
        messageInfo.put("text", message);
        messageInfo.put("ownerId", myUid);
        messageInfo.put("date", date);
        messageInfo.put("time", ServerValue.TIMESTAMP);   // числовое время сервера: по нему сортируются чаты
        if (extra != null) messageInfo.putAll(extra);

        String messageId = chatRef.child("messages").push().getKey();
        if (messageId == null) return;

        // Одна запись сразу в два места: само сообщение и "+1 непрочитанное" у получателей.
        // ServerValue.increment(1) увеличивает число на сервере, поэтому счётчик не собьётся,
        // даже если несколько человек пишут одновременно.
        Map<String, Object> updates = new HashMap<>();
        updates.put("messages/" + messageId, messageInfo);
        if (isGroup) {
            for (String uid : memberIds) {
                if (!uid.equals(myUid)) updates.put("unread/" + uid, ServerValue.increment(1));
            }
        } else if (otherUserId != null) {
            updates.put("unread/" + otherUserId, ServerValue.increment(1));
        }
        chatRef.updateChildren(updates);
    }

    // Обнуляет МОЙ счётчик непрочитанных в этом чате: Chats/{chatId}/unread/{мой uid} = 0
    private void markAsRead() {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (chatId == null || me == null) return;
        FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Chats").child(chatId).child("unread").child(me.getUid()).setValue(0);
    }


    // Окно "Вы уверены?" перед очисткой чата
    private void confirmClearChat() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Очистить чат?")
                .setMessage(isGroup
                        ? "Все сообщения исчезнут только у вас, у остальных участников переписка останется."
                        : "Все сообщения исчезнут только у вас, у собеседника переписка останется.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Очистить", (dialog, which) -> {

                    ChatUtil.clearChat(chatId, success -> {
                        // Здесь будет настоящее удаление (шаг A5). Пока заглушка:
                        Toast.makeText(this, success ? "Чат очищен" : "Не удалось очистить чат", Toast.LENGTH_SHORT).show();
                    });

                })
                .show();
    }

    private void loadMessages(String chatId) {
        messagesRef = FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Chats").child(chatId).child("messages");

        messagesListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                allMessages.clear();
                for (DataSnapshot messageSnapshot : snapshot.getChildren()) {
                    String ownerId = messageSnapshot.child("ownerId").getValue(String.class);
                    String text = messageSnapshot.child("text").getValue(String.class);
                    String date = messageSnapshot.child("date").getValue(String.class);
                    if (ownerId == null || text == null) continue; // пропускаем "битые" записи
                    Message message = new Message(messageSnapshot.getKey(), ownerId, text,
                            date != null ? date : "");
                    // Вложения: картинка, видео, файл, голосовое. У обычного текста этих полей нет
                    message.setType(messageSnapshot.child("type").getValue(String.class));
                    message.setMediaUrl(messageSnapshot.child("mediaUrl").getValue(String.class));
                    message.setFileName(messageSnapshot.child("fileName").getValue(String.class));
                    Long fileSize = messageSnapshot.child("fileSize").getValue(Long.class);
                    if (fileSize != null) message.setFileSize(fileSize);
                    Long duration = messageSnapshot.child("duration").getValue(Long.class);
                    if (duration != null) message.setDuration(duration);
                    // Текст голосового (распознан на телефоне отправителя) и язык, на котором он сказан
                    message.setTranscript(messageSnapshot.child("transcript").getValue(String.class));
                    message.setTranscriptLang(messageSnapshot.child("transcriptLang").getValue(String.class));
                    allMessages.add(message);
                }
                rebuildMessages(true);
                // Сообщение пришло, пока я смотрю на чат - значит, оно сразу прочитано
                if (chatVisible) {
                    markAsRead();
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Toast.makeText(ChatActivity.this, "Failed to load messages", Toast.LENGTH_SHORT).show();
            }
        };
        messagesRef.addValueEventListener(messagesListener);

        // Какие сообщения я скрыл у себя
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me != null) {
            hiddenRef = FirebaseDatabase.getInstance(DB_URL).getReference()
                    .child("Chats").child(chatId).child("hidden").child(me.getUid());
            hiddenListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    hiddenIds.clear();
                    for (DataSnapshot hidden : snapshot.getChildren()) {
                        if (hidden.getKey() != null) hiddenIds.add(hidden.getKey());
                    }
                    rebuildMessages(false);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) { }
            };
            hiddenRef.addValueEventListener(hiddenListener);
        }
    }

    // Список на экране: все сообщения чата без тех, что я скрыл у себя
    private void rebuildMessages(boolean scrollToEnd) {
        messages.clear();
        for (Message m : allMessages) {
            if (!hiddenIds.contains(m.getId())) messages.add(m);
        }
        adapter.notifyDataSetChanged();
        if (scrollToEnd && !messages.isEmpty()) {
            binding.messageRv.scrollToPosition(messages.size() - 1);
        }
    }



    private void observeStatus(String userId) {
        if (userId == null) return;
        statusRef = FirebaseDatabase.getInstance(DB_URL).getReference().child("Users").child(userId);
        statusListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Boolean online = snapshot.child("online").getValue(Boolean.class);
                Long lastSeen = snapshot.child("lastSeen").getValue(Long.class);

                // зелёная точка на аватарке в шапке
                binding.chatOnlineDot.setVisibility(Boolean.TRUE.equals(online) ? View.VISIBLE : View.GONE);

                if (Boolean.TRUE.equals(online)) {
                    baseStatus = "в сети";
                } else if (lastSeen != null) {
                    baseStatus = formatLastSeen(lastSeen);
                } else {
                    baseStatus = "не в сети";
                }
                renderStatus();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        statusRef.addValueEventListener(statusListener);
    }


    private String formatLastSeen(long lastSeenMillis) {
        return PresenceText.lastSeen(lastSeenMillis);
    }

    /**
     * "Печатает...": в базе у чата есть узел typing с отметками true/false для каждого участника.
     *  - пока я набираю текст, у меня в typing/{мой uid} стоит true;
     *  - у собеседника то же самое, и я подписываюсь на его отметку.
     */
    private void setupTyping(String chatId, String otherUserId) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return;

        DatabaseReference typingRoot = FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Chats").child(chatId).child("typing");
        myTypingRef = typingRoot.child(me.getUid());

        // 1) сообщаем собеседнику, что МЫ печатаем
        binding.messageEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (s.toString().trim().isEmpty()) {
                    stopTyping();     // поле пустое (или сообщение отправлено)
                } else {
                    startTyping();
                }
            }

            @Override
            public void afterTextChanged(Editable s) { }
        });

        // 2а) в группе смотрим на отметки всех участников сразу
        if (isGroup) {
            groupTypingRef = typingRoot;
            groupTypingListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    List<String> typingNames = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        String uid = child.getKey();
                        if (uid == null || uid.equals(me.getUid())) continue;
                        if (Boolean.TRUE.equals(child.getValue(Boolean.class))) {
                            String name = memberNames.get(uid);
                            typingNames.add(name != null ? name : "Кто-то");
                        }
                    }
                    otherIsTyping = !typingNames.isEmpty();
                    if (typingNames.size() == 1) {
                        typingLabel = typingNames.get(0) + " печатает";
                    } else if (typingNames.size() == 2) {
                        typingLabel = typingNames.get(0) + " и " + typingNames.get(1) + " печатают";
                    } else if (typingNames.size() > 2) {
                        typingLabel = "Печатают несколько человек";
                    }
                    renderStatus();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) { }
            };
            groupTypingRef.addValueEventListener(groupTypingListener);
            return;
        }

        // 2) смотрим, печатает ли СОБЕСЕДНИК
        if (otherUserId == null) return;
        otherTypingRef = typingRoot.child(otherUserId);
        typingListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                otherIsTyping = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                renderStatus();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        otherTypingRef.addValueEventListener(typingListener);
    }

    private void startTyping() {
        if (myTypingRef == null) return;
        if (!iAmTyping) {
            iAmTyping = true;
            myTypingRef.onDisconnect().setValue(false);  // если приложение убьют - сервер сам снимет отметку
            myTypingRef.setValue(true);
        }
        // Каждая новая буква продлевает "печатаю"; после 3 секунд тишины отметка снимается
        handler.removeCallbacks(stopTypingRunnable);
        handler.postDelayed(stopTypingRunnable, TYPING_TIMEOUT_MS);
    }

    private void stopTyping() {
        handler.removeCallbacks(stopTypingRunnable);
        if (myTypingRef != null && iAmTyping) {
            iAmTyping = false;
            myTypingRef.setValue(false);
        }
    }

    // Показывает в шапке либо анимацию "печатает...", либо обычный статус
    private void renderStatus() {
        handler.removeCallbacks(dotsRunnable);
        if (otherIsTyping) {
            binding.chatStatusTv.setTextColor(ContextCompat.getColor(this, R.color.white));
            dots = 0;
            handler.post(dotsRunnable);   // дальше точки добавляются каждые 400 мс
        } else {
            binding.chatStatusTv.setTextColor(ContextCompat.getColor(this, R.color.brand_blue_soft));
            binding.chatStatusTv.setText(baseStatus);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Отписываемся, чтобы слушатель не работал после закрытия экрана
        if (messagesRef != null && messagesListener != null) {
            messagesRef.removeEventListener(messagesListener);
        }

        if (hiddenRef != null && hiddenListener != null) {
            hiddenRef.removeEventListener(hiddenListener);
        }

        if (statusRef != null && statusListener != null) {
            statusRef.removeEventListener(statusListener);
        }
        if (iBlockedRef != null && iBlockedListener != null) iBlockedRef.removeEventListener(iBlockedListener);
        if (blockedMeRef != null && blockedMeListener != null) blockedMeRef.removeEventListener(blockedMeListener);

        if (recording) voiceRecorder.cancel();
        if (modelDownload != null) modelDownload.cancel();
        if (adapter != null) adapter.shutdown();
        if (groupMembersRef != null && groupMembersListener != null) {
            groupMembersRef.removeEventListener(groupMembersListener);
        }
        if (groupNameRef != null && groupNameListener != null) {
            groupNameRef.removeEventListener(groupNameListener);
        }
        if (groupTypingRef != null && groupTypingListener != null) {
            groupTypingRef.removeEventListener(groupTypingListener);
        }
        stopTyping();
        handler.removeCallbacksAndMessages(null);   // останавливаем анимацию точек
        if (otherTypingRef != null && typingListener != null) {
            otherTypingRef.removeEventListener(typingListener);
        }
    }
}