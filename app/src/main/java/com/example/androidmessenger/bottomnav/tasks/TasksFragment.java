package com.example.androidmessenger.bottomnav.tasks;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.androidmessenger.ChatActivity;
import com.example.androidmessenger.databinding.FragmentTasksBinding;
import com.example.androidmessenger.tasks.ReminderScheduler;
import com.example.androidmessenger.tasks.TaskItem;
import com.example.androidmessenger.tasks.TaskUtil;
import com.example.androidmessenger.tasks.TasksAdapter;
import com.example.androidmessenger.tasks.TasksBadge;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.tabs.TabLayout;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class TasksFragment extends Fragment {

    private FragmentTasksBinding binding;
    private final List<TaskItem> tasks = new ArrayList<>();
    private TasksAdapter adapter;

    private boolean showAssigned = false;   // false - вкладка "Мне", true - "Поручено мной"

    private DatabaseReference tasksRef;
    private ValueEventListener tasksListener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentTasksBinding.inflate(inflater, container, false);

        // Вкладку открыли: новые задачи считаются увиденными, цифра на значке пропадает
        TasksBadge.markSeen(requireContext());

        // Фрагмент создаётся заново при каждом заходе на вкладку, а выбрана в TabLayout
        // всегда первая вкладка. Поэтому и наш флаг сбрасываем, иначе они разойдутся
        showAssigned = false;

        adapter = new TasksAdapter(tasks, new TasksAdapter.Listener() {
            @Override
            public void onDoneChanged(TaskItem task, boolean done) {
                TaskUtil.setDone(task, done);
            }

            @Override
            public void onTaskClick(TaskItem task) {
                openChat(task);
            }

            @Override
            public void onTaskLongClick(TaskItem task) {
                confirmDelete(task);
            }
        });
        binding.tasksRv.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.tasksRv.setAdapter(adapter);

        binding.tasksTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showAssigned = tab.getPosition() == 1;
                switchSource();
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) { }

            @Override
            public void onTabReselected(TabLayout.Tab tab) { }
        });

        startListening();
        return binding.getRoot();
    }

    // Нажатие на задачу открывает переписку, из которой она появилась
    private void openChat(TaskItem task) {
        boolean group = com.example.androidmessenger.utils.ChatUtil.isGroupId(task.getChatId());
        if (task.getChatId() == null || (!group && task.getChatUserId() == null)) {
            // Старые задачи (созданные до этого обновления) не помнят собеседника
            Toast.makeText(requireContext(), "Для этой задачи чат недоступен", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(requireContext(), ChatActivity.class);
        intent.putExtra("chatId", task.getChatId());
        if (!group) {   // у группы название и участников чат берёт из базы сам
            intent.putExtra("chatName", task.getChatUserName());
            intent.putExtra("userId", task.getChatUserId());
        }
        startActivity(intent);
    }

    // Долгое нажатие: спрашиваем подтверждение и удаляем
    private void confirmDelete(TaskItem task) {
        String message = showAssigned
                ? task.getText() + "\n\nЗадача исчезнет и у исполнителя."
                : task.getText();

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Удалить задачу?")
                .setMessage(message)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> {
                    TaskUtil.deleteTask(task, showAssigned);
                    if (!showAssigned) {
                        // моя задача удалена: убираем и её напоминание
                        ReminderScheduler.cancel(requireContext().getApplicationContext(), task.getId());
                    }
                })
                .show();
    }

    // Переключение вкладки: очищаем список и подписываемся на другую ветку базы
    private void switchSource() {
        stopListening();
        tasks.clear();
        adapter.setAssignedMode(showAssigned);
        adapter.notifyDataSetChanged();
        binding.emptyTv.setVisibility(View.GONE);
        startListening();
    }

    // Живая подписка: список обновляется сам, как только в базе что-то меняется
    private void startListening() {
        tasksRef = showAssigned ? TaskUtil.assignedByMeRef() : TaskUtil.myTasksRef();
        if (tasksRef == null) return;

        tasksListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (binding == null) return;   // экран уже закрыт

                tasks.clear();
                for (DataSnapshot child : snapshot.getChildren()) {
                    String text = child.child("text").getValue(String.class);
                    Long dueTime = child.child("dueTime").getValue(Long.class);
                    Boolean done = child.child("done").getValue(Boolean.class);
                    String creatorId = child.child("creatorId").getValue(String.class);
                    String assigneeId = child.child("assigneeId").getValue(String.class);
                    String assigneeName = child.child("assigneeName").getValue(String.class);
                    String chatId = child.child("chatId").getValue(String.class);
                    String chatUserId = child.child("chatUserId").getValue(String.class);
                    String chatUserName = child.child("chatUserName").getValue(String.class);
                    if (text == null) continue;   // "битые" записи пропускаем

                    tasks.add(new TaskItem(child.getKey(), text,
                            dueTime != null ? dueTime : 0,
                            Boolean.TRUE.equals(done),
                            creatorId,
                            assigneeId,
                            assigneeName != null ? assigneeName : "",
                            chatId,
                            chatUserId,
                            chatUserName != null ? chatUserName : ""));
                }

                // Невыполненные сверху (ближайший срок первым), выполненные внизу
                Collections.sort(tasks, (a, b) -> {
                    if (a.isDone() != b.isDone()) return a.isDone() ? 1 : -1;
                    return Long.compare(a.getDueTime(), b.getDueTime());
                });

                adapter.notifyDataSetChanged();

                binding.emptyTv.setText(showAssigned
                        ? "Вы пока никому не поручали задачи"
                        : "Задач пока нет\nЗажмите сообщение в чате и выберите «Сделать задачей»");
                binding.emptyTv.setVisibility(tasks.isEmpty() ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        tasksRef.addValueEventListener(tasksListener);
    }

    private void stopListening() {
        if (tasksRef != null && tasksListener != null) {
            tasksRef.removeEventListener(tasksListener);
        }
        tasksRef = null;
        tasksListener = null;
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        stopListening();   // экран закрыт - подписка больше не нужна
        binding = null;
    }
}
