package com.example.androidmessenger;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import com.example.androidmessenger.bottomnav.dictionary.DictionaryFragment;
import com.example.androidmessenger.bottomnav.tasks.TasksFragment;
import com.example.androidmessenger.tasks.TasksBadge;
import com.example.androidmessenger.bottomnav.chats.ChatsFragment;
import com.example.androidmessenger.bottomnav.new_chat.NewChatFragment;
import com.example.androidmessenger.bottomnav.profile.ProfileFragment;
import com.example.androidmessenger.databinding.ActivityMainBinding;
import com.example.androidmessenger.utils.PresenceUtil;
import com.google.firebase.auth.FirebaseAuth;
import com.example.androidmessenger.tasks.ReminderSync;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
    private ActivityMainBinding binding;

    // Экран создания группы: когда группа создана, показываем список чатов и открываем новую группу.
    // Запускается отсюда, а не из фрагмента: фрагменты здесь переиспользуются, а Activity живёт одну
    private final ActivityResultLauncher<Intent> createGroupLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent data = result.getData();
                if (result.getResultCode() != RESULT_OK || data == null) return;
                String chatId = data.getStringExtra("chatId");
                if (chatId == null) return;

                binding.bottomNav.setSelectedItemId(R.id.chats);   // список чатов перечитается и покажет группу
                Intent chat = new Intent(this, ChatActivity.class);
                chat.putExtra("chatId", chatId);
                chat.putExtra("chatName", data.getStringExtra("chatName"));
                startActivity(chat);
            });

    // Сюда возвращаются после вступления в группу, выхода из неё или удаления из неё:
    // показываем вкладку "Чаты" и перечитываем список, чтобы он не показывал лишнего
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!intent.getBooleanExtra("open_chats", false)) return;
        if (binding.bottomNav.getSelectedItemId() == R.id.chats) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.fragment_container, new com.example.androidmessenger.bottomnav.chats.ChatsFragment())
                    .commit();
        } else {
            binding.bottomNav.setSelectedItemId(R.id.chats);
        }
    }

    // Вызывается из вкладки "Новый чат"
    public void openCreateGroup() {
        createGroupLauncher.launch(new Intent(this, CreateGroupActivity.class));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        EdgeToEdge.enable(this);
        setContentView(binding.getRoot());
        com.example.androidmessenger.utils.UserLocale.publish();   // язык и часовой пояс для профиля

        if (FirebaseAuth.getInstance().getCurrentUser()==null){
            startActivity(new Intent(MainActivity.this,LoginActivity.class));
            finish();   // закрываем этот экран, чтобы "назад" со страницы входа не вело в пустой экран
            return;


        }



        getSupportFragmentManager().beginTransaction().replace(binding.fragmentContainer.getId(), new ChatsFragment()).commit();
       binding.bottomNav.setSelectedItemId(R.id.chats);

        Map<Integer, Fragment> fragmentMap = new HashMap<>();
        fragmentMap.put(R.id.chats, new ChatsFragment());
        fragmentMap.put(R.id.new_chat, new NewChatFragment());
        fragmentMap.put(R.id.tasks, new TasksFragment());
        fragmentMap.put(R.id.dictionary, new DictionaryFragment());
        fragmentMap.put(R.id.profile, new ProfileFragment());
        binding.bottomNav.setOnItemSelectedListener(item ->{
                    Fragment fragment = fragmentMap.get(item.getItemId());
                    getSupportFragmentManager().beginTransaction().replace(binding.fragmentContainer.getId(), fragment).commit();
                    return true;

                }
                );


        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        ReminderSync.attach(this);                    // напоминания о задачах
        TasksBadge.attach(this, binding.bottomNav);   // цифра на вкладке "Tasks"
    }


    @Override
    protected void onStart() {
        super.onStart();
        PresenceUtil.onActivityStarted();
    }

    @Override
    protected void onStop() {
        super.onStop();
        PresenceUtil.onActivityStopped();
    }
}