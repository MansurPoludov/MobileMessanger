package com.example.androidmessenger.users;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.androidmessenger.R;
import com.google.firebase.database.FirebaseDatabase;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.hdodenhof.circleimageview.CircleImageView;

/**
 * Участники группы на экране информации: аватар, имя и отметка "владелец" / "админ".
 * Имя и фото каждого участника подгружаются один раз и запоминаются.
 */
public class GroupMemberAdapter extends RecyclerView.Adapter<GroupMemberAdapter.Holder> {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    public interface OnMemberClick {
        void onClick(String uid, String name);
    }

    private static class Profile {
        String name = "…";
        String image = "";
    }

    private final List<String> uids = new ArrayList<>();
    private final Map<String, Profile> profiles = new HashMap<>();
    private final Set<String> loading = new HashSet<>();
    private Set<String> admins = new HashSet<>();
    private String creator;
    private String myUid;
    private final OnMemberClick listener;

    public GroupMemberAdapter(OnMemberClick listener) {
        this.listener = listener;
    }

    // uids уже расставлены в нужном порядке (владелец, админы, остальные)
    public void setMembers(List<String> orderedUids, Set<String> admins, String creator, String myUid) {
        this.uids.clear();
        this.uids.addAll(orderedUids);
        this.admins = admins;
        this.creator = creator;
        this.myUid = myUid;
        notifyDataSetChanged();
    }

    public String nameOf(String uid) {
        Profile p = profiles.get(uid);
        return p != null ? p.name : "…";
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.member_item_rv, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        String uid = uids.get(position);
        Profile profile = profiles.get(uid);
        if (profile == null) {
            load(uid);
            profile = new Profile();
        }

        holder.name.setText(uid.equals(myUid) ? profile.name + " (вы)" : profile.name);
        if (profile.image != null && !profile.image.isEmpty()) {
            Glide.with(holder.itemView.getContext()).load(profile.image).into(holder.avatar);
        } else {
            holder.avatar.setImageResource(R.drawable.baseline_person_24);
        }

        if (uid.equals(creator)) {
            holder.role.setText("владелец");
            holder.role.setVisibility(View.VISIBLE);
        } else if (admins.contains(uid)) {
            holder.role.setText("админ");
            holder.role.setVisibility(View.VISIBLE);
        } else {
            holder.role.setVisibility(View.GONE);
        }

        String shownName = profile.name;
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onClick(uid, shownName);
        });
    }

    private void load(String uid) {
        if (!loading.add(uid)) return;   // этот человек уже загружается
        FirebaseDatabase.getInstance(DB_URL).getReference().child("Users").child(uid).get()
                .addOnCompleteListener(task -> {
                    Profile p = new Profile();
                    if (task.isSuccessful()) {
                        String name = task.getResult().child("username").getValue(String.class);
                        String image = task.getResult().child("profileImage").getValue(String.class);
                        if (name != null) p.name = name;
                        if (image != null) p.image = image;
                    }
                    profiles.put(uid, p);
                    loading.remove(uid);
                    notifyDataSetChanged();
                });
    }

    @Override
    public int getItemCount() {
        return uids.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final CircleImageView avatar;
        final TextView name, role;

        Holder(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.member_avatar);
            name = itemView.findViewById(R.id.member_name_tv);
            role = itemView.findViewById(R.id.member_role_tv);
        }
    }
}
