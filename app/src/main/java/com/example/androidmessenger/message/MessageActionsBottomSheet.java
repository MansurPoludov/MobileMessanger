package com.example.androidmessenger.message;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.androidmessenger.R;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

public class MessageActionsBottomSheet extends BottomSheetDialogFragment {
    // Через этот интерфейс панель сообщает Activity, какое действие выбрали
    public interface Callback {
        void onTranslateClicked(String messageText);
        void onMakeTaskClicked(String messageText);
        void onCopyClicked(String messageText);
        void onDeleteClicked(String messageId, boolean isMine);
    }

    private static final String ARG_ID = "id";
    private static final String ARG_TEXT = "text";
    private static final String ARG_IS_MINE = "is_mine";
    private static final String ARG_TYPE = "type";

    // Данные передаём через Bundle, а не через конструктор
    public static MessageActionsBottomSheet newInstance(String id, String text, boolean isMine) {
        return newInstance(id, text, isMine, Message.TYPE_TEXT);
    }

    // type - тип сообщения: для картинки, файла и голосового перевод, копирование и задача не нужны
    public static MessageActionsBottomSheet newInstance(String id, String text, boolean isMine, String type) {
        MessageActionsBottomSheet sheet = new MessageActionsBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_ID, id);
        args.putString(ARG_TEXT, text);
        args.putBoolean(ARG_IS_MINE, isMine);
        args.putString(ARG_TYPE, type);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_message_actions, container, false);
        String id = requireArguments().getString(ARG_ID, "");
        String text = requireArguments().getString(ARG_TEXT, "");
        boolean isMine = requireArguments().getBoolean(ARG_IS_MINE);

        ((TextView) view.findViewById(R.id.action_preview)).setText(text);
        TextView translate = view.findViewById(R.id.action_translate);
        TextView copy = view.findViewById(R.id.action_copy);
        TextView makeTask = view.findViewById(R.id.action_make_task);
        TextView delete = view.findViewById(R.id.action_delete);
        delete.setVisibility(View.VISIBLE);

        // Вложения нельзя перевести, скопировать как текст или превратить в задачу - остаётся только удаление
        boolean textMessage = Message.TYPE_TEXT.equals(requireArguments().getString(ARG_TYPE, Message.TYPE_TEXT));
        if (!textMessage) {
            translate.setVisibility(View.GONE);
            copy.setVisibility(View.GONE);
            makeTask.setVisibility(View.GONE);
        }

        // Перевести можно любое сообщение, удалить тоже: чужое только у себя, своё ещё и у всех
        translate.setOnClickListener(v -> {
            ((Callback) requireActivity()).onTranslateClicked(text);
            dismiss();
        });
        copy.setOnClickListener(v -> {
            ((Callback) requireActivity()).onCopyClicked(text);
            dismiss();
        });
        makeTask.setOnClickListener(v -> {
            ((Callback) requireActivity()).onMakeTaskClicked(text);
            dismiss();
        });
        delete.setOnClickListener(v -> {
            ((Callback) requireActivity()).onDeleteClicked(id, isMine);
            dismiss();
        });
        return view;
    }
}
