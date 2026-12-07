package com.example.androidmessenger.utils;

import com.example.androidmessenger.message.Message;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Всё, что можно делать с группой: добавлять и удалять участников, назначать админов,
 * выходить, переименовывать и работать со ссылкой-приглашением.
 *
 * Как устроена группа в базе:
 *   Chats/{id}/name, creator              - название и создатель (владелец)
 *   Chats/{id}/members/{uid} = true       - участники
 *   Chats/{id}/admins/{uid}  = true       - админы (у старых групп узла нет: тогда админ - создатель)
 *   Chats/{id}/inviteCode                 - код действующей ссылки-приглашения
 *   GroupInvites/{code} = id чата         - по этому узлу ссылка находит группу
 *
 * Про права: проверки "это может только админ" сделаны в приложении (экран просто не даёт нажать).
 * Чтобы их нельзя было обойти, их нужно продублировать в Firebase Rules.
 */
public class GroupUtil {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";
    private static final String LINK_PREFIX = "androidmessenger://join/";
    private static final String CODE_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int CODE_LENGTH = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    public interface Result {
        void done(boolean ok);
    }

    public interface CodeResult {
        void done(String code);   // null - не получилось
    }

    // Сводка о группе
    public static class Info {
        public String chatId;
        public String name;
        public String creator;
        public String inviteCode;
        public final Set<String> members = new LinkedHashSet<>();
        public final Set<String> admins = new LinkedHashSet<>();

        public boolean isAdmin(String uid) {
            return admins.contains(uid);
        }
    }

    public static class Invite {
        public String chatId;
        public Info info;
        public boolean alreadyMember;
    }

    // 1 участник, 2 участника, 5 участников
    public static String participantsText(int n) {
        int mod100 = n % 100;
        int mod10 = n % 10;
        String word;
        if (mod100 >= 11 && mod100 <= 14) word = "участников";
        else if (mod10 == 1) word = "участник";
        else if (mod10 >= 2 && mod10 <= 4) word = "участника";
        else word = "участников";
        return n + " " + word;
    }

    private static DatabaseReference root() {
        return FirebaseDatabase.getInstance(DB_URL).getReference();
    }

    private static String myUid() {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        return me != null ? me.getUid() : null;
    }

    // ---------------------------------------------------------------------------------------
    // Чтение
    // ---------------------------------------------------------------------------------------

    /**
     * Читает название, участников, админов и код ссылки. Сообщения не скачиваются:
     * целый узел чата тянул бы всю переписку. cb получает null, если группу прочитать не удалось.
     */
    public static void readInfo(String chatId, Consumer<Info> cb) {
        DatabaseReference chat = root().child("Chats").child(chatId);
        Info info = new Info();
        info.chatId = chatId;
        int[] left = {5};
        boolean[] failed = {false};

        Runnable finish = () -> {
            left[0]--;
            if (left[0] > 0) return;
            if (failed[0] || info.name == null) {
                cb.accept(null);
                return;
            }
            // У старых групп узла admins нет: админом считается создатель
            if (info.admins.isEmpty() && info.creator != null && info.members.contains(info.creator)) {
                info.admins.add(info.creator);
            }
            cb.accept(info);
        };

        chat.child("name").get().addOnCompleteListener(t -> {
            if (t.isSuccessful()) info.name = t.getResult().getValue(String.class); else failed[0] = true;
            finish.run();
        });
        chat.child("creator").get().addOnCompleteListener(t -> {
            if (t.isSuccessful()) info.creator = t.getResult().getValue(String.class); else failed[0] = true;
            finish.run();
        });
        chat.child("inviteCode").get().addOnCompleteListener(t -> {
            if (t.isSuccessful()) info.inviteCode = t.getResult().getValue(String.class); else failed[0] = true;
            finish.run();
        });
        chat.child("members").get().addOnCompleteListener(t -> {
            if (t.isSuccessful()) {
                for (DataSnapshot m : t.getResult().getChildren()) {
                    if (m.getKey() != null) info.members.add(m.getKey());
                }
            } else {
                failed[0] = true;
            }
            finish.run();
        });
        chat.child("admins").get().addOnCompleteListener(t -> {
            if (t.isSuccessful()) {
                for (DataSnapshot a : t.getResult().getChildren()) {
                    if (a.getKey() != null) info.admins.add(a.getKey());
                }
            } else {
                failed[0] = true;
            }
            finish.run();
        });
    }

    // Имена в том же порядке, что и uid
    private static void namesOf(List<String> uids, Consumer<List<String>> cb) {
        String[] names = new String[uids.size()];
        if (uids.isEmpty()) {
            cb.accept(new ArrayList<>());
            return;
        }
        int[] left = {uids.size()};
        for (int i = 0; i < uids.size(); i++) {
            int index = i;
            UserNames.get(uids.get(i), name -> {
                names[index] = name;
                left[0]--;
                if (left[0] == 0) {
                    List<String> result = new ArrayList<>();
                    for (String n : names) result.add(n);
                    cb.accept(result);
                }
            });
        }
    }

