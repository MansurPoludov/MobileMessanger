package com.example.androidmessenger.tasks;

import android.content.Context;
import android.graphics.Paint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.androidmessenger.R;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class TasksAdapter extends RecyclerView.Adapter<TasksAdapter.TaskViewHolder> {

    // Адаптер только сообщает о событиях, а что с ними делать, решает тот, кто его создал
    public interface Listener {
        void onDoneChanged(TaskItem task, boolean done);   // поставили или сняли галочку
        void onTaskClick(TaskItem task);                   // нажали на задачу: открыть чат
        void onTaskLongClick(TaskItem task);               // зажали задачу: удалить
    }

    private static final SimpleDateFormat DUE_FORMAT =
            new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault());

    private final List<TaskItem> tasks;
    private final Listener listener;

    // false - вкладка "Мне" (с галочками), true - вкладка "Поручено мной" (только просмотр статуса)
    private boolean assignedMode = false;

    public TasksAdapter(List<TaskItem> tasks, Listener listener) {
        this.tasks = tasks;
        this.listener = listener;
    }

    public void setAssignedMode(boolean assignedMode) {
        this.assignedMode = assignedMode;
    }

    @NonNull
    @Override
    public TaskViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.task_item_rv, parent, false);
        return new TaskViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TaskViewHolder holder, int position) {
        TaskItem task = tasks.get(position);
        Context context = holder.itemView.getContext();

        holder.textTv.setText(task.getText());

        // Выполненное зачёркиваем (флаг нужно и ставить, и снимать - строки переиспользуются)
        if (task.isDone()) {
            holder.textTv.setPaintFlags(holder.textTv.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        } else {
            holder.textTv.setPaintFlags(holder.textTv.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
        }

        String due = "до " + DUE_FORMAT.format(new Date(task.getDueTime()));
        int dueColor = task.isOverdue() ? R.color.overdue_red : R.color.text_secondary;

        if (assignedMode) {
            // Поручено мной: галочки нет, вместо неё статус и имя исполнителя
            holder.checkBox.setVisibility(View.GONE);

            String name = task.getAssigneeName().isEmpty() ? "Собеседник" : task.getAssigneeName();
            if (task.isDone()) {
                holder.dueTv.setText(name + " · " + due + " · выполнено ✓");
                dueColor = R.color.online_green;
            } else {
                holder.dueTv.setText(name + " · " + due + " · ожидает");
            }
        } else {
            holder.checkBox.setVisibility(View.VISIBLE);
            holder.dueTv.setText(due);

            // Сначала снимаем слушатель: иначе setChecked() ниже сам "нажмёт" галочку и запишет лишнее в базу
            holder.checkBox.setOnCheckedChangeListener(null);
            holder.checkBox.setChecked(task.isDone());
            holder.checkBox.setOnCheckedChangeListener((button, isChecked) ->
                    listener.onDoneChanged(task, isChecked));
        }
        holder.dueTv.setTextColor(ContextCompat.getColor(context, dueColor));

        holder.itemView.setOnClickListener(v -> listener.onTaskClick(task));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onTaskLongClick(task);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return tasks.size();
    }

    public static class TaskViewHolder extends RecyclerView.ViewHolder {
        final CheckBox checkBox;
        final TextView textTv;
        final TextView dueTv;

        TaskViewHolder(@NonNull View itemView) {
            super(itemView);
            checkBox = itemView.findViewById(R.id.task_check);
            textTv = itemView.findViewById(R.id.task_text_tv);
            dueTv = itemView.findViewById(R.id.task_due_tv);
        }
    }
}
