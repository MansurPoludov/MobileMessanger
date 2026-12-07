package com.example.androidmessenger;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.example.androidmessenger.databinding.ActivityChatInfoBinding;
import com.example.androidmessenger.message.Message;
import com.example.androidmessenger.users.GroupMemberAdapter;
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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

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

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    private ActivityChatInfoBinding binding;
    private String chatId;
    private String userId;
    private String myUid;
    private boolean isGroup;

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
        binding.infoTitleTv.setText("Профиль");
        String name = getIntent().getStringExtra(EXTRA_NAME);
        if (name != null) binding.infoNameTv.setText(name);

        listen(FirebaseDatabase.getInstance(DB_URL).getReference().child("Users").child(userId),
                new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        String username = snapshot.child("username").getValue(String.class);
                        String image = snapshot.child("profileImage").getValue(String.class);
                        Boolean online = snapshot.child("online").getValue(Boolean.class);
                        Long lastSeen = snapshot.child("lastSeen").getValue(Long.class);

                        if (username != null) binding.infoNameTv.setText(username);
                        binding.infoSubTv.setText(PresenceText.status(online, lastSeen));

                        if (image != null && !image.isEmpty()) {
                            Glide.with(ChatInfoActivity.this).load(image).into(binding.infoAvatar);
                            // Нажатие на фото открывает его на весь экран
                            binding.infoAvatar.setOnClickListener(v -> {
                                Intent intent = new Intent(ChatInfoActivity.this, MediaViewerActivity.class);
                                intent.putExtra(MediaViewerActivity.EXTRA_URL, image);
                                intent.putExtra(MediaViewerActivity.EXTRA_TYPE, Message.TYPE_IMAGE);
                                startActivity(intent);
                            });
                        } else {
                            binding.infoAvatar.setImageResource(R.drawable.baseline_person_24);
                            binding.infoAvatar.setOnClickListener(null);
                        }
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) { }
                });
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
