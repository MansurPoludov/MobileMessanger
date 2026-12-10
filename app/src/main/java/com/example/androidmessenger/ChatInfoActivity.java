package com.example.androidmessenger;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.example.androidmessenger.databinding.ActivityChatInfoBinding;
import com.example.androidmessenger.message.Message;
import com.example.androidmessenger.users.GroupMemberAdapter;
import com.example.androidmessenger.users.User;
import com.example.androidmessenger.utils.BlockUtil;
import com.example.androidmessenger.utils.ChatUtil;
import com.example.androidmessenger.utils.ServerClock;
import com.example.androidmessenger.utils.GroupUtil;
import com.example.androidmessenger.utils.PresenceText;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Один экран для двух случаев:
 *  - профиль собеседника из личного чата (EXTRA_USER_ID): фото, имя, статус;
 *  - информация о группе (EXTRA_CHAT_ID): название, участники и их роли, ссылка-приглашение,
 *    добавление и удаление участников, назначение админов, выход из группы.
 *
 * Права: админ может переименовать группу, добавлять и удалять участников, назначать админов
 * и управлять ссылкой. Владелец (создатель) ещё и может снимать с других права админа,
 * его самого удалить или лишить прав нельзя. Выйти из группы может любой участник.
 */
public class ChatInfoActivity extends AppCompatActivity {

    public static final String EXTRA_CHAT_ID = "chatId";
    public static final String EXTRA_USER_ID = "userId";
    public static final String EXTRA_NAME = "name";
    // Профиль открыт из личного чата с этим человеком (тогда «Написать» просто возвращает в чат)
    public static final String EXTRA_FROM_CHAT = "fromChat";
    // Ключ результата: из профиля нажали «Задача», чат должен открыть окно создания задачи
    public static final String RESULT_CREATE_TASK = "createTask";

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    private ActivityChatInfoBinding binding;
    private String chatId;
    private String userId;
    private String myUid;
    private boolean isGroup;

    // профиль собеседника
    private String userName = "";
    private String userImage = "";
    private boolean fromChat;
    private String dmChatId;   // id личного чата с этим человеком (у обоих одинаковый)

    // подписки на базу: снимаем в onDestroy
    private final List<DatabaseReference> refs = new ArrayList<>();
    private final List<ValueEventListener> listeners = new ArrayList<>();

    // состояние группы
    private String groupName = "";
    private String creator;
    private String inviteCode;
    private boolean adminsNodeExists = false;
    private boolean membersLoaded = false;
    private boolean migrationDone = false;
    private boolean leaving = false;
    private final Set<String> members = new LinkedHashSet<>();
    private final Set<String> admins = new LinkedHashSet<>();
    private GroupMemberAdapter memberAdapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        binding = ActivityChatInfoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        binding.infoBackBtn.setOnClickListener(v -> finish());

        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        userId = getIntent().getStringExtra(EXTRA_USER_ID);
        if (me == null || (chatId == null && userId == null)) {
            finish();
            return;
        }
        myUid = me.getUid();
        isGroup = chatId != null;

