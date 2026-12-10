package com.example.androidmessenger.utils;

import com.example.androidmessenger.users.User;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.Transaction;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ChatUtil {

    private static final String DB_URL = "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    public interface OnChatReadyListener {
        void onReady();
    }




    // Идентификаторы групповых чатов начинаются с этого префикса (у личных чатов это склейка двух uid)
    public static final String GROUP_PREFIX = "group_";

    public static boolean isGroupId(String chatId) {
        return chatId != null && chatId.startsWith(GROUP_PREFIX);
    }

    public interface OnGroupCreatedListener {
        void onCreated(String chatId);   // null - группа не создана
    }

    /**
     * Создаёт группу: узел Chats/{id} (название, участники) и запись об этом чате у каждого участника
     * (Users/{uid}/chats). memberIds должен включать и меня. Если кому-то запись добавить не удалось,
     * группа удаляется целиком, чтобы не осталось наполовину созданного чата.
     */
    public static void createGroup(String name, List<String> memberIds, OnGroupCreatedListener listener) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) {
            if (listener != null) listener.onCreated(null);
            return;
        }
        DatabaseReference chats = FirebaseDatabase.getInstance(DB_URL).getReference().child("Chats");
        String key = chats.push().getKey();
        if (key == null) {
            if (listener != null) listener.onCreated(null);
            return;
        }
        String chatId = GROUP_PREFIX + key;

        Map<String, Object> members = new HashMap<>();
        for (String uid : memberIds) members.put(uid, true);

        Map<String, Object> chat = new HashMap<>();
        chat.put("type", "group");
        chat.put("name", name);
        chat.put("creator", me.getUid());
        chat.put("createdAt", ServerValue.TIMESTAMP);
        chat.put("members", members);

        chats.child(chatId).setValue(chat).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                if (listener != null) listener.onCreated(null);
                return;
            }
            addChatIdToUsers(memberIds, 0, chatId, allOk -> {
                if (allOk) {
                    if (listener != null) listener.onCreated(chatId);
                } else {
                    chats.child(chatId).removeValue();   // у части участников записи нет - откатываем
                    if (listener != null) listener.onCreated(null);
                }
            });
        });
    }

    interface OnDone {
        void done(boolean ok);
    }

    // Добавляет id чата по очереди каждому участнику (запись у пользователя - одна строка, поэтому не параллельно)
    static void addChatIdToUsers(List<String> uids, int index, String chatId, OnDone onDone) {
        if (index >= uids.size()) {
            onDone.done(true);
            return;
        }
        addChatIdToUser(uids.get(index), chatId, ok -> {
            if (!ok) {
                onDone.done(false);
            } else {
                addChatIdToUsers(uids, index + 1, chatId, onDone);
            }
        });
    }

    public interface OnChatClearedListener {
        void onCleared(boolean success);
    }

    /**
     * Очищает чат ТОЛЬКО У МЕНЯ. Сообщения в базе остаются (собеседник видит всё как раньше):
     * id всех текущих сообщений записываются в Chats/{chatId}/hidden/{мой uid}, а экран чата
     * и список чатов показывают сообщения за вычетом скрытых. Мой счётчик непрочитанных обнуляется.
     * Новые сообщения после очистки скрытыми не будут и появятся как обычно.
     */
    public static void clearChat(String chatId, OnChatClearedListener listener){
        if (chatId == null || chatId.isEmpty()) {
            if (listener != null) listener.onCleared(false);
            return;
        }
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            if (listener != null) listener.onCleared(false);
            return;
        }
        String uid = FirebaseAuth.getInstance().getCurrentUser().getUid();
        DatabaseReference chatRef = FirebaseDatabase.getInstance(DB_URL)
                .getReference().child("Chats").child(chatId);

        chatRef.child("messages").get().addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                if (listener != null) listener.onCleared(false);
                return;
            }

            // Один атомарный update: скрыть все текущие сообщения + обнулить мой счётчик
            HashMap<String, Object> updates = new HashMap<>();
            for (DataSnapshot message : task.getResult().getChildren()) {
                if (message.getKey() != null) {
                    updates.put("hidden/" + uid + "/" + message.getKey(), true);
                }
            }
            updates.put("unread/" + uid, 0);

            chatRef.updateChildren(updates).addOnCompleteListener(t -> {
                if (listener != null) listener.onCleared(t.isSuccessful());
            });
        });
    }

    public static void createChat(User user, OnChatReadyListener listener){
        String uid = Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid();

        HashMap<String, Object> chatInfo = new HashMap<>();
        chatInfo.put("user1", uid);
        chatInfo.put("user2", user.uid);
        String chatId = generateChatId(uid, user.uid);

        // updateChildren дописывает только user1/user2 и НЕ трогает остальное (messages, unread, typing).
        // setValue заменил бы весь узел чата и стёр бы переписку при повторном нажатии на того же человека.
        FirebaseDatabase.getInstance(DB_URL)
                .getReference().child("Chats").child(chatId).updateChildren(chatInfo)
                .addOnCompleteListener(task ->
                        addChatIdToUser(uid, chatId, () ->
                                addChatIdToUser(user.uid, chatId, () -> {
                                    if (listener != null) listener.onReady();
                                })
                        )
                );
    }

    // Id личного чата: два uid в алфавитном порядке, поэтому у обоих собеседников он одинаковый
    public static String generateChatId(String userId1, String userId2){
        return userId1.compareTo(userId2) < 0 ? userId1 + userId2 : userId2 + userId1;
    }

    private static void addChatIdToUser(String uId, String chatId, Runnable onComplete){
        addChatIdToUser(uId, chatId, ok -> {
            if (onComplete != null) onComplete.run();
        });
    }

    static void addChatIdToUser(String uId, String chatId, OnDone onDone){
        FirebaseDatabase.getInstance(DB_URL)
                .getReference().child("Users").child(uId).child("chats").get()
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful()){
                        Object value = task.getResult().getValue();
                        String chats = (value != null) ? value.toString() : "";

                        if (containsChatId(chats, chatId)) {
                            onDone.done(true); // уже есть — ничего не делаем
                            return;
                        }

                        String chatsUpd = addIdToStr(chats, chatId);
                        FirebaseDatabase.getInstance(DB_URL)
                                .getReference().child("Users").child(uId).child("chats")
                                .setValue(chatsUpd)
                                .addOnCompleteListener(t -> onDone.done(t.isSuccessful()));
                    } else {
                        onDone.done(false);
                    }
                });
    }

    /**
     * Убирает чат из списка пользователя (Users/{uid}/chats - одна строка через запятую).
     * Делается транзакцией: человек может в этот момент сам добавлять себе другой чат,
     * и обычная запись "прочитал - изменил - записал" затёрла бы чужое изменение.
     */
    static void removeChatIdFromUser(String uid, String chatId, OnDone onDone) {
        FirebaseDatabase.getInstance(DB_URL).getReference()
                .child("Users").child(uid).child("chats")
                .runTransaction(new Transaction.Handler() {
                    @androidx.annotation.NonNull
                    @Override
                    public Transaction.Result doTransaction(@androidx.annotation.NonNull MutableData data) {
                        Object value = data.getValue();
                        if (value == null) return Transaction.success(data);   // пока данных нет - ничего не меняем
                        StringBuilder result = new StringBuilder();
                        for (String id : value.toString().split(",")) {
                            if (id.isEmpty() || id.equals(chatId)) continue;
                            if (result.length() > 0) result.append(',');
                            result.append(id);
                        }
                        data.setValue(result.toString());
                        return Transaction.success(data);
                    }

                    @Override
                    public void onComplete(DatabaseError error, boolean committed,
                                           com.google.firebase.database.DataSnapshot snapshot) {
                        if (onDone != null) onDone.done(error == null);
                    }
                });
    }

    private static boolean containsChatId(String chatsStr, String chatId){
        if (chatsStr.isEmpty()) return false;
        return Arrays.asList(chatsStr.split(",")).contains(chatId);
    }

    private static String addIdToStr(String str, String chatId){
        str += (str.isEmpty()) ? chatId : ("," + chatId);
        return str;
    }
}