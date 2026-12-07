package com.example.androidmessenger.bottomnav.chats;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.androidmessenger.chats.Chat;
import com.example.androidmessenger.chats.ChatsAdapter;
import com.example.androidmessenger.databinding.FragmentChatsBinding;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;

public class ChatsFragment extends Fragment {
    private FragmentChatsBinding binding;
    private ChatsAdapter chatsAdapter;   // нужен, чтобы снять подписки строк при закрытии экрана

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentChatsBinding.inflate(inflater, container , false);

        loadChats();
        return binding.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        // Экран списка закрыт - строки больше не должны слушать Firebase
        if (chatsAdapter != null) {
            chatsAdapter.release();
            chatsAdapter = null;
        }
    }
// Этот метод загружает чаты пользователя из базы данных и создает адаптер для RecyclerView
private void loadChats(){
    ArrayList<Chat> chats = new ArrayList<>();
    String uid = Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid();
    FirebaseDatabase.getInstance("https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app").getReference().addListenerForSingleValueEvent(new ValueEventListener() {
        @Override
        public void onDataChange(@NonNull DataSnapshot snapshot) {
            if (!isAdded()) return;   // вкладку уже закрыли - обновлять нечего
            DataSnapshot chatsField = snapshot.child("Users").child(uid).child("chats");

            if (chatsField.exists() && chatsField.getValue() != null && !chatsField.getValue().toString().isEmpty()) {
                String chatStr = chatsField.getValue().toString();
                String[] chatIds = chatStr.split(",");

                for (String chatId : chatIds){
                    DataSnapshot chatSnapshot = snapshot.child("Chats").child(chatId);
                    if (!chatSnapshot.exists()) continue;

                    // Групповой чат: название и участники лежат прямо в узле чата
                    if ("group".equals(chatSnapshot.child("type").getValue(String.class))) {
                        String groupName = chatSnapshot.child("name").getValue(String.class);
                        java.util.List<String> members = new ArrayList<>();
                        for (DataSnapshot member : chatSnapshot.child("members").getChildren()) {
                            if (member.getKey() != null) members.add(member.getKey());
                        }
                        chats.add(new Chat(chatId, groupName != null ? groupName : "Группа", members));
                        continue;
                    }

                    // в узле чата теперь есть и другие данные (messages, unread, typing), поэтому
                    // участников читаем аккуратно и пропускаем "неполные" чаты вместо вылета
                    String userId1 = chatSnapshot.child("user1").getValue(String.class);
                    String userId2 = chatSnapshot.child("user2").getValue(String.class);
                    if (userId1 == null || userId2 == null) continue;

                    String chatUserId = (uid.equals(userId1)) ? userId2 : userId1;
                    String chatName = snapshot.child("Users").child(chatUserId).child("username").getValue(String.class);
                    if (chatName == null) chatName = "";

                    chats.add(new Chat(chatId, chatName, userId1, userId2));
                }
            }
            // Самые свежие переписки сверху . Сортировка стабильная: чаты без сообщений (время 0) идут в конце
            Collections.sort(chats, (o1, o2) -> Long.compare(o2.getLastMessageTime(), o1.getLastMessageTime()));

            binding.chatsRv.setLayoutManager(new LinearLayoutManager(getContext()));
            // Тонкая линия между чатами, начинается от текста (после аватарки)
            androidx.recyclerview.widget.DividerItemDecoration divider =
                    new androidx.recyclerview.widget.DividerItemDecoration(
                            requireContext(), androidx.recyclerview.widget.DividerItemDecoration.VERTICAL);
            divider.setDrawable(androidx.core.content.ContextCompat.getDrawable(
                    requireContext(), com.example.androidmessenger.R.drawable.divider_inset));
            binding.chatsRv.addItemDecoration(divider);
            chatsAdapter = new ChatsAdapter(chats);
            binding.chatsRv.setAdapter(chatsAdapter);
            binding.chatsEmptyTv.setVisibility(chats.isEmpty() ? View.VISIBLE : View.GONE);
        }

        @Override
        public void onCancelled(@NonNull DatabaseError error) {
            if(isAdded()){
            Toast.makeText(getContext(), "Failed to load chats", Toast.LENGTH_SHORT).show();}
        }
    });
}
}