        if (isGroup) {
            setupGroup();
        } else {
            setupUser();
        }
    }

    // ---------------------------------------------------------------------------------------
    // Профиль собеседника
    // ---------------------------------------------------------------------------------------

    private void setupUser() {
        fromChat = getIntent().getBooleanExtra(EXTRA_FROM_CHAT, false);
        dmChatId = ChatUtil.generateChatId(myUid, userId);

        binding.infoTitleTv.setText("Профиль");
        String name = getIntent().getStringExtra(EXTRA_NAME);
        if (name != null) {
            userName = name;
            binding.infoNameTv.setText(name);
        }
        binding.userSection.setVisibility(View.VISIBLE);
        setupBlock();

        binding.actionMessage.setOnClickListener(v -> openChat(false));
        binding.actionTask.setOnClickListener(v -> openChat(true));

        listen(FirebaseDatabase.getInstance(DB_URL).getReference().child("Users").child(userId),
                new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        String username = snapshot.child("username").getValue(String.class);
                        String image = snapshot.child("profileImage").getValue(String.class);
                        Boolean online = snapshot.child("online").getValue(Boolean.class);
                        Long lastSeen = snapshot.child("lastSeen").getValue(Long.class);

                        if (username != null) {
                            userName = username;
                            binding.infoNameTv.setText(username);
                        }
                        userImage = image != null ? image : "";

                        // «в сети» выделяем цветом, чтобы было видно с первого взгляда
                        binding.infoSubTv.setText(PresenceText.status(online, lastSeen));
                        binding.infoSubTv.setTextColor(ContextCompat.getColor(ChatInfoActivity.this,
                                Boolean.TRUE.equals(online) ? R.color.link_blue : R.color.text_secondary));

                        if (image != null && !image.isEmpty()) {
                            Glide.with(ChatInfoActivity.this).load(image).into(binding.infoAvatar);
                            // Нажатие на фото открывает его на весь экран
                            binding.infoAvatar.setOnClickListener(v -> openImage(image));
                        } else {
                            binding.infoAvatar.setImageResource(R.drawable.baseline_person_24);
                            binding.infoAvatar.setOnClickListener(null);
                        }

                        bindInfoCard(snapshot);
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) { }
                });

        loadSharedMedia();
        loadTasksWithUser();
        loadCommonGroups();
    }

    // ---- блокировка ----

    private boolean iBlocked = false;

    private void setupBlock() {
        if (userId.equals(myUid)) return;   // себя заблокировать нельзя
        binding.blockSection.setVisibility(View.VISIBLE);

        listen(FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Blocked").child(myUid).child(userId), new SimpleListener(snapshot -> {
            iBlocked = snapshot.exists();
            binding.actionBlock.setText(iBlocked ? "Разблокировать" : "Заблокировать");
        }));

        binding.actionBlock.setOnClickListener(v -> {
            if (iBlocked) {
                BlockUtil.setBlocked(userId, false, ok -> {
                    if (!ok) toast("Не удалось разблокировать");
                });
                return;
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Заблокировать " + userName + "?")
                    .setMessage("Вы не сможете писать друг другу. Переписка останется на месте, "
                            + "а разблокировать можно в любой момент.")
                    .setPositiveButton("Заблокировать", (d, w) -> BlockUtil.setBlocked(userId, true, ok -> {
                        if (!ok) toast("Не удалось заблокировать");
                    }))
                    .setNegativeButton("Отмена", null)
                    .show();
        });
    }

    // «Написать» и «Задача». Из чата с этим человеком просто возвращаемся в него,
    // из списка участников группы сначала создаём личный чат и открываем его.
    private void openChat(boolean createTask) {
        if (fromChat) {
            if (createTask) {
                Intent result = new Intent();
                result.putExtra(RESULT_CREATE_TASK, true);
                setResult(RESULT_OK, result);
            }
            finish();
            return;
        }
        ChatUtil.createChat(new User(userId, userImage, userName), () -> {
            if (isDestroyed()) return;
            Intent intent = new Intent(this, ChatActivity.class);
            intent.putExtra("chatId", dmChatId);
            intent.putExtra("chatName", userName);
            intent.putExtra("userId", userId);
            if (createTask) intent.putExtra("createTask", true);
            startActivity(intent);
        });
    }

    private void openImage(String url) {
        Intent intent = new Intent(this, MediaViewerActivity.class);
        intent.putExtra(MediaViewerActivity.EXTRA_URL, url);
        intent.putExtra(MediaViewerActivity.EXTRA_TYPE, Message.TYPE_IMAGE);
        startActivity(intent);
    }

    // ---- карточка «Информация»: почта, язык, местное время ----

    private void bindInfoCard(DataSnapshot user) {
        String email = user.child("email").getValue(String.class);
        boolean hasEmail = email != null && !email.isEmpty();
        binding.infoEmailRow.setVisibility(hasEmail ? View.VISIBLE : View.GONE);
        if (hasEmail) {
            binding.infoEmailTv.setText(email);
            binding.infoEmailLabel.setText("Почта · нажмите, чтобы скопировать");
            binding.infoEmailRow.setOnClickListener(v -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("Почта", email));
                toast("Почта скопирована");
            });
        }

        String lang = user.child("language").getValue(String.class);
        boolean hasLang = lang != null && !lang.isEmpty();
        binding.infoLangRow.setVisibility(hasLang ? View.VISIBLE : View.GONE);
        if (hasLang) {
            binding.infoLangTv.setText(languageName(lang));
            binding.infoLangLabel.setText("Читает сообщения на этом языке");
        }

        boolean hasTime = bindLocalTime(user.child("timezone").getValue(String.class));

        binding.infoCard.setVisibility(hasEmail || hasLang || hasTime ? View.VISIBLE : View.GONE);
    }

    // "Сейчас у него 21:07 · Almaty · UTC+5 · на 3 ч позже вас". false: часового пояса нет
    private boolean bindLocalTime(String tzId) {
        boolean known = tzId != null && !tzId.isEmpty() && Arrays.asList(TimeZone.getAvailableIDs()).contains(tzId);
        binding.infoTimeRow.setVisibility(known ? View.VISIBLE : View.GONE);
        if (!known) return false;

        TimeZone their = TimeZone.getTimeZone(tzId);
        TimeZone mine = TimeZone.getDefault();
        long now = ServerClock.now();

        SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.getDefault());
        clock.setTimeZone(their);
        String time = clock.format(new Date(now));

        // Другой день у собеседника: у него уже «завтра» или ещё «вчера»
        Calendar theirCal = Calendar.getInstance(their);
        theirCal.setTimeInMillis(now);
        Calendar myCal = Calendar.getInstance(mine);
        myCal.setTimeInMillis(now);
        int dayDiff = (theirCal.get(Calendar.YEAR) * 366 + theirCal.get(Calendar.DAY_OF_YEAR))
                - (myCal.get(Calendar.YEAR) * 366 + myCal.get(Calendar.DAY_OF_YEAR));
        if (dayDiff > 0) time += " · завтра";
        else if (dayDiff < 0) time += " · вчера";
        binding.infoTimeTv.setText(time);

        int theirOffset = their.getOffset(now) / 60000;
        int diffMin = theirOffset - mine.getOffset(now) / 60000;
        String relative;
        if (diffMin == 0) {
            relative = "то же время, что у вас";
        } else {
            int abs = Math.abs(diffMin);
            String span = abs % 60 == 0 ? (abs / 60) + " ч"
                    : abs < 60 ? abs + " мин" : (abs / 60) + " ч " + (abs % 60) + " мин";
            relative = "на " + span + (diffMin > 0 ? " позже вас" : " раньше вас");
        }
        String place = tzId.contains("/") ? tzId.substring(tzId.lastIndexOf('/') + 1).replace('_', ' ') : tzId;
        int absOffset = Math.abs(theirOffset);
        String utc = "UTC" + (theirOffset < 0 ? "-" : "+") + (absOffset / 60)
                + (absOffset % 60 != 0 ? String.format(Locale.getDefault(), ":%02d", absOffset % 60) : "");
        binding.infoTimeLabel.setText("Местное время · " + place + " · " + utc + " · " + relative);
        return true;
    }

    // "en" -> "Английский" (на языке телефона, с большой буквы)
    private String languageName(String tag) {
        String name = Locale.forLanguageTag(tag).getDisplayLanguage(Locale.getDefault());
        if (name.isEmpty()) return tag;
        return name.substring(0, 1).toUpperCase(Locale.getDefault()) + name.substring(1);
    }

    // ---- общие медиа и файлы из личной переписки ----

    private void loadSharedMedia() {
        DatabaseReference chat = FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Chats").child(dmChatId);
        // Сообщения, удалённые «у меня», в медиа не показываем
        chat.child("hidden").child(myUid).get().addOnCompleteListener(hiddenTask -> {
            Set<String> hidden = new HashSet<>();
            if (hiddenTask.isSuccessful()) {
                for (DataSnapshot h : hiddenTask.getResult().getChildren()) {
                    if (h.getKey() != null) hidden.add(h.getKey());
                }
            }
            chat.child("messages").get().addOnCompleteListener(task -> {
                if (isDestroyed()) return;
                if (!task.isSuccessful()) {
                    binding.infoMediaCountsTv.setText("Не удалось загрузить");
                    return;
                }
                int photos = 0, videos = 0, files = 0, voices = 0;
                List<String> images = new ArrayList<>();
                for (DataSnapshot m : task.getResult().getChildren()) {
                    if (m.getKey() != null && hidden.contains(m.getKey())) continue;
                    String type = m.child("type").getValue(String.class);
                    if (type == null) continue;   // обычный текст
                    switch (type) {
                        case Message.TYPE_IMAGE:
                            photos++;
                            String url = m.child("mediaUrl").getValue(String.class);
                            if (url != null && !url.isEmpty()) images.add(url);
                            break;
                        case Message.TYPE_VIDEO:
                            videos++;
                            break;
                        case Message.TYPE_FILE:
                            files++;
                            break;
                        case Message.TYPE_VOICE:
                            voices++;
                            break;
                        default:
                            break;
                    }
                }
                showMedia(photos, videos, files, voices, images);
            });
        });
    }

    private void showMedia(int photos, int videos, int files, int voices, List<String> images) {
        List<String> parts = new ArrayList<>();
        if (photos > 0) parts.add("Фото: " + photos);
        if (videos > 0) parts.add("Видео: " + videos);
        if (files > 0) parts.add("Файлы: " + files);
        if (voices > 0) parts.add("Голосовые: " + voices);

        if (parts.isEmpty()) {
            binding.infoMediaCountsTv.setText("Вы пока не обменивались вложениями");
            binding.infoMediaCountsTv.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            return;
        }
        binding.infoMediaCountsTv.setText(android.text.TextUtils.join("  ·  ", parts));

        // Последние фото лентой: сначала самые свежие
        if (!images.isEmpty()) {
            binding.infoMediaScroll.setVisibility(View.VISIBLE);
            binding.infoMediaStrip.removeAllViews();
            int size = dp(84);
            for (int i = images.size() - 1, shown = 0; i >= 0 && shown < 12; i--, shown++) {
                String url = images.get(i);
                ImageView thumb = new ImageView(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
                lp.setMarginEnd(dp(8));
                thumb.setLayoutParams(lp);
                thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Glide.with(this).load(url)
                        .transform(new CenterCrop(), new RoundedCorners(dp(12)))
                        .into(thumb);
                thumb.setOnClickListener(v -> openImage(url));
                binding.infoMediaStrip.addView(thumb);
            }
        }
    }

    // ---- общие задачи ----

    private static class TaskRow {
        String text;
        long due;
        boolean toMe;   // true: поручено мне, false: поручил я
    }

    // Невыполненные задачи, связанные с этим человеком: и мне от него, и ему от меня
    private void loadTasksWithUser() {
        DatabaseReference root = FirebaseDatabase.getInstance(DB_URL).getReference();
        List<TaskRow> rows = new ArrayList<>();
        root.child("Tasks").child(myUid).get().addOnCompleteListener(t1 -> {
            if (t1.isSuccessful()) collectTasks(t1.getResult(), rows, true);
            root.child("Assigned").child(myUid).get().addOnCompleteListener(t2 -> {
                if (isDestroyed()) return;
                if (t2.isSuccessful()) collectTasks(t2.getResult(), rows, false);
                showTasks(rows);
            });
        });
    }

    private void collectTasks(DataSnapshot snapshot, List<TaskRow> out, boolean toMe) {
        for (DataSnapshot child : snapshot.getChildren()) {
            String partner = child.child("chatUserId").getValue(String.class);
            Boolean done = child.child("done").getValue(Boolean.class);
            String text = child.child("text").getValue(String.class);
            if (!userId.equals(partner) || Boolean.TRUE.equals(done) || text == null) continue;
            TaskRow row = new TaskRow();
            row.text = text;
            Long due = child.child("dueTime").getValue(Long.class);
            row.due = due != null ? due : 0;
            row.toMe = toMe;
            out.add(row);
        }
    }

    private void showTasks(List<TaskRow> rows) {
        binding.infoTasksList.removeAllViews();
        if (rows.isEmpty()) {
            binding.infoTasksEmptyTv.setText("Общих задач нет. Поставьте первую кнопкой «Задача».");
            binding.infoTasksEmptyTv.setVisibility(View.VISIBLE);
            return;
        }
        binding.infoTasksEmptyTv.setVisibility(View.GONE);

        // Ближайшие сроки сверху, задачи без срока в конце
        Collections.sort(rows, (a, b) -> Long.compare(a.due == 0 ? Long.MAX_VALUE : a.due,
                b.due == 0 ? Long.MAX_VALUE : b.due));

        SimpleDateFormat format = new SimpleDateFormat("dd.MM HH:mm", Locale.getDefault());
        long now = ServerClock.now();
        int shown = Math.min(rows.size(), 4);
        for (int i = 0; i < shown; i++) {
            TaskRow row = rows.get(i);
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setPadding(dp(16), dp(12), dp(16), dp(12));

            TextView title = new TextView(this);
            title.setText(row.text);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            title.setTextSize(15);
            item.addView(title);

            boolean overdue = row.due > 0 && row.due < now;
            String sub = row.toMe ? "Поручено вам" : "Вы поручили";
            if (row.due > 0) sub += overdue ? " · просрочено (" + format.format(new Date(row.due)) + ")"
                    : " · до " + format.format(new Date(row.due));
            TextView subtitle = new TextView(this);
            subtitle.setText(sub);
            subtitle.setTextSize(13);
            subtitle.setPadding(0, dp(2), 0, 0);
            subtitle.setTextColor(ContextCompat.getColor(this,
                    overdue ? R.color.danger : R.color.text_secondary));
            item.addView(subtitle);

            binding.infoTasksList.addView(item);
        }
        if (rows.size() > shown) {
            TextView more = new TextView(this);
            more.setText("и ещё " + (rows.size() - shown) + " на вкладке «Задачи»");
            more.setTextSize(13);
            more.setPadding(dp(16), 0, dp(16), dp(12));
            more.setTextColor(ContextCompat.getColor(this, R.color.text_secondary));
            binding.infoTasksList.addView(more);
        }
    }

    // ---- общие группы ----

    private void loadCommonGroups() {
        DatabaseReference root = FirebaseDatabase.getInstance(DB_URL).getReference();
        root.child("Users").child(myUid).child("chats").get().addOnCompleteListener(task -> {
            if (!task.isSuccessful() || task.getResult().getValue() == null) return;
            List<String> groupIds = new ArrayList<>();
            for (String id : task.getResult().getValue().toString().split(",")) {
                if (ChatUtil.isGroupId(id)) groupIds.add(id);
            }
            if (groupIds.isEmpty()) return;

            // Для каждой моей группы проверяем, есть ли в ней этот человек
            List<String[]> common = Collections.synchronizedList(new ArrayList<>());   // {chatId, название, число участников}
            AtomicInteger left = new AtomicInteger(groupIds.size());
            for (String id : groupIds) {
                root.child("Chats").child(id).child("members").get().addOnCompleteListener(mt -> {
                    if (mt.isSuccessful() && mt.getResult().hasChild(userId)) {
                        long count = mt.getResult().getChildrenCount();
                        root.child("Chats").child(id).child("name").get().addOnCompleteListener(nt -> {
                            String name = nt.isSuccessful() ? nt.getResult().getValue(String.class) : null;
                            common.add(new String[]{id, name != null ? name : "Группа", String.valueOf(count)});
                            if (left.decrementAndGet() == 0) showGroups(common);
                        });
                    } else if (left.decrementAndGet() == 0) {
                        showGroups(common);
                    }
                });
            }
        });
    }

    private void showGroups(List<String[]> groups) {
        if (isDestroyed() || groups.isEmpty()) return;
        binding.infoGroupsCard.setVisibility(View.VISIBLE);
        binding.infoGroupsList.removeAllViews();

        for (String[] g : groups) {
            TextView row = new TextView(this);
            row.setText(g[1] + "\n" + GroupUtil.participantsText(Integer.parseInt(g[2])));
            row.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            row.setTextSize(15);
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_group, 0, 0, 0);
            row.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.text_secondary)));
            row.setCompoundDrawablePadding(dp(16));
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(12), dp(16), dp(12));
            android.util.TypedValue ripple = new android.util.TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
            row.setBackgroundResource(ripple.resourceId);
            row.setOnClickListener(v -> {
                Intent intent = new Intent(this, ChatActivity.class);
                intent.putExtra("chatId", g[0]);
                intent.putExtra("chatName", g[1]);
                startActivity(intent);
            });
            binding.infoGroupsList.addView(row);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ---------------------------------------------------------------------------------------
    // Группа
    // ---------------------------------------------------------------------------------------

    private void setupGroup() {
        binding.infoTitleTv.setText("Информация о группе");
        binding.infoAvatar.setImageResource(R.drawable.ic_group);
        binding.groupSection.setVisibility(View.VISIBLE);

        memberAdapter = new GroupMemberAdapter(this::onMemberClicked);
        binding.infoMembersRv.setLayoutManager(new LinearLayoutManager(this));
        binding.infoMembersRv.setAdapter(memberAdapter);

        binding.infoRenameRow.setOnClickListener(v -> showRenameDialog());
        binding.infoAddRow.setOnClickListener(v -> openAddMembers());
        binding.infoLeaveRow.setOnClickListener(v -> confirmLeave());
        binding.infoLinkCreateTv.setOnClickListener(v -> createInvite());
        binding.infoLinkShareTv.setOnClickListener(v -> shareInvite());
        binding.infoLinkCopyTv.setOnClickListener(v -> copyInvite());
        binding.infoLinkResetTv.setOnClickListener(v -> confirmResetInvite());

        DatabaseReference chat = FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Chats").child(chatId);

        listen(chat.child("name"), new SimpleListener(snapshot -> {
            String name = snapshot.getValue(String.class);
            groupName = name != null ? name : "";
            renderGroup();
        }));
        listen(chat.child("creator"), new SimpleListener(snapshot -> {
            creator = snapshot.getValue(String.class);
            renderGroup();
        }));
        listen(chat.child("inviteCode"), new SimpleListener(snapshot -> {
            inviteCode = snapshot.getValue(String.class);
            renderGroup();
        }));
        listen(chat.child("admins"), new SimpleListener(snapshot -> {
            admins.clear();
            for (DataSnapshot a : snapshot.getChildren()) {
                if (a.getKey() != null) admins.add(a.getKey());
            }
            adminsNodeExists = snapshot.exists();
            renderGroup();
        }));
        listen(chat.child("members"), new SimpleListener(snapshot -> {
            members.clear();
            for (DataSnapshot m : snapshot.getChildren()) {
                if (m.getKey() != null) members.add(m.getKey());
            }
            // Меня удалили из группы, пока экран был открыт (если я вышел сам, об этом позаботится leave())
            if (membersLoaded && !leaving && !members.contains(myUid)) {
                goToChatList("Вы больше не участник этой группы");
                return;
            }
            membersLoaded = true;
            renderGroup();
        }));
    }

    // Админ ли этот человек. У старой группы, где узла admins нет, админ - создатель
    private boolean isAdmin(String uid) {
        if (admins.contains(uid)) return true;
        return !adminsNodeExists && uid != null && uid.equals(creator);
    }

    private boolean amAdmin() {
        return isAdmin(myUid);
    }

    private void renderGroup() {
        if (!isGroup || !membersLoaded) return;

        binding.infoNameTv.setText(groupName);
        binding.infoSubTv.setText(GroupUtil.participantsText(members.size()));
        binding.infoMembersTitleTv.setText(GroupUtil.participantsText(members.size()));

        boolean admin = amAdmin();
        binding.infoRenameRow.setVisibility(admin ? View.VISIBLE : View.GONE);
        binding.infoAddRow.setVisibility(admin ? View.VISIBLE : View.GONE);
        binding.infoLinkSection.setVisibility(admin ? View.VISIBLE : View.GONE);

        boolean hasLink = inviteCode != null && !inviteCode.isEmpty();
        binding.infoLinkTv.setText(hasLink ? GroupUtil.linkFor(inviteCode) : "Ссылка ещё не создана");
        binding.infoLinkCreateTv.setVisibility(hasLink ? View.GONE : View.VISIBLE);
        binding.infoLinkShareTv.setVisibility(hasLink ? View.VISIBLE : View.GONE);
        binding.infoLinkCopyTv.setVisibility(hasLink ? View.VISIBLE : View.GONE);
        binding.infoLinkResetTv.setVisibility(hasLink ? View.VISIBLE : View.GONE);

        // Старую группу (без узла admins) переводим на новую схему: создатель записывается админом явно
        if (!migrationDone && !adminsNodeExists && myUid.equals(creator)) {
            migrationDone = true;
            FirebaseDatabase.getInstance(DB_URL).getReference()
                    .child("Chats").child(chatId).child("admins").child(myUid).setValue(true);
        }

        // Порядок: владелец, админы, остальные
        List<String> ordered = new ArrayList<>();
        if (creator != null && members.contains(creator)) ordered.add(creator);
        for (String uid : members) {
            if (!ordered.contains(uid) && isAdmin(uid)) ordered.add(uid);
        }
        for (String uid : members) {
            if (!ordered.contains(uid)) ordered.add(uid);
        }
        Set<String> shownAdmins = new LinkedHashSet<>(admins);
        if (!adminsNodeExists && creator != null) shownAdmins.add(creator);
        memberAdapter.setMembers(ordered, shownAdmins, creator, myUid);
    }

    // ---- действия над участником ----

    private void onMemberClicked(String uid, String name) {
        if (uid.equals(myUid)) return;

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        labels.add("Открыть профиль");
        actions.add(() -> {
            Intent intent = new Intent(this, ChatInfoActivity.class);
            intent.putExtra(EXTRA_USER_ID, uid);
            intent.putExtra(EXTRA_NAME, name);
            startActivity(intent);
        });

        boolean iAmOwner = myUid.equals(creator);
        boolean targetIsOwner = uid.equals(creator);
        boolean targetIsAdmin = isAdmin(uid);

        if (amAdmin() && !targetIsOwner) {
            if (!targetIsAdmin) {
                labels.add("Сделать админом");
                actions.add(() -> changeAdmin(uid, true));
            } else if (iAmOwner) {   // права админа снимает только владелец
                labels.add("Снять права админа");
                actions.add(() -> changeAdmin(uid, false));
            }
            // Удалить можно обычного участника; админа - только владельцу
            if (!targetIsAdmin || iAmOwner) {
                labels.add("Удалить из группы");
                actions.add(() -> confirmRemove(uid, name));
            }
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(name)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .show();
    }

    private void changeAdmin(String uid, boolean makeAdmin) {
        GroupUtil.setAdmin(chatId, uid, makeAdmin, creator, ok -> {
            if (!ok) toast("Не удалось изменить права");
        });
    }

    private void confirmRemove(String uid, String name) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Удалить из группы?")
                .setMessage(name + " больше не сможет читать и писать в этой группе.")
                .setPositiveButton("Удалить", (d, w) -> GroupUtil.removeMember(chatId, uid, ok -> {
                    if (!ok) toast("Не удалось удалить участника");
                }))
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ---- название ----

    private void showRenameDialog() {
        EditText input = new EditText(this);
        input.setText(groupName);
        input.setSelection(input.getText().length());
        input.setSingleLine(true);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad / 2, pad, pad / 2);

        new MaterialAlertDialogBuilder(this)
                .setTitle("Название группы")
                .setView(input)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty() || name.equals(groupName)) return;
                    if (name.length() > 40) name = name.substring(0, 40);
                    GroupUtil.rename(chatId, name, ok -> {
                        if (!ok) toast("Не удалось переименовать");
                    });
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    // ---- добавление участников ----

    private void openAddMembers() {
        Intent intent = new Intent(this, CreateGroupActivity.class);
        intent.putExtra(CreateGroupActivity.EXTRA_ADD_TO_CHAT, chatId);
        intent.putStringArrayListExtra(CreateGroupActivity.EXTRA_EXCLUDE, new ArrayList<>(members));
        startActivity(intent);   // список участников обновится сам: экран слушает базу
    }

    // ---- ссылка-приглашение ----

    private void createInvite() {
        GroupUtil.createInvite(chatId, inviteCode, code -> {
            if (code == null) toast("Не удалось создать ссылку");
        });
    }

    private void confirmResetInvite() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Сбросить ссылку?")
                .setMessage("Старая ссылка перестанет работать, появится новая.")
                .setPositiveButton("Сбросить", (d, w) -> createInvite())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void shareInvite() {
        if (inviteCode == null) return;
        String text = "Вступай в группу «" + groupName + "» в AndroidMessenger:\n"
                + GroupUtil.linkFor(inviteCode)
                + "\nЕсли ссылка не открывается, нажми «Вступить по ссылке» на вкладке «Новый чат» "
                + "и вставь код: " + inviteCode;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, "Поделиться ссылкой"));
    }

    private void copyInvite() {
        if (inviteCode == null) return;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("Ссылка на группу", GroupUtil.linkFor(inviteCode)));
        toast("Ссылка скопирована");
    }

    // ---- выход ----

    private void confirmLeave() {
        boolean onlyAdmin = amAdmin() && admins.size() <= 1 && members.size() > 1;
        boolean last = members.size() <= 1;
        String message;
        if (last) {
            message = "Вы последний участник: группа будет удалена.";
        } else if (onlyAdmin) {
            message = "Вы единственный админ: права перейдут другому участнику.";
        } else {
            message = "Вы больше не будете получать сообщения из этой группы.";
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle("Выйти из группы «" + groupName + "»?")
                .setMessage(message)
                .setPositiveButton("Выйти", (d, w) -> leave())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void leave() {
        leaving = true;
        GroupUtil.leaveGroup(chatId, ok -> {
            if (isDestroyed()) return;
            if (ok) {
                goToChatList("Вы вышли из группы");
            } else {
                leaving = false;
                toast("Не удалось выйти из группы");
            }
        });
    }

    // Возвращаемся к списку чатов (закрыв чат и этот экран) и просим список обновиться
    private void goToChatList(String message) {
        toast(message);
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        main.putExtra("open_chats", true);
        startActivity(main);
        finish();
    }

    // ---------------------------------------------------------------------------------------

    private void listen(DatabaseReference ref, ValueEventListener listener) {
        ref.addValueEventListener(listener);
        refs.add(ref);
        listeners.add(listener);
    }

    private void toast(String text) {
        if (!isDestroyed()) Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    // Слушатель без onCancelled, чтобы не повторять заготовку
    private static class SimpleListener implements ValueEventListener {
        interface Handler {
            void handle(DataSnapshot snapshot);
        }

        private final Handler handler;

        SimpleListener(Handler handler) {
            this.handler = handler;
        }

        @Override
        public void onDataChange(@NonNull DataSnapshot snapshot) {
            handler.handle(snapshot);
        }

        @Override
        public void onCancelled(@NonNull DatabaseError error) { }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        for (int i = 0; i < refs.size(); i++) {
            refs.get(i).removeEventListener(listeners.get(i));
        }
    }
}
