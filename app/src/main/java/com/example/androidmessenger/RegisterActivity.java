package com.example.androidmessenger;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.widget.EditText;
import android.widget.ImageView;
import com.google.firebase.auth.FirebaseAuthUserCollisionException;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.example.androidmessenger.databinding.ActivityRegisterBinding;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.FirebaseDatabase;

import java.util.HashMap;

public class RegisterActivity extends AppCompatActivity {
    private ActivityRegisterBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityRegisterBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setupPasswordToggle(binding.passwordEt, binding.togglePassword);
        setupPasswordToggle(binding.confirmPasswordEt, binding.toggleConfirmPassword);

        binding.signUpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if(binding.emailEt.getText().toString().isEmpty() || binding.usernameEt.getText().toString().isEmpty() || binding.passwordEt.getText().toString().isEmpty()
                        || binding.confirmPasswordEt.getText().toString().isEmpty()){
                    Toast.makeText(getApplicationContext(),"Fields cannot be empty", Toast.LENGTH_SHORT).show();
                } else if (!binding.passwordEt.getText().toString().equals(binding.confirmPasswordEt.getText().toString())) {
                    Toast.makeText(getApplicationContext(), "Пароли не совпадают", Toast.LENGTH_SHORT).show();
                    
                } else{
                    FirebaseAuth.getInstance().createUserWithEmailAndPassword(binding.emailEt.getText().toString(),  binding.passwordEt.getText().toString())
                            .addOnCompleteListener(new OnCompleteListener<AuthResult>() {
                                @Override
                                public void onComplete(@NonNull Task<AuthResult> task) {
                                   if(task.isSuccessful()){
                                       HashMap<String , String> userInfo = new HashMap<>();
                                       userInfo.put("email", binding.emailEt.getText().toString() );
                                       userInfo.put("username", binding.usernameEt.getText().toString());
                                       userInfo.put("profileImage", "");
                                       //Сохраняем пользователя в базе данных , кроме того указал явную ссылку на базу данных , так как у меня другой регион
                                       FirebaseDatabase.getInstance("https://androidmessenger-ae622-default-rtdb.europe-west1.firebasedatabase.app").getReference().child("Users").child(FirebaseAuth.getInstance().getCurrentUser().getUid())
                                               .setValue(userInfo).addOnSuccessListener(unused -> {
                                                   Toast.makeText(RegisterActivity.this, "Пользователь сохранен", Toast.LENGTH_SHORT).show();
                                               }).addOnFailureListener(e -> {

                                                   Toast.makeText(RegisterActivity.this, e.getMessage(), Toast.LENGTH_LONG).show();
                                               });
                                       // На экран входа переходим с очисткой стека: "назад" не вернёт на регистрацию
                                       Intent toLogin = new Intent(RegisterActivity.this, LoginActivity.class);
                                       toLogin.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                                       startActivity(toLogin);

                                   }
                                   else {
                                       Exception e = task.getException();
                                       if(e instanceof FirebaseAuthUserCollisionException){
                                           Toast.makeText(RegisterActivity.this, "Такой пароль уже существует", Toast.LENGTH_SHORT).show();
                                       }
                                       else {
                                           Toast.makeText(RegisterActivity.this,"Не удалось зарегистрироваться", Toast.LENGTH_SHORT).show();
                                       }
                                   }
                                }
                            });

                }
            }
        });

        binding.backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish(); // Закрываем текущую активность
            }
        });
    }

    private void setupPasswordToggle(EditText editText, ImageView toggle) {
        toggle.setOnClickListener(v -> {
            boolean isHidden = editText.getTransformationMethod() instanceof PasswordTransformationMethod;
            if (isHidden) {
                editText.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
                toggle.setImageResource(R.drawable.ic_eye_open);
            } else {
                editText.setTransformationMethod(PasswordTransformationMethod.getInstance());
                toggle.setImageResource(R.drawable.ic_eye_closed);
            }
            editText.setSelection(editText.getText().length());
        });
    }
}