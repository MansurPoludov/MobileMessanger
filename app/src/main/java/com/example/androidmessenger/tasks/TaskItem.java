package com.example.androidmessenger.tasks;

import com.example.androidmessenger.utils.ServerClock;

// Одна задача для показа в списке. Называем TaskItem, а не Task, чтобы не путать с классом Task из Google
public class TaskItem {

    private final String id;
    private final String text;
    private final long dueTime;          // срок в миллисекундах
    private final boolean done;
    private final String creatorId;      // кто поставил задачу (вкладка "Мне")
    private final String assigneeId;     // кому поручено (вкладка "Поручено мной")
    private final String assigneeName;
    private final String chatId;         // из какого чата задача
    private final String chatUserId;     // собеседник в том чате (чтобы открыть переписку)
    private final String chatUserName;

    public TaskItem(String id, String text, long dueTime, boolean done, String creatorId,
                    String assigneeId, String assigneeName,
                    String chatId, String chatUserId, String chatUserName) {
        this.id = id;
        this.text = text;
        this.dueTime = dueTime;
        this.done = done;
        this.creatorId = creatorId;
        this.assigneeId = assigneeId;
        this.assigneeName = assigneeName;
        this.chatId = chatId;
        this.chatUserId = chatUserId;
        this.chatUserName = chatUserName;
    }

    public String getId() { return id; }
    public String getText() { return text; }
    public long getDueTime() { return dueTime; }
    public boolean isDone() { return done; }
    public String getCreatorId() { return creatorId; }
    public String getAssigneeId() { return assigneeId; }
    public String getAssigneeName() { return assigneeName; }
    public String getChatId() { return chatId; }
    public String getChatUserId() { return chatUserId; }
    public String getChatUserName() { return chatUserName; }

    // Просрочена: не выполнена, а срок уже прошёл (сравниваем с ТОЧНЫМ временем, а не с часами телефона)
    public boolean isOverdue() {
        return !done && dueTime > 0 && dueTime < ServerClock.now();
    }
}
