package cn.gitstars.app.ui.compare;

import android.widget.Button;
import android.widget.Toast;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.compare.CompareBasket;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.ui.Views;

public final class BasketButton {
    private BasketButton() {}

    public static void bind(Button button, long id, String name, Runnable added) {
        var context = button.getContext();
        var basket = GitStarsApp.from(context).accounts().basket();
        boolean valid = id > 0 && SafeLinks.validName(name);
        Views.show(button, valid);
        button.setOnClickListener(null);
        if (!valid) return;
        boolean selected = basket.contains(name);
        button.setText(selected ? R.string.compare_added : R.string.compare_add);
        button.setContentDescription(context.getString(R.string.compare_action, name, button.getText()));
        button.setEnabled(!selected);
        button.setOnClickListener(v -> {
            CompareBasket.Result result = basket.add(id, name);
            if (result == CompareBasket.Result.FULL) {
                Toast.makeText(context, R.string.compare_full, Toast.LENGTH_SHORT).show();
            } else if (result == CompareBasket.Result.ADDED) {
                if (added != null) added.run();
                Toast.makeText(context, context.getString(R.string.compare_count, basket.snapshot().size()),
                        Toast.LENGTH_SHORT).show();
            }
        });
    }
}
