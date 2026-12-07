package com.example.androidmessenger.chats;

import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.androidmessenger.R;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.List;

import de.hdodenhof.circleimageview.CircleImageView;

//класс
public class ChatViewHolder extends RecyclerView.ViewHolder {

    CircleImageView chat_iv;
    TextView chat_name_tv;
    TextView last_message_tv;   // последнее сообщение
    TextView unread_badge_tv;   // число непрочитанных
    TextView last_time_tv;      // время последнего сообщения
    View online_dot;            // зелёная точка "в сети"

    Chat chat;                  // чат, который эта строка показывает сейчас

    // Подписки Firebase этой строки. Их нужно снимать, когда строка уходит с экрана,
    // иначе они продолжат работать и расходовать трафик
    private final List<Runnable> unsubscribers = new ArrayList<>();

    public ChatViewHolder(@NonNull View itemView) {
        super(itemView);
        chat_iv = itemView.findViewById(R.id.profile_iv);
        chat_name_tv = itemView.findViewById(R.id.username_tv);
        last_message_tv = itemView.findViewById(R.id.last_message_tv);
        unread_badge_tv = itemView.findViewById(R.id.unread_badge_tv);
        last_time_tv = itemView.findViewById(R.id.last_time_tv);
        online_dot = itemView.findViewById(R.id.online_dot);
    }

    // Подписывается на данные и запоминает, как отписаться
    void listen(Query query, ValueEventListener listener) {
        query.addValueEventListener(listener);
        unsubscribers.add(() -> query.removeEventListener(listener));
    }

    // Снимает все подписки этой строки
    void stopListening() {
        for (Runnable unsubscribe : unsubscribers) {
            unsubscribe.run();
        }
        unsubscribers.clear();
    }
}
