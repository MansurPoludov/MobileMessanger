package com.example.androidmessenger.dictionary;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.androidmessenger.R;

import java.util.List;
import java.util.Locale;

public class DictionaryAdapter extends RecyclerView.Adapter<DictionaryAdapter.EntryViewHolder> {

    public interface Listener {
        void onLearnedChanged(DictionaryEntry entry, boolean learned);   // поставили или сняли "выучено"
        void onEntryLongClick(DictionaryEntry entry);                    // зажали запись: удалить
    }

    private final List<DictionaryEntry> entries;
    private final Listener listener;

    public DictionaryAdapter(List<DictionaryEntry> entries, Listener listener) {
        this.entries = entries;
        this.listener = listener;
    }

    @NonNull
    @Override
    public EntryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.dictionary_item_rv, parent, false);
        return new EntryViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull EntryViewHolder holder, int position) {
        DictionaryEntry entry = entries.get(position);

        holder.originalTv.setText(entry.getOriginal());
        holder.translationTv.setText(entry.getTranslation());

        // "английский" вместо "en"
        String language = "";
        if (entry.getLang() != null && !entry.getLang().isEmpty()) {
            language = Locale.forLanguageTag(entry.getLang()).getDisplayLanguage(Locale.getDefault());
        }
        holder.langTv.setText(language);

        // Сначала снимаем слушатель: иначе setChecked() сам "нажмёт" галочку и запишет лишнее в базу
        holder.checkBox.setOnCheckedChangeListener(null);
        holder.checkBox.setChecked(entry.isLearned());
        holder.checkBox.setOnCheckedChangeListener((button, isChecked) ->
                listener.onLearnedChanged(entry, isChecked));

        holder.itemView.setOnLongClickListener(v -> {
            listener.onEntryLongClick(entry);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return entries.size();
    }

    public static class EntryViewHolder extends RecyclerView.ViewHolder {
        final CheckBox checkBox;
        final TextView originalTv;
        final TextView translationTv;
        final TextView langTv;

        EntryViewHolder(@NonNull View itemView) {
            super(itemView);
            checkBox = itemView.findViewById(R.id.learned_check);
            originalTv = itemView.findViewById(R.id.original_tv);
            translationTv = itemView.findViewById(R.id.translation_tv);
            langTv = itemView.findViewById(R.id.lang_tv);
        }
    }
}
