package com.example.androidmessenger.message;

import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.speech.tts.TextToSpeech;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.example.androidmessenger.MediaViewerActivity;
import com.example.androidmessenger.R;
import com.example.androidmessenger.utils.MediaUtil;
import com.example.androidmessenger.utils.UserNames;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.example.androidmessenger.dictionary.DictionaryUtil;
import com.example.androidmessenger.translate.TranslationHelper;
import com.example.androidmessenger.utils.ServerClock;
import com.google.firebase.auth.FirebaseAuth;

import java.io.IOException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class MessagesAdapter extends RecyclerView.Adapter<MessagesAdapter.MessageViewHolder> {

    public interface OnMessageActionListener {
        void onMessageLongClick(Message message);
    }

    /**
     * Состояние перевода одного сообщения. Хранится в адаптере по id сообщения, а не в Message:
     * при каждом новом сообщении ChatActivity пересоздаёт все объекты Message,
     * и перевод бы пропадал.
     */
    private static class TranslationState {
        boolean checking;      // язык определяется
        boolean checked;       // язык уже определён
        boolean needed;        // сообщение на чужом языке - показываем «Увидеть перевод»
        boolean loading;       // перевод выполняется
        boolean expanded;      // сейчас показан перевод (а не оригинал)
        String sourceLang;
        String translation;
    }

    // Цвета имён авторов в группе: у каждого участника свой, по uid
    private static final int[] NAME_COLORS = {
            0xFFE57373, 0xFFF06292, 0xFFBA68C8, 0xFF7986CB,
            0xFF4FC3F7, 0xFF4DB6AC, 0xFFFFB74D, 0xFFA1887F
    };

    // Метка для частичного обновления строки голосового (полоса и время), без перерисовки всего сообщения
    private static final Object PAYLOAD_VOICE = new Object();

    private final List<Message> messages;
    private final Map<String, TranslationState> states = new HashMap<>();
    private OnMessageActionListener actionListener;
    private boolean autoTranslate;   // автоперевод включён для этого чата
    private boolean groupMode;       // групповой чат: над чужими сообщениями показываем имя автора
    private RecyclerView recyclerView;

    // Голосовые, у которых развёрнут текст ("Показать текст")
    private final Set<String> expandedVoice = new HashSet<>();

    // Озвучка текста и перевода (встроенный синтез речи Android)
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private String[] pendingSpeech;   // что сказать, как только синтезатор запустится

    // Воспроизведение голосовых: одновременно играет не больше одного
    private MediaPlayer player;
    private String playingId;        // id сообщения, которое сейчас играет (или загружается)
    private boolean playerReady;     // плеер подготовлен, можно читать позицию
    private final Handler ticker = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (player == null || playingId == null) return;
            int position = positionOf(playingId);
            if (position < 0) {      // сообщение удалили, пока оно играло
                stopVoice();
                return;
            }
            notifyItemChanged(position, PAYLOAD_VOICE);
            ticker.postDelayed(this, 250);
        }
    };

    public void setOnMessageActionListener(OnMessageActionListener listener) {
        this.actionListener = listener;
    }

    public void setGroupMode(boolean groupMode) {
        this.groupMode = groupMode;
        notifyDataSetChanged();
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onAttachedToRecyclerView(recyclerView);
        this.recyclerView = recyclerView;
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        super.onDetachedFromRecyclerView(recyclerView);
        this.recyclerView = null;
    }

    public MessagesAdapter(List<Message> messages) {
        this.messages = messages;
    }

    /**
     * Автоперевод чата. Включили: все чужие сообщения на иностранном языке переводятся сами.
     * Выключили: везде снова показывается оригинал (кнопка «Увидеть перевод» остаётся).
     */
    public void setAutoTranslate(boolean on) {
        autoTranslate = on;
        for (Message m : messages) {
            TranslationState st = states.get(m.getId());
            if (st == null || !st.needed) continue;
            String text = translatableText(m);
            if (text == null) continue;   // у вложений без текста переводить нечего
            if (isMine(m)) continue;   // свои сообщения сами не переводим, только по нажатию
            if (on) {
                if (st.translation == null) {
                    startTranslation(m.getId(), text, st, null);
                } else {
                    st.expanded = true;
                }
            } else {
                st.expanded = false;
            }
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public MessageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(viewType, parent, false);
        return new MessageViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull MessageViewHolder holder, int position,
                                 @NonNull List<Object> payloads) {
        // Меняется только полоса воспроизведения голосового - остальное не трогаем
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_VOICE)) {
            bindVoice(holder, messages.get(position));
            return;
        }
        super.onBindViewHolder(holder, position, payloads);
    }

    @Override
    public void onBindViewHolder(@NonNull MessageViewHolder holder, int position) {
        Message message = messages.get(position);
        holder.message_tv.setText(message.getText());

        // Служебная запись ("Аня вышла из группы"): только текст по центру и, при смене дня, плашка с датой
        if (Message.TYPE_SYSTEM.equals(message.getType())) {
            bindDateHeader(holder, position);
            holder.itemView.setOnLongClickListener(null);
            return;
        }

        holder.dateTv.setText(timeOf(message.getDate()));
        bindSender(holder, message);
        bindAttachment(holder, message);
        bindDateHeader(holder, position);

        View.OnLongClickListener longClick = v -> {
            if (actionListener != null) {
                actionListener.onMessageLongClick(message);
            }
            return true;
        };
        holder.itemView.setOnLongClickListener(longClick);
        // Вложения сами ловят нажатия, поэтому долгое нажатие на них нужно подключить отдельно
        holder.mediaContainer.setOnLongClickListener(longClick);
        holder.fileContainer.setOnLongClickListener(longClick);
        holder.voiceContainer.setOnLongClickListener(longClick);
        holder.voicePlayBtn.setOnLongClickListener(longClick);

        bindTranslation(holder, message);
    }

    // Плашка с датой над первым сообщением каждого дня
    private void bindDateHeader(MessageViewHolder holder, int position) {
        String day = dayOf(messages.get(position).getDate());
        boolean newDay = !day.isEmpty()
                && (position == 0 || !day.equals(dayOf(messages.get(position - 1).getDate())));
        holder.dateHeaderTv.setVisibility(newDay ? View.VISIBLE : View.GONE);
        if (newDay) {
            holder.dateHeaderTv.setText(dayLabel(day));
        }
    }

    // ---------- автор (в группе) ----------

    private void bindSender(MessageViewHolder holder, Message message) {
        if (holder.senderTv == null) return;   // у своих сообщений имени нет
        if (!groupMode || isMine(message)) {
            holder.senderTv.setVisibility(View.GONE);
            return;
        }
        String ownerId = message.getOwnerId();
        String name = UserNames.cached(ownerId);
        if (name == null) {
            holder.senderTv.setText("…");
            UserNames.get(ownerId, loaded -> notifyDataSetChanged());
        } else {
            holder.senderTv.setText(name);
        }
        holder.senderTv.setTextColor(NAME_COLORS[(ownerId.hashCode() & 0x7fffffff) % NAME_COLORS.length]);
        holder.senderTv.setVisibility(View.VISIBLE);
    }

    // ---------- вложения ----------

    private void bindAttachment(MessageViewHolder holder, Message message) {
        String type = message.getType();
        boolean image = Message.TYPE_IMAGE.equals(type);
        boolean video = Message.TYPE_VIDEO.equals(type);
        boolean file = Message.TYPE_FILE.equals(type);
        boolean voice = Message.TYPE_VOICE.equals(type);
        Context context = holder.itemView.getContext();

        // Для вложений текст сообщения - только подпись для списка чатов, в самом чате он не нужен
        holder.message_tv.setVisibility(message.isText() ? View.VISIBLE : View.GONE);
        holder.mediaContainer.setVisibility(image || video ? View.VISIBLE : View.GONE);
        holder.fileContainer.setVisibility(file ? View.VISIBLE : View.GONE);
        holder.voiceContainer.setVisibility(voice ? View.VISIBLE : View.GONE);

        String url = message.getMediaUrl();

        if (image || video) {
            holder.videoPlayIv.setVisibility(video ? View.VISIBLE : View.GONE);
            String shown = video ? MediaUtil.videoThumb(url) : url;
            Glide.with(context)
                    .load(shown)
                    .transform(new CenterCrop(), new RoundedCorners(dp(context, 12)))
                    .placeholder(R.drawable.media_placeholder_bg)
                    .error(R.drawable.media_placeholder_bg)
                    .into(holder.mediaIv);
            holder.mediaContainer.setOnClickListener(v -> {
                if (url == null) return;
                Intent intent = new Intent(v.getContext(), MediaViewerActivity.class);
                intent.putExtra(MediaViewerActivity.EXTRA_URL, url);
                intent.putExtra(MediaViewerActivity.EXTRA_TYPE, type);
                v.getContext().startActivity(intent);
            });
        }

        if (file) {
            String name = message.getFileName();
            holder.fileNameTv.setText(name != null ? name : "Файл");
            holder.fileSizeTv.setText(message.getFileSize() > 0
                    ? MediaUtil.formatSize(message.getFileSize()) : "");
            holder.fileContainer.setOnClickListener(v -> {
                if (url == null) return;
                try {
                    v.getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(v.getContext(), "Не удалось открыть файл", Toast.LENGTH_SHORT).show();
                }
            });
        }

        if (voice) {
            holder.voicePlayBtn.setOnClickListener(v -> onVoiceClick(message));
            holder.voiceSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser && player != null && playerReady
                            && message.getId().equals(playingId)) {
                        try {
                            player.seekTo(progress);
                        } catch (IllegalStateException ignored) {
                        }
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                }
            });
            bindVoice(holder, message);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    // ---------- голосовые ----------

    private void bindVoice(MessageViewHolder holder, Message message) {
        boolean current = player != null && message.getId().equals(playingId);
        boolean ready = current && playerReady;
        int position = 0;
        int total = (int) message.getDuration();
        if (ready) {
            try {
                position = player.getCurrentPosition();
                total = player.getDuration();
            } catch (IllegalStateException ignored) {
            }
        }
        if (total <= 0) total = 1;

        boolean playing = current && (!playerReady || player.isPlaying());   // пока грузится, тоже "играет"
        holder.voicePlayBtn.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        holder.voiceSeek.setMax(total);
        holder.voiceSeek.setProgress(Math.min(position, total));
        holder.voiceTimeTv.setText(MediaUtil.formatDuration(ready ? position : message.getDuration()));
    }

    private void onVoiceClick(Message message) {
        String id = message.getId();
        stopSpeaking();   // голосовое не должно звучать поверх озвучки текста

        // Нажали на то же сообщение: пауза или продолжение
        if (player != null && id.equals(playingId)) {
            if (playerReady) {
                if (player.isPlaying()) {
                    player.pause();
                    ticker.removeCallbacks(tick);
                } else {
                    player.start();
                    ticker.post(tick);
                }
            }
            refreshVoice(id);
            return;
        }

        stopVoice();   // другое сообщение играло - выключаем его
        if (message.getMediaUrl() == null) return;

        playingId = id;
        playerReady = false;
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build());
            mp.setDataSource(message.getMediaUrl());
            mp.setOnPreparedListener(prepared -> {
                if (player != prepared) return;
                playerReady = true;
                prepared.start();
                ticker.post(tick);
                refreshVoice(id);
            });
            mp.setOnCompletionListener(done -> {
                if (player == done) stopVoice();
            });
            mp.setOnErrorListener((failed, what, extra) -> {
                if (player == failed) {
                    Context context = recyclerView != null ? recyclerView.getContext() : null;
                    stopVoice();
                    if (context != null) {
                        Toast.makeText(context, "Не удалось воспроизвести голосовое",
                                Toast.LENGTH_SHORT).show();
                    }
                }
                return true;
            });
            mp.prepareAsync();
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException e) {
            stopVoice();
            return;
        }
        refreshVoice(id);
    }

    // Останавливает и освобождает плеер. Вызывается и из ChatActivity, когда экран закрывается
    public void stopVoice() {
        ticker.removeCallbacks(tick);
        String old = playingId;
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
        playingId = null;
        playerReady = false;
        if (old != null) refreshVoice(old);
    }

    private void refreshVoice(String id) {
        int position = positionOf(id);
        if (position >= 0) notifyItemChanged(position, PAYLOAD_VOICE);
    }

    // ---------- озвучка текста ----------

    private void speak(Context context, String text, String langTag) {
        if (text == null || text.isEmpty()) return;
        stopVoice();   // не говорим поверх голосового

        if (tts == null) {
            Context app = context.getApplicationContext();
            pendingSpeech = new String[]{text, langTag};
            tts = new TextToSpeech(app, status -> {
                if (status == TextToSpeech.SUCCESS) {
                    ttsReady = true;
                    String[] pending = pendingSpeech;
                    pendingSpeech = null;
                    if (pending != null && tts != null) speakNow(app, pending[0], pending[1]);
                } else {
                    tts = null;
                    Toast.makeText(app, "Не удалось запустить синтез речи. Проверьте, что в настройках телефона (Синтез речи) выбран движок, например «Синтез речи Google»", Toast.LENGTH_LONG).show();
                }
            });
            return;
        }
        if (ttsReady) speakNow(context, text, langTag);
    }

    private void speakNow(Context context, String text, String langTag) {
        int result = tts.setLanguage(Locale.forLanguageTag(langTag != null ? langTag : "en"));
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Toast.makeText(context, "На телефоне нет голоса для этого языка. "
                    + "Его можно добавить в настройках телефона: Синтез речи", Toast.LENGTH_LONG).show();
            return;
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "message");
    }

    public void stopSpeaking() {
        if (tts != null) tts.stop();
    }

    // Освобождает проигрыватель голосовых и синтезатор речи: вызывается, когда экран чата закрывается
    public void shutdown() {
        stopVoice();
        pendingSpeech = null;
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
            ttsReady = false;
        }
    }

    private int positionOf(String id) {
        for (int i = 0; i < messages.size(); i++) {
            if (Objects.equals(messages.get(i).getId(), id)) return i;
        }
        return -1;
    }

    // ---------- перевод ----------

    // Текст, который можно перевести: у сообщения - его текст, у голосового - распознанная речь
    private static String translatableText(Message message) {
        if (message.isText()) return message.getText();
        if (Message.TYPE_VOICE.equals(message.getType())) return message.getTranscript();
        return null;
    }

    private Message findMessage(String id) {
        int position = positionOf(id);
        return position >= 0 ? messages.get(position) : null;
    }

    private void bindTranslation(MessageViewHolder holder, Message message) {
        boolean voice = Message.TYPE_VOICE.equals(message.getType());
        String text = translatableText(message);
        boolean hasText = text != null && !text.trim().isEmpty();
        holder.speakActionTv.setVisibility(View.GONE);
        holder.voiceTextToggleTv.setVisibility(View.GONE);   // строка могла раньше показывать голосовое

        // Голосовое: под ним ссылка "Показать текст", текст появляется только по нажатию
        boolean voiceOpen = true;
        if (voice) {
            final String id = message.getId();
            voiceOpen = hasText && expandedVoice.contains(id);
            holder.voiceTextToggleTv.setVisibility(hasText ? View.VISIBLE : View.GONE);
            holder.voiceTextToggleTv.setText(voiceOpen ? "Скрыть текст" : "Показать текст");
            holder.voiceTextToggleTv.setOnClickListener(v -> {
                if (!expandedVoice.remove(id)) expandedVoice.add(id);
                refreshItem(id);
            });
            holder.message_tv.setVisibility(voiceOpen ? View.VISIBLE : View.GONE);
            if (hasText) holder.message_tv.setText(text);
        }

        // Подписи вложений ("📷 Фото") не переводим и язык у них не определяем
        if (!hasText) {
            holder.actionsRow.setVisibility(View.GONE);
            return;
        }
        TranslationState st = states.get(message.getId());
        if (st == null) {
            st = new TranslationState();
            states.put(message.getId(), st);
        }

        // Первый раз видим это сообщение: определяем язык, и если он чужой, под текстом появится ссылка
        if (!st.checked && !st.checking) {
            final String id = message.getId();
            final boolean mine = isMine(message);
            final TranslationState checkedState = st;
            if (voice && message.getTranscriptLang() != null) {
                // У голосового язык известен точно: его выбрал отправитель при записи, угадывать не нужно
                String lang = message.getTranscriptLang();
                st.checked = true;
                st.sourceLang = lang;
                st.needed = TranslateLanguage.fromLanguageTag(lang) != null
                        && !lang.equals(TranslationHelper.targetLanguage());
                if (st.needed && autoTranslate && !mine) {
                    // нельзя менять список прямо во время отрисовки: запускаем сразу после неё
                    holder.itemView.post(() -> startTranslation(id, text, checkedState, null));
                }
            } else {
                st.checking = true;
                TranslationHelper.detectLanguage(text, source -> {
                    checkedState.checking = false;
                    checkedState.checked = true;
                    checkedState.needed = source != null;
                    checkedState.sourceLang = source;
                    if (source != null && autoTranslate && !mine) {
                        startTranslation(id, text, checkedState, null);   // автоперевод: без нажатия
                    } else {
                        refreshItem(id);
                    }
                });
            }
        }

        // Голосовое с закрытым текстом: перевод готовим (если включён автоперевод), но не показываем
        if (!st.needed || (voice && !voiceOpen)) {
            holder.actionsRow.setVisibility(View.GONE);
            return;
        }

        holder.actionsRow.setVisibility(View.VISIBLE);

        boolean showTranslation = st.expanded && st.translation != null;

        // Само сообщение подменяется: перевод вместо оригинала и наоборот
        holder.message_tv.setText(showTranslation ? st.translation : text);

        if (st.loading) {
            holder.translateActionTv.setText("Перевожу…");
        } else if (showTranslation) {
            holder.translateActionTv.setText("Показать оригинал");
        } else {
            holder.translateActionTv.setText("Увидеть перевод");
        }
        holder.addToDictTv.setVisibility(showTranslation ? View.VISIBLE : View.GONE);

        // Озвучка того, что сейчас на экране: перевод читается на вашем языке, оригинал - на языке автора
        final String spokenText = showTranslation ? st.translation : text;
        final String spokenLang = showTranslation ? TranslationHelper.targetLanguage() : st.sourceLang;
        holder.speakActionTv.setVisibility(View.VISIBLE);
        holder.speakActionTv.setOnClickListener(v -> speak(v.getContext(), spokenText, spokenLang));

        final TranslationState state = st;
        holder.translateActionTv.setOnClickListener(v -> onTranslateClick(v, message, state));
        holder.addToDictTv.setOnClickListener(v ->
                DictionaryUtil.add(text, state.translation, state.sourceLang, success ->
                        Toast.makeText(v.getContext(),
                                success ? "Добавлено в словарь" : "Не удалось добавить",
                                Toast.LENGTH_SHORT).show()));
    }

    private void onTranslateClick(View anchor, Message message, TranslationState st) {
        if (st.loading) return;

        // Перевод уже есть - просто показываем или прячем, второй раз не переводим
        if (st.translation != null) {
            st.expanded = !st.expanded;
            refreshItem(message.getId());
            return;
        }
        startTranslation(message.getId(), translatableText(message), st, anchor.getContext());
    }

    // errorContext == null: перевод запущен автоматически, об ошибке молчим
    private void startTranslation(String id, String text, TranslationState st, Context errorContext) {
        if (st.loading) return;
        st.loading = true;
        refreshItem(id);

        TranslationHelper.translateText(text, st.sourceLang, TranslationHelper.targetLanguage(),
                new TranslationHelper.Callback() {
                    @Override
                    public void onSuccess(String sourceLang, String targetLang, String translation) {
                        st.loading = false;
                        st.translation = translation;
                        st.expanded = true;
                        // Перевод голосового готов: раскрываем его текст, чтобы перевод было видно
                        Message translated = findMessage(id);
                        if (translated != null && Message.TYPE_VOICE.equals(translated.getType())) {
                            expandedVoice.add(id);
                        }
                        refreshItem(id);
                    }

                    @Override
                    public void onError(String error) {
                        st.loading = false;
                        refreshItem(id);
                        if (errorContext != null) {
                            Toast.makeText(errorContext, error, Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    // Перерисовываем только одно сообщение, а не весь список
    private void refreshItem(String id) {
        for (int i = 0; i < messages.size(); i++) {
            if (Objects.equals(messages.get(i).getId(), id)) {
                notifyItemChanged(i);
                return;
            }
        }
    }

    // ---------- дата и время ----------
    // Дата сообщения хранится строкой "dd.MM.yyyy HH:mm"

    private static String dayOf(String date) {
        return date != null && date.length() >= 10 ? date.substring(0, 10) : "";
    }

    private static String timeOf(String date) {
        return date != null && date.length() > 11 ? date.substring(11) : (date == null ? "" : date);
    }

    // "Сегодня", "Вчера", "24 ноября" или "24 ноября 2025"
    private static String dayLabel(String day) {
        try {
            SimpleDateFormat full = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
            long now = ServerClock.now();
            if (day.equals(full.format(new Date(now)))) return "Сегодня";
            if (day.equals(full.format(new Date(now - 24L * 60 * 60 * 1000)))) return "Вчера";

            Date parsed = full.parse(day);
            if (parsed == null) return day;
            Calendar a = Calendar.getInstance();
            a.setTime(parsed);
            Calendar b = Calendar.getInstance();
            b.setTimeInMillis(now);
            String pattern = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) ? "d MMMM" : "d MMMM yyyy";
            return new SimpleDateFormat(pattern, Locale.getDefault()).format(parsed);
        } catch (ParseException e) {
            return day;
        }
    }

    private static boolean isMine(Message message) {
        return message.getOwnerId().equals(
                Objects.requireNonNull(FirebaseAuth.getInstance().getCurrentUser()).getUid());
    }

    @Override
    public int getItemCount() {
        return messages.size();
    }

    @Override
    public int getItemViewType(int position) {
        if (Message.TYPE_SYSTEM.equals(messages.get(position).getType())) {
            return R.layout.message_system_rv_item;
        }
        if (isMine(messages.get(position))) {
            return R.layout.message_from_curr_rv_item;
        } else {
            return R.layout.message_rv_item;
        }
    }

    static class MessageViewHolder extends RecyclerView.ViewHolder {
        TextView message_tv, dateTv, dateHeaderTv;
        View actionsRow;
        TextView translateActionTv, addToDictTv;

        TextView senderTv;                         // есть только у входящих сообщений
        View mediaContainer, fileContainer, voiceContainer;
        ImageView mediaIv, videoPlayIv, voicePlayBtn;
        TextView fileNameTv, fileSizeTv, voiceTimeTv;
        SeekBar voiceSeek;
        TextView voiceTextToggleTv, speakActionTv;

        public MessageViewHolder(@NonNull View itemView) {
            super(itemView);
            message_tv = itemView.findViewById(R.id.message_tv);
            dateTv = itemView.findViewById(R.id.message_date_tv);
            dateHeaderTv = itemView.findViewById(R.id.date_header_tv);
            actionsRow = itemView.findViewById(R.id.translation_actions);
            translateActionTv = itemView.findViewById(R.id.translate_action_tv);
            addToDictTv = itemView.findViewById(R.id.add_to_dict_tv);

            senderTv = itemView.findViewById(R.id.sender_tv);
            mediaContainer = itemView.findViewById(R.id.media_container);
            fileContainer = itemView.findViewById(R.id.file_container);
            voiceContainer = itemView.findViewById(R.id.voice_container);
            mediaIv = itemView.findViewById(R.id.media_iv);
            videoPlayIv = itemView.findViewById(R.id.video_play_iv);
            voicePlayBtn = itemView.findViewById(R.id.voice_play_btn);
            fileNameTv = itemView.findViewById(R.id.file_name_tv);
            fileSizeTv = itemView.findViewById(R.id.file_size_tv);
            voiceTimeTv = itemView.findViewById(R.id.voice_time_tv);
            voiceSeek = itemView.findViewById(R.id.voice_seek);
            voiceTextToggleTv = itemView.findViewById(R.id.voice_text_toggle_tv);
            speakActionTv = itemView.findViewById(R.id.speak_action_tv);
        }
    }
}
