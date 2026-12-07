package com.example.androidmessenger.bottomnav.new_chat;

import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.androidmessenger.databinding.FragmentNewChatBinding;
import com.example.androidmessenger.users.User;
import com.example.androidmessenger.users.UserAdapter;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;

public class NewChatFragment  extends Fragment {
    private FragmentNewChatBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentNewChatBinding.inflate(inflater, container, false);
        binding.createGroupRow.setOnClickListener(v -> {
            if (getActivity() instanceof com.example.androidmessenger.MainActivity) {
                ((com.example.androidmessenger.MainActivity) getActivity()).openCreateGroup();
            }
        });
        binding.joinGroupRow.setOnClickListener(v -> showJoinDialog());
        loadUsers();
        return binding.getRoot();

    }

    //метод для загрузки пользователей
    private void loadUsers(){
        ArrayList<User> users = new ArrayList<User>();
        FirebaseDatabase.getInstance("https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app").getReference().child("Users").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                // Ответ мог прийти, когда вкладку уже закрыли: тогда getContext() == null и приложение падает
                if (!isAdded()) return;

                FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
                if (me == null) return;

                for(DataSnapshot userSnapshot : snapshot.getChildren()){
                    String uid = userSnapshot.getKey();
                    if (uid == null || uid.equals(me.getUid())) {
                        continue;
                    }
                    // getValue(String.class) возвращает null, если поля нет, а .toString() на null роняет приложение
                    String username = userSnapshot.child("username").getValue(String.class);
                    String profileImage = userSnapshot.child("profileImage").getValue(String.class);

                    // "Неполные" записи (например, в них есть только online/lastSeen) пропускаем
                    if (username == null) continue;
                    if (profileImage == null) profileImage = "";

                    users.add(new User(uid, profileImage, username));
                }

                binding.usersRv.setLayoutManager(new LinearLayoutManager(getContext()));
                DividerItemDecoration divider = new DividerItemDecoration(getContext(), DividerItemDecoration.VERTICAL);
                divider.setDrawable(androidx.core.content.ContextCompat.getDrawable(
                        requireContext(), com.example.androidmessenger.R.drawable.divider_inset));
                binding.usersRv.addItemDecoration(divider);
                UserAdapter adapter = new UserAdapter(users);
                binding.usersRv.setAdapter(adapter);
                binding.usersEmptyTv.setVisibility(users.isEmpty() ? View.VISIBLE : View.GONE);

                // Поиск по имени: список фильтруется по мере ввода
                binding.searchEt.addTextChangedListener(new android.text.TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {
                        int found = adapter.filter(s.toString());
                        binding.usersEmptyTv.setVisibility(found == 0 ? View.VISIBLE : View.GONE);
                    }

                    @Override
                    public void afterTextChanged(android.text.Editable s) { }
                });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.e("NewChat", "Firebase Error:" + error.getMessage() );
            }
        });

    }

    // Вступить в группу: человек вставляет ссылку-приглашение (или только её код)
    private void showJoinDialog() {
        android.widget.EditText input = new android.widget.EditText(requireContext());
        input.setHint("Ссылка или код приглашения");
        input.setSingleLine(true);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad / 2, pad, pad / 2);

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("Вступить по ссылке")
                .setView(input)
                .setPositiveButton("Вступить", (d, w) -> {
                    android.content.Intent intent = new android.content.Intent(requireContext(),
                            com.example.androidmessenger.JoinGroupActivity.class);
                    intent.putExtra(com.example.androidmessenger.JoinGroupActivity.EXTRA_CODE,
                            input.getText().toString());
                    startActivity(intent);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}