package com.example.androidmessenger.users;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.androidmessenger.R;
import com.example.androidmessenger.utils.ChatUtil;

import java.util.ArrayList;

public class UserAdapter extends RecyclerView.Adapter<UserViewHolder> {


    private final ArrayList<User> users = new ArrayList<>();      // то, что сейчас на экране
    private final ArrayList<User> allUsers = new ArrayList<>();   // все пользователи

    public UserAdapter(ArrayList<User> users){
        this.allUsers.addAll(users);
        this.users.addAll(users);
    }

    // Поиск по имени: оставляем тех, в чьём имени есть введённый текст
    // Возвращает число найденных, чтобы экран мог показать «Никого не найдено»
    public int filter(String query){
        String q = query == null ? "" : query.trim().toLowerCase(java.util.Locale.getDefault());
        users.clear();
        for (User u : allUsers) {
            if (q.isEmpty() || (u.username != null
                    && u.username.toLowerCase(java.util.Locale.getDefault()).contains(q))) {
                users.add(u);
            }
        }
        notifyDataSetChanged();
        return users.size();
    }



    @NonNull
    @Override
    public UserViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.person_item_rv, parent, false);
        return new UserViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull UserViewHolder holder, int position) {
        User user = users.get(position);


        holder.username_tv.setText(user.username);
        if (user.profileImage != null && !user.profileImage.isEmpty()) {
            Glide.with(holder.itemView.getContext()).load(user.profileImage).into(holder.profileImage_iv);
        } else {
            // строки RecyclerView переиспользуются: без этого останется чужая аватарка
            holder.profileImage_iv.setImageResource(R.drawable.baseline_person_24);
        }
        holder.itemView.setOnClickListener(v -> {
            ChatUtil.createChat(user, () -> {
                // Чат создаётся не мгновенно: к моменту ответа экран могли закрыть
                Activity activity = findActivity(v.getContext());
                if (activity == null || activity.isDestroyed()) return;

                com.google.android.material.bottomnavigation.BottomNavigationView bottomNavigationView = activity.findViewById(R.id.bottom_nav);
                if(bottomNavigationView != null){
                    bottomNavigationView.setSelectedItemId(R.id.chats);

                }
            });


        });
    }

    // Контекст view не всегда сам является Activity (бывает обёрткой над ней) - достаём Activity аккуратно
    private static Activity findActivity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    @Override
    public int getItemCount() {
        return users.size();
    }


}