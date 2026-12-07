package com.example.androidmessenger;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.example.androidmessenger.databinding.ActivityJoinGroupBinding;
import com.example.androidmessenger.utils.GroupUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;

/**
 * Вступление в группу по ссылке-приглашению. Открывается двумя способами: по ссылке
 * androidmessenger://join/КОД (когда на неё нажали) и со вкладки "Новый чат", куда ссылку или код вставили.
 */
public class JoinGroupActivity extends AppCompatActivity {

    public static final String EXTRA_CODE = "code";

    private ActivityJoinGroupBinding binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityJoinGroupBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        Uri data = getIntent().getData();
        String code = GroupUtil.parseCode(data != null
                ? data.toString() : getIntent().getStringExtra(EXTRA_CODE));
        if (code == null) {
            Toast.makeText(this, "Это не похоже на ссылку-приглашение", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (FirebaseAuth.getInstance().getCurrentUser() == null) {
            Toast.makeText(this, "Войдите в аккаунт и откройте ссылку ещё раз", Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        GroupUtil.lookupInvite(code, invite -> {
            if (isDestroyed()) return;
            binding.joinProgress.setVisibility(View.GONE);
            if (invite == null) {
                new MaterialAlertDialogBuilder(this)
                        .setTitle("Ссылка недействительна")
                        .setMessage("Возможно, администратор сбросил её или группа удалена.")
                        .setPositiveButton("Понятно", (d, w) -> finish())
                        .setOnCancelListener(d -> finish())
                        .show();
                return;
            }
            if (invite.alreadyMember) {   // уже в группе - просто открываем её
                openGroup(invite.chatId, invite.info.name);
                return;
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Вступить в группу?")
                    .setMessage("«" + invite.info.name + "»\n"
                            + GroupUtil.participantsText(invite.info.members.size()))
                    .setPositiveButton("Вступить", (d, w) -> join(invite.chatId, invite.info.name))
                    .setNegativeButton("Отмена", (d, w) -> finish())
                    .setOnCancelListener(d -> finish())
                    .show();
        });
    }

    private void join(String chatId, String name) {
        binding.joinProgress.setVisibility(View.VISIBLE);
        GroupUtil.join(chatId, ok -> {
            if (isDestroyed()) return;
            if (ok) {
                openGroup(chatId, name);
            } else {
                binding.joinProgress.setVisibility(View.GONE);
                Toast.makeText(this, "Не удалось вступить в группу", Toast.LENGTH_LONG).show();
                finish();
            }
        });
    }

    // Список чатов (обновлённый) и поверх него сама группа: "назад" ведёт к списку
    private void openGroup(String chatId, String name) {
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        main.putExtra("open_chats", true);

        Intent chat = new Intent(this, ChatActivity.class);
        chat.putExtra("chatId", chatId);
        chat.putExtra("chatName", name);

        startActivities(new Intent[]{main, chat});
        finish();
    }
}
