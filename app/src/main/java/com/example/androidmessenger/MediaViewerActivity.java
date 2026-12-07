package com.example.androidmessenger;

import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.MediaController;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.example.androidmessenger.databinding.ActivityMediaViewerBinding;
import com.example.androidmessenger.message.Message;

/**
 * Просмотр картинки или видео из чата на весь экран.
 */
public class MediaViewerActivity extends AppCompatActivity {

    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TYPE = "type";

    private ActivityMediaViewerBinding binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        binding = ActivityMediaViewerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Кнопка закрытия опускается ниже статус-бара
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            ViewGroup.MarginLayoutParams lp =
                    (ViewGroup.MarginLayoutParams) binding.viewerClose.getLayoutParams();
            lp.topMargin = bars.top + 8;
            lp.leftMargin = bars.left + 8;
            binding.viewerClose.setLayoutParams(lp);
            return insets;
        });
        binding.viewerClose.setOnClickListener(v -> finish());

        String url = getIntent().getStringExtra(EXTRA_URL);
        String type = getIntent().getStringExtra(EXTRA_TYPE);
        if (url == null) {
            finish();
            return;
        }

        if (Message.TYPE_VIDEO.equals(type)) {
            showVideo(url);
        } else {
            showImage(url);
        }
    }

    private void showImage(String url) {
        binding.viewerImage.setVisibility(View.VISIBLE);
        Glide.with(this)
                .load(url)
                .fitCenter()
                .listener(new RequestListener<Drawable>() {
                    @Override
                    public boolean onLoadFailed(@Nullable GlideException e, Object model,
                                                Target<Drawable> target, boolean isFirstResource) {
                        binding.viewerProgress.setVisibility(View.GONE);
                        Toast.makeText(MediaViewerActivity.this, "Не удалось загрузить фото",
                                Toast.LENGTH_SHORT).show();
                        return false;
                    }

                    @Override
                    public boolean onResourceReady(Drawable resource, Object model,
                                                   Target<Drawable> target, DataSource dataSource,
                                                   boolean isFirstResource) {
                        binding.viewerProgress.setVisibility(View.GONE);
                        return false;
                    }
                })
                .into(binding.viewerImage);
    }

    private void showVideo(String url) {
        binding.viewerVideo.setVisibility(View.VISIBLE);
        MediaController controller = new MediaController(this);
        controller.setAnchorView(binding.viewerVideo);
        binding.viewerVideo.setMediaController(controller);
        binding.viewerVideo.setOnPreparedListener(mp -> {
            binding.viewerProgress.setVisibility(View.GONE);
            binding.viewerVideo.start();
        });
        binding.viewerVideo.setOnErrorListener((mp, what, extra) -> {
            binding.viewerProgress.setVisibility(View.GONE);
            Toast.makeText(this, "Не удалось воспроизвести видео", Toast.LENGTH_SHORT).show();
            return true;
        });
        binding.viewerVideo.setVideoURI(Uri.parse(url));
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (binding != null && binding.viewerVideo.isPlaying()) {
            binding.viewerVideo.pause();
        }
    }
}
