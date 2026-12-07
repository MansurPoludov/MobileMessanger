package com.example.androidmessenger;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.example.androidmessenger.databinding.ActivityLoginBinding;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;

public class LoginActivity extends AppCompatActivity {


    private ActivityLoginBinding binding;
    private boolean passwordVisible = false;
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());


        binding.togglePassword.setOnClickListener(v -> {
            passwordVisible = !passwordVisible;
            if(passwordVisible){
                binding.passwordEt.setTransformationMethod(HideReturnsTransformationMethod.getInstance());
                binding.togglePassword.setImageResource(R.drawable.ic_eye_open);

            }
            else{
                binding.passwordEt.setTransformationMethod(PasswordTransformationMethod.getInstance());
                binding.togglePassword.setImageResource(R.drawable.ic_eye_closed);
            }
            // после смены метода курсор прыгает в начало, возвращаем в конец
            binding.passwordEt.setSelection(binding.passwordEt.getText().length());

        });


        binding.loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if(binding.emailEt.getText().toString().isEmpty() || binding.passwordEt.getText().toString().isEmpty()){
                    Toast.makeText(getApplicationContext(),"Fields cannot be empty", Toast.LENGTH_SHORT).show();
                }
                else{
                    FirebaseAuth.getInstance().signInWithEmailAndPassword(binding.emailEt.getText().toString() ,binding.passwordEt.getText().toString())
                            .addOnCompleteListener(new OnCompleteListener<AuthResult>() {
                                @Override
                                public void onComplete(@NonNull Task<AuthResult> task) {
                                    if(task.isSuccessful()){
                                        startActivity(new Intent(LoginActivity.this , MainActivity.class));
                                        finish();   // экран входа больше не нужен: "назад" не должно возвращать на него
                                    }
                                    else {
                                        Exception e = task.getException();
                                        if (e instanceof FirebaseAuthInvalidCredentialsException){
                                            Toast.makeText(LoginActivity.this, "Неверный логин или пароль", Toast.LENGTH_SHORT).show();
                                        }
                                        else {
                                            Toast.makeText(LoginActivity.this, "Ошибка входа. Проверьте интернет", Toast.LENGTH_SHORT).show();
                                        }
                                    }
                                }
                            });
                }
            }
        });

        binding.goToRegisterActivityTv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(LoginActivity.this, RegisterActivity.class));
            }
        });










    }
}