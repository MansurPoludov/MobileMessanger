package com.example.androidmessenger.utils;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.FirebaseDatabase;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Блокировка собеседника. Храним с двух сторон, чтобы каждый читал только свои узлы:
 *  - Blocked/{я}/{он}: я заблокировал его;
 *  - BlockedBy/{он}/{я}: он (в моём лице) заблокирован мной, то есть при чтении у него: "меня заблокировали".
 * Обе записи делаются одним запросом, так что рассинхрона не будет.
 */
public class BlockUtil {

    private static final String DB_URL =
            "https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app";

    public static void setBlocked(String otherUid, boolean block, Consumer<Boolean> done) {
        FirebaseUser me = FirebaseAuth.getInstance().getCurrentUser();
        if (me == null || otherUid == null) {
            if (done != null) done.accept(false);
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("Blocked/" + me.getUid() + "/" + otherUid, block ? true : null);
        updates.put("BlockedBy/" + otherUid + "/" + me.getUid(), block ? true : null);

        FirebaseDatabase.getInstance(DB_URL).getReference().updateChildren(updates)
                .addOnCompleteListener(t -> {
                    if (done != null) done.accept(t.isSuccessful());
                });
    }
}
