package com.example.androidmessenger.tasks;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;

import java.util.HashMap;
import java.util.Map;

public class TaskUtil {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    // Ветка с задачами текущего пользователя: Tasks/{мой uid}. Нет входа - null
    public static DatabaseReference myTasksRef() {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return null;
        return FirebaseDatabase.getInstance(DB_URL).getReference().child("Tasks").child(me.getUid());
    }

    // Ветка с задачами, которые поручил Я другим людям: Assigned/{мой uid}
    public static DatabaseReference assignedByMeRef() {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return null;
        return FirebaseDatabase.getInstance(DB_URL).getReference().child("Assigned").child(me.getUid());
    }

    /**
     * Ставит или снимает отметку "выполнено". Отметка пишется сразу в два места одним запросом:
     * в задачу исполнителя и в копию у того, кто задачу поручил (чтобы он видел статус).
     */
    public static void setDone(TaskItem task, boolean done) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return;

        Map<String, Object> updates = new HashMap<>();
        updates.put("Tasks/" + me.getUid() + "/" + task.getId() + "/done", done);

        String creatorId = task.getCreatorId();
        if (creatorId != null && !creatorId.equals(me.getUid())) {
            updates.put("Assigned/" + creatorId + "/" + task.getId() + "/done", done);
        }
        FirebaseDatabase.getInstance(DB_URL).getReference().updateChildren(updates);
    }

    /**
     * Удаляет задачу сразу из обоих мест (у исполнителя и у того, кто поручил).
     * Значение null в карте updateChildren означает "удалить этот путь".
     *
     * assignedMode = true: удаляю с вкладки "Поручено мной" (отменяю задачу, исполнитель её тоже лишится);
     * assignedMode = false: удаляю с вкладки "Мне".
     */
    public static void deleteTask(TaskItem task, boolean assignedMode) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) return;

        Map<String, Object> updates = new HashMap<>();
        if (assignedMode) {
            updates.put("Assigned/" + me.getUid() + "/" + task.getId(), null);
            if (task.getAssigneeId() != null) {
                updates.put("Tasks/" + task.getAssigneeId() + "/" + task.getId(), null);
            }
        } else {
            updates.put("Tasks/" + me.getUid() + "/" + task.getId(), null);
            String creatorId = task.getCreatorId();
            if (creatorId != null && !creatorId.equals(me.getUid())) {
                updates.put("Assigned/" + creatorId + "/" + task.getId(), null);
            }
        }
        FirebaseDatabase.getInstance(DB_URL).getReference().updateChildren(updates);
    }

    public interface OnResultListener {
        void onResult(boolean success);
    }

    private interface NameCallback {
        void onName(String name);
    }

    /**
     * Создаёт задачу у того, кому она поручена: Tasks/{assigneeId}/{taskId}.
     * Если поручили другому человеку, то ещё и копию для себя: Assigned/{мой uid}/{taskId}.
     *
     * partnerId - собеседник в чате, из которого создана задача (нужен, чтобы потом открыть этот чат).
     */
    public static void createTask(String text, String assigneeId, String chatId, String partnerId,
                                  long dueTime, OnResultListener listener) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null) {
            listener.onResult(false);
            return;
        }

        DatabaseReference root = FirebaseDatabase.getInstance(DB_URL).getReference();
        String taskId = root.child("Tasks").child(assigneeId).push().getKey();
        if (taskId == null) {
            listener.onResult(false);
            return;
        }

        // Имена запоминаем прямо в задаче, чтобы потом не искать их по базе
        readUsername(root, me.getUid(), myName -> {
            if (partnerId == null) {
                saveTask(root, taskId, me.getUid(), myName, text, assigneeId, null, "", chatId, dueTime, listener);
            } else {
                readUsername(root, partnerId, partnerName -> saveTask(root, taskId, me.getUid(), myName,
                        text, assigneeId, partnerId, partnerName, chatId, dueTime, listener));
            }
        });
    }

    private static void readUsername(DatabaseReference root, String uid, NameCallback callback) {
        root.child("Users").child(uid).child("username").get().addOnCompleteListener(t -> {
            String name = t.isSuccessful() ? t.getResult().getValue(String.class) : null;
            callback.onName(name != null ? name : "");
        });
    }

    private static void saveTask(DatabaseReference root, String taskId, String myUid, String myName,
                                 String text, String assigneeId, String partnerId, String partnerName,
                                 String chatId, long dueTime, OnResultListener listener) {
        boolean forMe = assigneeId.equals(myUid);
        String assigneeName = forMe ? myName : partnerName;

        // Задача для исполнителя
        Map<String, Object> task = new HashMap<>();
        task.put("text", text);
        task.put("creatorId", myUid);            // кто поставил задачу
        task.put("chatId", chatId);              // из какого чата
        task.put("dueTime", dueTime);            // срок в миллисекундах
        task.put("done", false);                 // выполнена ли
        task.put("createdAt", ServerValue.TIMESTAMP);
        // Собеседник по чату С ТОЧКИ ЗРЕНИЯ ИСПОЛНИТЕЛЯ: себе поставил - это партнёр по чату, иначе - я
        if (forMe) {
            if (partnerId != null) {
                task.put("chatUserId", partnerId);
                task.put("chatUserName", partnerName);
            }
        } else {
            task.put("chatUserId", myUid);
            task.put("chatUserName", myName);
        }

        // Все изменения собираем в одну карту "путь -> значение": база запишет их сразу и целиком
        Map<String, Object> updates = new HashMap<>();
        updates.put("Tasks/" + assigneeId + "/" + taskId, task);

        // Поручили другому человеку: делаем копию для себя, чтобы видеть статус
        if (!forMe) {
            Map<String, Object> copy = new HashMap<>();
            copy.put("text", text);
            copy.put("assigneeId", assigneeId);
            copy.put("assigneeName", assigneeName);
            copy.put("chatId", chatId);
            copy.put("dueTime", dueTime);
            copy.put("done", false);
            copy.put("createdAt", ServerValue.TIMESTAMP);
            copy.put("chatUserId", assigneeId);
            copy.put("chatUserName", assigneeName);
            updates.put("Assigned/" + myUid + "/" + taskId, copy);
        }

        root.updateChildren(updates).addOnCompleteListener(t -> listener.onResult(t.isSuccessful()));
    }
}
