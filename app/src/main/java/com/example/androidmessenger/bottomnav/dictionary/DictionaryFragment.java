package com.example.androidmessenger.bottomnav.dictionary;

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

import com.example.androidmessenger.FlashcardsActivity;
import com.example.androidmessenger.databinding.FragmentDictionaryBinding;
import com.example.androidmessenger.dictionary.DictionaryAdapter;
import com.example.androidmessenger.dictionary.DictionaryEntry;
import com.example.androidmessenger.dictionary.DictionaryUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DictionaryFragment extends Fragment {

    private FragmentDictionaryBinding binding;
    private final List<DictionaryEntry> entries = new ArrayList<>();
    private DictionaryAdapter adapter;

    private DatabaseReference ref;
    private ValueEventListener listener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentDictionaryBinding.inflate(inflater, container, false);

        adapter = new DictionaryAdapter(entries, new DictionaryAdapter.Listener() {
            @Override
            public void onLearnedChanged(DictionaryEntry entry, boolean learned) {
                DictionaryUtil.setLearned(entry.getId(), learned);
            }

            @Override
            public void onEntryLongClick(DictionaryEntry entry) {
                confirmDelete(entry);
            }
        });
        binding.dictionaryRv.setLayoutManager(new LinearLayoutManager(getContext()));
        binding.dictionaryRv.setAdapter(adapter);

        binding.trainBtn.setOnClickListener(v -> {
            if (countNotLearned() == 0) {
                Toast.makeText(requireContext(), "Нет слов для повторения", Toast.LENGTH_SHORT).show();
            } else {
                startActivity(new Intent(requireContext(), FlashcardsActivity.class));
            }
        });

        startListening();
        return binding.getRoot();
    }

    private int countNotLearned() {
        int count = 0;
        for (DictionaryEntry entry : entries) {
            if (!entry.isLearned()) count++;
        }
        return count;
    }

    private void confirmDelete(DictionaryEntry entry) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Удалить из словаря?")
                .setMessage(entry.getOriginal())
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Удалить", (dialog, which) -> DictionaryUtil.delete(entry.getId()))
                .show();
    }

    // Живая подписка: список обновляется сам, как только в базе что-то меняется
    private void startListening() {
        ref = DictionaryUtil.myRef();
        if (ref == null) return;

        listener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (binding == null) return;   // экран уже закрыт

                entries.clear();
                for (DataSnapshot child : snapshot.getChildren()) {
                    String original = child.child("original").getValue(String.class);
                    String translation = child.child("translation").getValue(String.class);
                    String lang = child.child("lang").getValue(String.class);
                    Boolean learned = child.child("learned").getValue(Boolean.class);
                    Long createdAt = child.child("createdAt").getValue(Long.class);
                    if (original == null || translation == null) continue;   // "битые" записи пропускаем

                    entries.add(new DictionaryEntry(child.getKey(), original, translation,
                            lang != null ? lang : "",
                            Boolean.TRUE.equals(learned),
                            createdAt != null ? createdAt : 0));
                }

                // Новые записи сверху
                Collections.sort(entries, (a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
                adapter.notifyDataSetChanged();

                int learnedCount = entries.size() - countNotLearned();
                binding.statsTv.setText("Слов: " + entries.size() + " · выучено: " + learnedCount);
                binding.emptyTv.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) { }
        };
        ref.addValueEventListener(listener);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (ref != null && listener != null) {
            ref.removeEventListener(listener);
        }
        binding = null;
    }
}
