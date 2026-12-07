package com.example.androidmessenger.users;

public class User {
    public String uid, username, profileImage;

    public User( String uid, String profileImage, String username) {
        this.uid = uid;
        this.profileImage = profileImage;
        this.username = username;
    }
}
