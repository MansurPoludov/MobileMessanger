package com.example.androidmessenger.users;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.androidmessenger.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.hdodenhof.circleimageview.CircleImageView;

/**
 * Список людей с галочками - для выбора участников новой группы.
 * Выбранные uid лежат в общем наборе selected: он не теряется, когда список фильтруется поиском.
 */
public class SelectUserAdapter extends RecyclerView.Adapter<SelectUserAdapter.Holder> {

    public interface OnSelectionChanged {
        void onChanged(int selectedCount);
    }

    private final List<User> allUsers = new ArrayList<>();
    private final List<User> shown = new ArrayList<>();
    private final Set<String> selected;
    private final OnSelectionChanged listener;

    public SelectUserAdapter(List<User> users, Set<String> selected, OnSelectionChanged listener) {
        this.allUsers.addAll(users);
        this.shown.addAll(users);
        this.selected = selected;
        this.listener = listener;
    }

    // Возвращает число найденных, чтобы экран мог показать "Никого не найдено"
    public int filter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.getDefault());
        shown.clear();
        for (User u : allUsers) {
            if (q.isEmpty() || (u.username != null
                    && u.username.toLowerCase(Locale.getDefault()).contains(q))) {
                shown.add(u);
            }
        }
        notifyDataSetChanged();
        return shown.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.select_user_item_rv, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        User user = shown.get(position);
        holder.name.setText(user.username);
        if (user.profileImage != null && !user.profileImage.isEmpty()) {
            Glide.with(holder.itemView.getContext()).load(user.profileImage).into(holder.avatar);
        } else {
            holder.avatar.setImageResource(R.drawable.baseline_person_24);
        }
        holder.check.setChecked(selected.contains(user.uid));

        holder.itemView.setOnClickListener(v -> {
            if (!selected.remove(user.uid)) selected.add(user.uid);
            holder.check.setChecked(selected.contains(user.uid));
            if (listener != null) listener.onChanged(selected.size());
        });
    }

    @Override
    public int getItemCount() {
        return shown.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final CircleImageView avatar;
        final TextView name;
        final CheckBox check;

        Holder(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.profile_iv);
            name = itemView.findViewById(R.id.username_tv);
            check = itemView.findViewById(R.id.select_cb);
        }
    }
}
