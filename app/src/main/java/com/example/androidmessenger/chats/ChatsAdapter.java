package com.example.androidmessenger.chats;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.androidmessenger.ChatActivity;
import com.example.androidmessenger.R;
import com.example.androidmessenger.utils.ChatTime;
import com.example.androidmessenger.utils.UserNames;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

public class ChatsAdapter extends RecyclerView.Adapter<ChatViewHolder> {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    private final ArrayList<Chat> chats;
    private RecyclerView recyclerView;   // нужен, чтобы при подъёме чата наверх показать верх списка

    // Строки, у которых сейчас включены подписки (чтобы снять их все сразу в release())
    private final Set<ChatViewHolder> activeHolders = new HashSet<>();

    public ChatsAdapter(ArrayList<Chat> chats) {
        this.chats = chats;
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        this.recyclerView = recyclerView;
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        this.recyclerView = null;
    }

    @NonNull
    @Override
    public ChatViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.chat_item_rv, parent, false);
        return new ChatViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ChatViewHolder holder, int position) {
        Chat chat = chats.get(position);
        holder.chat = chat;
        holder.chat_name_tv.setText(chat.getChat_name());

        String otherUserId = getOtherUserId(chat);

        // Строки RecyclerView переиспользуются: сбрасываем всё, что осталось от прошлого чата
        holder.chat_iv.setImageResource(chat.isGroup() ? R.drawable.ic_group : R.drawable.baseline_person_24);
        holder.last_message_tv.setText("");
        holder.last_time_tv.setText("");
        holder.unread_badge_tv.setVisibility(View.GONE);
        holder.online_dot.setVisibility(View.GONE);
        holder.itemView.setTag(otherUserId);

        // Аватарка собеседника (достаточно загрузить один раз)
        if (otherUserId != null) {
            FirebaseDatabase.getInstance(DB_URL).getReference()
                    .child("Users").child(otherUserId).child("profileImage")
                    .get()
                    .addOnSuccessListener(snapshot -> {
                        String url = snapshot.getValue(String.class);
                        Context context = holder.itemView.getContext();
                        // пока шёл запрос, экран могли закрыть (выход, поворот): Glide на закрытом экране падает
                        if (isContextDestroyed(context)) return;
                        // и строку могли переиспользовать для другого чата
                        if (url != null && !url.isEmpty() && otherUserId.equals(holder.itemView.getTag())) {
                            Glide.with(context).load(url).into(holder.chat_iv);
                        }
                    });
        }

        holder.itemView.setOnClickListener(v -> {
            int adapterPosition = holder.getBindingAdapterPosition();
            if (adapterPosition == RecyclerView.NO_POSITION) return;

            Chat clicked = chats.get(adapterPosition);
            Intent intent = new Intent(v.getContext(), ChatActivity.class);
            intent.putExtra("chatId", clicked.getChat_id());
            intent.putExtra("chatName", clicked.getChat_name()); // имя собеседника (или название группы) для шапки
            if (!clicked.isGroup()) {
                intent.putExtra("userId", getOtherUserId(clicked));   // для аватара, статуса и счётчика
            }
            v.getContext().startActivity(intent);
        });

        // Если строка уже на экране, переключаем подписки на новый чат
        if (holder.itemView.isAttachedToWindow()) {
            startListening(holder);
        }
    }

    // Сегодня: "14:05", вчера: "Вчера", раньше: "21.11"
    private static String formatListTime(long millis) {
        java.util.Locale locale = java.util.Locale.getDefault();
        java.util.Calendar msg = java.util.Calendar.getInstance();
        msg.setTimeInMillis(millis);
        java.util.Calendar now = java.util.Calendar.getInstance();
        now.setTimeInMillis(com.example.androidmessenger.utils.ServerClock.now());

        int dayDiff = now.get(java.util.Calendar.DAY_OF_YEAR) - msg.get(java.util.Calendar.DAY_OF_YEAR)
                + 365 * (now.get(java.util.Calendar.YEAR) - msg.get(java.util.Calendar.YEAR));
        if (dayDiff <= 0) {
            return new java.text.SimpleDateFormat("HH:mm", locale).format(new java.util.Date(millis));
        } else if (dayDiff == 1) {
            return "Вчера";
        }
        return new java.text.SimpleDateFormat("dd.MM", locale).format(new java.util.Date(millis));
    }

    // Строка появилась на экране - включаем живые подписки
    @Override
    public void onViewAttachedToWindow(@NonNull ChatViewHolder holder) {
        super.onViewAttachedToWindow(holder);
        startListening(holder);
    }

    // Строка ушла с экрана - выключаем подписки
    @Override
    public void onViewDetachedFromWindow(@NonNull ChatViewHolder holder) {
        super.onViewDetachedFromWindow(holder);
        holder.stopListening();
        activeHolders.remove(holder);
    }

    /**
     * Живые данные для одной строки: последнее сообщение, число непрочитанных
     * и статус "в сети" собеседника. Данные обновляются сами, пока строка на экране.
     */
    private void startListening(ChatViewHolder holder) {
        holder.stopListening();   // на случай повторного вызова
        Chat chat = holder.chat;
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (chat == null || me == null) return;

        activeHolders.add(holder);

        String myUid = me.getUid();
        String otherUserId = getOtherUserId(chat);
        Context context = holder.itemView.getContext();
        DatabaseReference root = FirebaseDatabase.getInstance(DB_URL).getReference();
        DatabaseReference chatRef = root.child("Chats").child(chat.getChat_id());

        // 1) Последнее сообщение: запрос "только последний элемент узла messages".
        // Если оно скрыто мной ("очистить чат" / "удалить у меня"), показываем "Нет сообщений".
        final Set<String> hiddenIds = new HashSet<>();
        final String[] last = new String[5];   // id, text, ownerId, time, type
        final Runnable renderLast = () -> {
            if (holder.chat != chat) return;   // строку уже отдали другому чату

            String id = last[0];
            boolean visible = id != null && last[1] != null && !hiddenIds.contains(id);
            long time = visible ? Long.parseLong(last[3]) : 0;

            holder.last_time_tv.setText(time > 0 ? formatListTime(time) : "");

            if (!visible) {
                holder.last_message_tv.setText("Нет сообщений");
            } else {
                String prefix = "";
                if (com.example.androidmessenger.message.Message.TYPE_SYSTEM.equals(last[4])) {
                    prefix = "";   // служебная запись ("Аня вышла из группы") без "Вы:" и имени автора
                } else if (myUid.equals(last[2])) {
                    prefix = "Вы: ";
                } else if (chat.isGroup() && last[2] != null) {
                    String author = UserNames.cached(last[2]);   // в группе перед текстом пишем, кто автор
                    if (author != null) prefix = author + ": ";
                }
                holder.last_message_tv.setText(prefix + last[1]);
            }

            // Пришло более новое сообщение - поднимаем этот чат выше в списке
            if (visible && time != chat.getLastMessageTime()) {
                chat.setLastMessageTime(time);
                repositionChat(chat);
            }
        };

        holder.listen(chatRef.child("messages").limitToLast(1), new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                last[0] = null; last[1] = null; last[2] = null; last[3] = "0"; last[4] = null;
                for (DataSnapshot child : snapshot.getChildren()) {   // здесь максимум один элемент
                    last[0] = child.getKey();
                    last[1] = child.child("text").getValue(String.class);
                    last[2] = child.child("ownerId").getValue(String.class);
                    last[3] = String.valueOf(ChatTime.messageTime(child));
                    last[4] = child.child("type").getValue(String.class);
                }
                renderLast.run();
                // Имя автора в группе могло быть ещё не загружено: когда придёт, перерисуем строку
                if (chat.isGroup() && last[2] != null && UserNames.cached(last[2]) == null
                        && !com.example.androidmessenger.message.Message.TYPE_SYSTEM.equals(last[4])) {
                    UserNames.get(last[2], name -> renderLast.run());
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        });

        holder.listen(chatRef.child("hidden").child(myUid), new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                hiddenIds.clear();
                for (DataSnapshot h : snapshot.getChildren()) {
                    if (h.getKey() != null) hiddenIds.add(h.getKey());
                }
                renderLast.run();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        });

        // 2) Непрочитанные: Chats/{chatId}/unread/{мой uid}
        holder.listen(chatRef.child("unread").child(myUid), new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (holder.chat != chat) return;

                Long count = snapshot.getValue(Long.class);
                boolean hasUnread = count != null && count > 0;

                if (hasUnread) {
                    holder.unread_badge_tv.setText(count > 99 ? "99+" : String.valueOf(count));
                    holder.unread_badge_tv.setVisibility(View.VISIBLE);
                } else {
                    holder.unread_badge_tv.setVisibility(View.GONE);
                }

                // Непрочитанное выделяем: тёмный жирный текст вместо серого
                holder.last_message_tv.setTypeface(null, hasUnread ? Typeface.BOLD : Typeface.NORMAL);
                holder.last_message_tv.setTextColor(ContextCompat.getColor(context,
                        hasUnread ? R.color.text_primary : R.color.text_secondary));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        });

        // 3) Зелёная точка: Users/{собеседник}/online
        if (otherUserId != null) {
            holder.listen(root.child("Users").child(otherUserId).child("online"), new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    if (holder.chat != chat) return;
                    boolean online = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                    holder.online_dot.setVisibility(online ? View.VISIBLE : View.GONE);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) { }
            });
        }
    }

    /**
     * Переставляет чат на то место, которое ему положено по времени последнего сообщения:
     * чем свежее сообщение, тем выше чат. notifyItemMoved даёт плавное перемещение строки.
     */
    private void repositionChat(Chat chat) {
        // Менять список во время расчёта экрана нельзя - откладываем на следующий кадр
        if (recyclerView != null && recyclerView.isComputingLayout()) {
            recyclerView.post(() -> repositionChat(chat));
            return;
        }

        int from = chats.indexOf(chat);
        if (from < 0) return;

        // Если пользователь смотрит на самый верх списка, после подъёма чата надо показать верх
        boolean wasAtTop = false;
        if (recyclerView != null && recyclerView.getLayoutManager() instanceof LinearLayoutManager) {
            wasAtTop = ((LinearLayoutManager) recyclerView.getLayoutManager()).findFirstVisibleItemPosition() <= 0;
        }

        chats.remove(from);
        int to = 0;
        // идём вниз, пока выше нас стоят чаты с таким же или более свежим сообщением
        while (to < chats.size() && chats.get(to).getLastMessageTime() >= chat.getLastMessageTime()) {
            to++;
        }
        chats.add(to, chat);

        if (from != to) {
            notifyItemMoved(from, to);
            if (to == 0 && wasAtTop && recyclerView != null) {
                recyclerView.scrollToPosition(0);
            }
        }
    }

    // Снимает все подписки сразу. Вызывается, когда экран со списком закрыт
    public void release() {
        for (ChatViewHolder holder : new ArrayList<>(activeHolders)) {
            holder.stopListening();
        }
        activeHolders.clear();
    }

    // true, если Activity, которой принадлежит context, уже закрыта
    private static boolean isContextDestroyed(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                Activity activity = (Activity) context;
                return activity.isDestroyed() || activity.isFinishing();
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return false;
    }

    private String getOtherUserId(Chat chat) {
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        String myUid = currentUser != null ? currentUser.getUid() : "";
        if (chat.isGroup()) return null;   // у группы нет одного собеседника
        return myUid.equals(chat.getUserId1()) ? chat.getUserId2() : chat.getUserId1();
    }

    @Override
    public int getItemCount() {
        return chats.size();
    }
}