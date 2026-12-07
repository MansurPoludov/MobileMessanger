package com.example.androidmessenger.message;

public class Message {

    // Тип сообщения. У обычных (и старых) сообщений поля "type" в базе нет - это текст
    public static final String TYPE_TEXT = "text";
    public static final String TYPE_IMAGE = "image";
    public static final String TYPE_VIDEO = "video";
    public static final String TYPE_FILE = "file";
    public static final String TYPE_VOICE = "voice";
    // Служебная запись в чате: "Аня вышла из группы". Показывается по центру, без пузыря
    public static final String TYPE_SYSTEM = "system";

    private String id, ownerId, text, date;

    private String type = TYPE_TEXT;
    private String mediaUrl;     // ссылка на файл в облаке (картинка, видео, документ, голосовое)
    private String fileName;     // исходное имя файла (для документов)
    private long fileSize;       // размер в байтах
    private long duration;       // длительность голосового в миллисекундах
    private String transcript;       // текст голосового (распознан на телефоне отправителя)
    private String transcriptLang;   // язык этого текста (код ML Kit: "ru", "en", ...)

    public Message(String id, String ownerId, String text, String date) {
        this.id = id;
        this.ownerId = ownerId;
        this.text = text;
        this.date = date;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public void setOwnerId(String ownerId) {
        this.ownerId = ownerId;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public String getDate() {
        return date;
    }

    public void setDate(String date) {
        this.date = date;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type != null ? type : TYPE_TEXT;
    }

    public boolean isText() {
        return TYPE_TEXT.equals(type);
    }

    public String getMediaUrl() {
        return mediaUrl;
    }

    public void setMediaUrl(String mediaUrl) {
        this.mediaUrl = mediaUrl;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
    }

    public String getTranscript() {
        return transcript;
    }

    public void setTranscript(String transcript) {
        this.transcript = transcript;
    }

    public String getTranscriptLang() {
        return transcriptLang;
    }

    public void setTranscriptLang(String transcriptLang) {
        this.transcriptLang = transcriptLang;
    }

    public long getDuration() {
        return duration;
    }

    public void setDuration(long duration) {
        this.duration = duration;
    }
}
