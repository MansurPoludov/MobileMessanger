package com.example.androidmessenger;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.androidmessenger.databinding.ActivityFlashcardsBinding;
import com.example.androidmessenger.dictionary.DictionaryEntry;
import com.example.androidmessenger.dictionary.DictionaryUtil;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Тренировка слов: карточка показывает оригинал, по нажатию - перевод.
 * "Знаю" - слово помечается выученным и убирается из колоды, "Ещё раз" - карточка уходит в конец.
 */
public class FlashcardsActivity extends AppCompatActivity {

    private ActivityFlashcardsBinding binding;

    // Колода карточек. Текущая карточка всегда первая (индекс 0)
    private final List<DictionaryEntry> deck = new ArrayList<>();
    private boolean translationShown = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);

        binding = ActivityFlashcardsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Тёмные иконки статус-бара на светлом фоне и отступы под системные панели
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), binding.getRoot());
        controller.setAppearanceLightStatusBars(true);
        controller.setAppearanceLightNavigationBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        binding.flashCloseBtn.setOnClickListener(v -> finish());
        binding.cardContainer.setOnClickListener(v -> toggleCard());
        binding.knowBtn.setOnClickListener(v -> onKnow());
        binding.againBtn.setOnClickListener(v -> onAgain());

        loadDeck();
    }

    private void loadDeck() {
        DatabaseReference ref = DictionaryUtil.myRef();
        if (ref == null) {
            finish();
            return;
        }

        ref.get().addOnCompleteListener(task -> {
            if (isDestroyed()) return;
            if (!task.isSuccessful()) {
                Toast.makeText(this, "Не удалось загрузить слова", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }

            for (DataSnapshot child : task.getResult().getChildren()) {
                String original = child.child("original").getValue(String.class);
                String translation = child.child("translation").getValue(String.class);
                String lang = child.child("lang").getValue(String.class);
                Boolean learned = child.child("learned").getValue(Boolean.class);
                if (original == null || translation == null) continue;
                if (Boolean.TRUE.equals(learned)) continue;   // выученные в колоду не берём

                deck.add(new DictionaryEntry(child.getKey(), original, translation,
                        lang != null ? lang : "", false, 0));
            }
            Collections.shuffle(deck);   // каждый раз в новом порядке
            showCard();
        });
    }

    // Показывает первую карточку колоды (оригинальной стороной)
    private void showCard() {
        if (deck.isEmpty()) {
            binding.progressTv.setText("");
            binding.cardTv.setText("Готово! Все карточки пройдены 🎉");
            binding.hintTv.setText("");
            binding.buttonsRow.setVisibility(View.INVISIBLE);
            binding.cardContainer.setClickable(false);
            return;
        }

        translationShown = false;
        binding.cardTv.setText(deck.get(0).getOriginal());
        binding.hintTv.setText("Нажмите на карточку, чтобы увидеть перевод");
        binding.buttonsRow.setVisibility(View.INVISIBLE);
        binding.progressTv.setText("Осталось: " + deck.size());
    }

    // Переворот карточки: оригинал <-> перевод
    private void toggleCard() {
        if (deck.isEmpty()) return;

        translationShown = !translationShown;
        DictionaryEntry card = deck.get(0);
        binding.cardTv.setText(translationShown ? card.getTranslation() : card.getOriginal());
        binding.hintTv.setText(translationShown
                ? "Вы вспомнили это слово?"
                : "Нажмите на карточку, чтобы увидеть перевод");
        // Кнопки ответа появляются, когда перевод уже виден
        binding.buttonsRow.setVisibility(translationShown ? View.VISIBLE : View.INVISIBLE);
    }

    private void onKnow() {
        if (deck.isEmpty()) return;
        DictionaryUtil.setLearned(deck.get(0).getId(), true);
        deck.remove(0);
        showCard();
    }

    private void onAgain() {
        if (deck.isEmpty()) return;
        deck.add(deck.remove(0));   // первая карточка уходит в конец колоды
        showCard();
    }
}
