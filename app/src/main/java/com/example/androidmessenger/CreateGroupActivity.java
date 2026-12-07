package com.example.androidmessenger;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.androidmessenger.databinding.ActivityCreateGroupBinding;
import com.example.androidmessenger.users.SelectUserAdapter;
import com.example.androidmessenger.users.User;
import com.example.androidmessenger.utils.ChatUtil;
import com.example.androidmessenger.utils.GroupUtil;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.FirebaseDatabase;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Создание группы: название и выбор участников. Результат (id группы и её название)
 * возвращается в MainActivity, которая открывает новый чат.
 */
public class CreateGroupActivity extends AppCompatActivity {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";
    // Тот же экран работает и как "добавить людей в уже созданную группу"
    public static final String EXTRA_ADD_TO_CHAT = "addToChat";     // id группы
    public static final String EXTRA_EXCLUDE = "exclude";           // кого не показывать: они уже в группе

    private int minSelected = 2;   // при создании группы, кроме меня: иначе это обычный личный чат
    private String addToChatId;    // не null - режим добавления
    private final Set<String> exclude = new LinkedHashSet<>();

    private ActivityCreateGroupBinding binding;
    private SelectUserAdapter adapter;
    private final Set<String> selected = new LinkedHashSet<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        binding = ActivityCreateGroupBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            return insets;
        });

        addToChatId = getIntent().getStringExtra(EXTRA_ADD_TO_CHAT);
        List<String> excluded = getIntent().getStringArrayListExtra(EXTRA_EXCLUDE);
        if (excluded != null) exclude.addAll(excluded);
        if (addToChatId != null) {
            minSelected = 1;
            binding.groupTitleTv.setText("Добавить участников");
            binding.groupNameEt.setVisibility(View.GONE);
            binding.createGroupBtn.setText("Добавить");
        }

        binding.groupBackBtn.setOnClickListener(v -> finish());
        binding.createGroupBtn.setOnClickListener(v -> createGroup());
        renderSelectedCount(0);
        loadUsers();
    }

    private void loadUsers() {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) {
            finish();
            return;
        }
        FirebaseDatabase.getInstance(DB_URL).getReference().child("Users").get()
                .addOnSuccessListener(snapshot -> {
                    if (isDestroyed()) return;
                    List<User> users = new ArrayList<>();
                    for (DataSnapshot userSnapshot : snapshot.getChildren()) {
                        String uid = userSnapshot.getKey();
                        if (uid == null || uid.equals(me.getUid()) || exclude.contains(uid)) continue;
                        String username = userSnapshot.child("username").getValue(String.class);
                        String profileImage = userSnapshot.child("profileImage").getValue(String.class);
                        if (username == null) continue;   // "неполные" записи пропускаем
                        users.add(new User(uid, profileImage != null ? profileImage : "", username));
                    }
                    showUsers(users);
                })
                .addOnFailureListener(e -> {
                    if (isDestroyed()) return;
                    Toast.makeText(this, "Не удалось загрузить пользователей", Toast.LENGTH_SHORT).show();
                });
    }

    private void showUsers(List<User> users) {
        adapter = new SelectUserAdapter(users, selected, this::renderSelectedCount);
        binding.groupUsersRv.setLayoutManager(new LinearLayoutManager(this));
        DividerItemDecoration divider = new DividerItemDecoration(this, DividerItemDecoration.VERTICAL);
        divider.setDrawable(ContextCompat.getDrawable(this, R.drawable.divider_inset));
        binding.groupUsersRv.addItemDecoration(divider);
        binding.groupUsersRv.setAdapter(adapter);
        binding.groupUsersEmptyTv.setVisibility(users.isEmpty() ? View.VISIBLE : View.GONE);

        binding.groupSearchEt.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                int found = adapter.filter(s.toString());
                binding.groupUsersEmptyTv.setVisibility(found == 0 ? View.VISIBLE : View.GONE);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void renderSelectedCount(int count) {
        binding.selectedCountTv.setText(count == 0
                ? (minSelected > 1 ? "Выберите участников (минимум " + minSelected + ")" : "Выберите участников")
                : "Выбрано: " + count);
    }

    private void createGroup() {
        // Режим добавления: людей просто дописывают в существующую группу
        if (addToChatId != null) {
            if (selected.size() < minSelected) {
                Toast.makeText(this, "Выберите хотя бы одного человека", Toast.LENGTH_SHORT).show();
                return;
            }
            binding.createGroupBtn.setEnabled(false);
            GroupUtil.addMembers(addToChatId, new ArrayList<>(selected), ok -> {
                if (isDestroyed()) return;
                if (ok) {
                    Toast.makeText(this, "Участники добавлены", Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    binding.createGroupBtn.setEnabled(true);
                    Toast.makeText(this, "Не удалось добавить участников", Toast.LENGTH_SHORT).show();
                }
            });
            return;
        }

        String name = binding.groupNameEt.getText().toString().trim();
        if (name.isEmpty()) {
            Toast.makeText(this, "Введите название группы", Toast.LENGTH_SHORT).show();
            return;
        }
        if (selected.size() < minSelected) {
            Toast.makeText(this, "Выберите минимум " + minSelected + " участников",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return;

        List<String> members = new ArrayList<>(selected);
        members.add(me.getUid());

        binding.createGroupBtn.setEnabled(false);
        ChatUtil.createGroup(name, members, chatId -> {
            if (isDestroyed()) return;
            if (chatId == null) {
                binding.createGroupBtn.setEnabled(true);
                Toast.makeText(this, "Не удалось создать группу", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent result = new Intent();
            result.putExtra("chatId", chatId);
            result.putExtra("chatName", name);
            setResult(RESULT_OK, result);
            finish();
        });
    }
}
