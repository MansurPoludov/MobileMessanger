package com.example.androidmessenger.message;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.androidmessenger.R;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

/**
 * Панель, которая открывается по плюсику рядом со строкой ввода: что отправить.
 */
public class AttachBottomSheet extends BottomSheetDialogFragment {

    public interface Callback {
        void onPickPhoto();

        void onPickVideo();

        void onPickFile();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.bottom_sheet_attach, container, false);

        view.findViewById(R.id.attach_photo).setOnClickListener(v -> {
            dismiss();
            ((Callback) requireActivity()).onPickPhoto();
        });
        view.findViewById(R.id.attach_video).setOnClickListener(v -> {
            dismiss();
            ((Callback) requireActivity()).onPickVideo();
        });
        view.findViewById(R.id.attach_file).setOnClickListener(v -> {
            dismiss();
            ((Callback) requireActivity()).onPickFile();
        });
        return view;
    }
}
