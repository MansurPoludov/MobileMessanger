package com.example.androidmessenger.dictionary;

// Одна запись личного словаря: оригинал, перевод, язык оригинала и отметка "выучено"
public class DictionaryEntry {

    private final String id;
    private final String original;
    private final String translation;
    private final String lang;          // язык оригинала, например "en"
    private final boolean learned;
    private final long createdAt;

    public DictionaryEntry(String id, String original, String translation, String lang,
                           boolean learned, long createdAt) {
        this.id = id;
        this.original = original;
        this.translation = translation;
        this.lang = lang;
        this.learned = learned;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getOriginal() { return original; }
    public String getTranslation() { return translation; }
    public String getLang() { return lang; }
    public boolean isLearned() { return learned; }
    public long getCreatedAt() { return createdAt; }
}