    private static String joinNames(List<String> names) {
        StringBuilder sb = new StringBuilder();
        for (String n : names) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(n);
        }
        return sb.toString();
    }

    // Служебная запись в переписке ("Аня вышла из группы"), добавляется в тот же атомарный update
    private static void addSystemMessage(Map<String, Object> updates, String chatId, String text) {
        String uid = myUid();
        String key = root().child("Chats").child(chatId).child("messages").push().getKey();
        if (uid == null || key == null) return;
        Map<String, Object> message = new HashMap<>();
        message.put("text", text);
        message.put("ownerId", uid);
        message.put("date", new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
                .format(new Date(ServerClock.now())));
        message.put("time", ServerValue.TIMESTAMP);
        message.put("type", Message.TYPE_SYSTEM);
        updates.put("Chats/" + chatId + "/messages/" + key, message);
    }

    // ---------------------------------------------------------------------------------------
    // Участники
    // ---------------------------------------------------------------------------------------

    // Добавляет людей в группу напрямую
    public static void addMembers(String chatId, List<String> uids, Result cb) {
        root().child("Chats").child(chatId).child("members").get().addOnCompleteListener(t -> {
            if (!t.isSuccessful()) {
                cb.done(false);
                return;
            }
            List<String> toAdd = new ArrayList<>();
            for (String uid : uids) {
                if (!t.getResult().hasChild(uid) && !toAdd.contains(uid)) toAdd.add(uid);
            }
            if (toAdd.isEmpty()) {
                cb.done(true);
                return;
            }
            namesOf(toAdd, names -> {
                Map<String, Object> updates = new HashMap<>();
                for (String uid : toAdd) updates.put("Chats/" + chatId + "/members/" + uid, true);
                addSystemMessage(updates, chatId, names.size() == 1
                        ? names.get(0) + " добавлен(а) в группу"
                        : joinNames(names) + " добавлены в группу");
                root().updateChildren(updates).addOnCompleteListener(u -> {
                    if (!u.isSuccessful()) {
                        cb.done(false);
                        return;
                    }
                    // Теперь группа должна появиться в списке чатов у каждого нового участника
                    ChatUtil.addChatIdToUsers(toAdd, 0, chatId, ok -> cb.done(ok));
                });
            });
        });
    }

    // Удаляет человека из группы (делает админ)
    public static void removeMember(String chatId, String uid, Result cb) {
        namesOf(java.util.Collections.singletonList(uid), names -> {
            Map<String, Object> updates = new HashMap<>();
            String base = "Chats/" + chatId + "/";
            updates.put(base + "members/" + uid, null);
            updates.put(base + "admins/" + uid, null);
            updates.put(base + "unread/" + uid, null);
            updates.put(base + "hidden/" + uid, null);
            updates.put(base + "typing/" + uid, null);
            addSystemMessage(updates, chatId, names.get(0) + " удалён(а) из группы");
            root().updateChildren(updates).addOnCompleteListener(u -> {
                if (!u.isSuccessful()) {
                    cb.done(false);
                    return;
                }
                ChatUtil.removeChatIdFromUser(uid, chatId, ok -> cb.done(ok));
            });
        });
    }

    // Назначает или снимает админа. creator нужен, чтобы у старой группы закрепить и его права
    public static void setAdmin(String chatId, String uid, boolean admin, String creator, Result cb) {
        namesOf(java.util.Collections.singletonList(uid), names -> {
            Map<String, Object> updates = new HashMap<>();
            String base = "Chats/" + chatId + "/admins/";
            if (admin) {
                updates.put(base + uid, true);
                if (creator != null) updates.put(base + creator, true);
            } else {
                updates.put(base + uid, null);
            }
            addSystemMessage(updates, chatId, admin
                    ? names.get(0) + " назначен(а) админом"
                    : names.get(0) + " больше не админ");
            root().updateChildren(updates).addOnCompleteListener(u -> cb.done(u.isSuccessful()));
        });
    }

    public static void rename(String chatId, String newName, Result cb) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("Chats/" + chatId + "/name", newName);
        addSystemMessage(updates, chatId, "Название группы изменено на «" + newName + "»");
        root().updateChildren(updates).addOnCompleteListener(u -> cb.done(u.isSuccessful()));
    }

    /**
     * Выход из группы. Если выходит единственный админ, права переходят другому участнику,
     * а если выходит последний человек - группа удаляется целиком вместе со ссылкой.
     */
    public static void leaveGroup(String chatId, Result cb) {
        String me = myUid();
        if (me == null) {
            cb.done(false);
            return;
        }
        readInfo(chatId, info -> {
            if (info == null) {
                cb.done(false);
                return;
            }
            Set<String> remaining = new LinkedHashSet<>(info.members);
            remaining.remove(me);

            if (!info.members.contains(me)) {   // меня в группе уже нет - только убираем чат из списка
                ChatUtil.removeChatIdFromUser(me, chatId, ok -> cb.done(ok));
                return;
            }

            if (remaining.isEmpty()) {          // последний участник: удаляем группу
                Map<String, Object> updates = new HashMap<>();
                updates.put("Chats/" + chatId, null);
                if (info.inviteCode != null) updates.put("GroupInvites/" + info.inviteCode, null);
                root().updateChildren(updates).addOnCompleteListener(u -> {
                    if (!u.isSuccessful()) {
                        cb.done(false);
                        return;
                    }
                    ChatUtil.removeChatIdFromUser(me, chatId, ok -> cb.done(ok));
                });
                return;
            }

            Set<String> newAdmins = new LinkedHashSet<>(info.admins);
            newAdmins.remove(me);
            String promoted = null;
            if (newAdmins.isEmpty()) {          // я был единственным админом - передаём права
                promoted = remaining.iterator().next();
            }
            String promotedUid = promoted;

            List<String> who = new ArrayList<>();
            who.add(me);
            if (promotedUid != null) who.add(promotedUid);
            namesOf(who, names -> {
                Map<String, Object> updates = new HashMap<>();
                String base = "Chats/" + chatId + "/";
                updates.put(base + "members/" + me, null);
                updates.put(base + "admins/" + me, null);
                updates.put(base + "unread/" + me, null);
                updates.put(base + "hidden/" + me, null);
                updates.put(base + "typing/" + me, null);
                if (promotedUid != null) updates.put(base + "admins/" + promotedUid, true);
                addSystemMessage(updates, chatId, names.get(0) + " вышел(а) из группы");
                if (promotedUid != null) {
                    addSystemMessage(updates, chatId, names.get(1) + " назначен(а) админом");
                }
                root().updateChildren(updates).addOnCompleteListener(u -> {
                    if (!u.isSuccessful()) {
                        cb.done(false);
                        return;
                    }
                    ChatUtil.removeChatIdFromUser(me, chatId, ok -> cb.done(ok));
                });
            });
        });
    }

    // ---------------------------------------------------------------------------------------
    // Ссылка-приглашение
    // ---------------------------------------------------------------------------------------

    public static String linkFor(String code) {
        return LINK_PREFIX + code;
    }

    /**
     * Достаёт код из ссылки или из текста, который вставил человек
     * ("androidmessenger://join/abc123xyz0" или просто "abc123xyz0"). null - это не похоже на код.
     */
    public static String parseCode(String input) {
        if (input == null) return null;
        String text = input.trim();
        int query = text.indexOf('?');
        if (query >= 0) text = text.substring(0, query);
        while (text.endsWith("/")) text = text.substring(0, text.length() - 1);
        int slash = text.lastIndexOf('/');
        if (slash >= 0) text = text.substring(slash + 1);
        return text.matches("[A-Za-z0-9]{6,32}") ? text : null;
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    // Создаёт новую ссылку; прежняя (oldCode) перестаёт работать
    public static void createInvite(String chatId, String oldCode, CodeResult cb) {
        String code = randomCode();
        Map<String, Object> updates = new HashMap<>();
        updates.put("GroupInvites/" + code, chatId);
        updates.put("Chats/" + chatId + "/inviteCode", code);
        if (oldCode != null) updates.put("GroupInvites/" + oldCode, null);
        root().updateChildren(updates).addOnCompleteListener(u -> cb.done(u.isSuccessful() ? code : null));
    }

    // Что за группа скрывается за кодом. cb получает null, если ссылка недействительна или отозвана
    public static void lookupInvite(String code, Consumer<Invite> cb) {
        root().child("GroupInvites").child(code).get().addOnCompleteListener(t -> {
            String chatId = t.isSuccessful() ? t.getResult().getValue(String.class) : null;
            if (chatId == null) {
                cb.accept(null);
                return;
            }
            readInfo(chatId, info -> {
                // Код в самой группе должен совпадать: так отозванная ссылка точно не сработает
                if (info == null || !code.equals(info.inviteCode)) {
                    cb.accept(null);
                    return;
                }
                Invite invite = new Invite();
                invite.chatId = chatId;
                invite.info = info;
                invite.alreadyMember = info.members.contains(myUid());
                cb.accept(invite);
            });
        });
    }

    // Вступление по ссылке
    public static void join(String chatId, Result cb) {
        String me = myUid();
        if (me == null) {
            cb.done(false);
            return;
        }
        UserNames.get(me, myName -> {
            Map<String, Object> updates = new HashMap<>();
            updates.put("Chats/" + chatId + "/members/" + me, true);
            addSystemMessage(updates, chatId, myName + " вступил(а) в группу по ссылке");
            root().updateChildren(updates).addOnCompleteListener(u -> {
                if (!u.isSuccessful()) {
                    cb.done(false);
                    return;
                }
                ChatUtil.addChatIdToUser(me, chatId, ok -> cb.done(ok));
            });
        });
    }
}
