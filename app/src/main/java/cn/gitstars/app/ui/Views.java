package cn.gitstars.app.ui;

import android.app.Activity;
import android.content.res.Configuration;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.function.Consumer;

public final class Views {
    private Views() {}

    public static void content(Activity activity, View root) {
        WindowCompat.enableEdgeToEdge(activity.getWindow());
        var controller = WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView());
        int mode = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        controller.setAppearanceLightStatusBars(mode != Configuration.UI_MODE_NIGHT_YES);
        controller.setAppearanceLightNavigationBars(mode != Configuration.UI_MODE_NIGHT_YES);
        activity.setContentView(root);
        int left = root.getPaddingLeft(), top = root.getPaddingTop();
        int right = root.getPaddingRight(), bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(left + safe.left, top + safe.top, right + safe.right, bottom + safe.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    public static void watch(EditText input, Consumer<String> change) {
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { change.accept(s.toString()); }
        });
    }

    public static void show(View view, boolean visible) {
        int desired = visible ? View.VISIBLE : View.GONE;
        if (view.getVisibility() != desired) view.setVisibility(desired);
    }

    public static void text(EditText input, String value) {
        if (!input.getText().toString().equals(value)) {
            input.setText(value);
            input.setSelection(value.length());
        }
    }
}
