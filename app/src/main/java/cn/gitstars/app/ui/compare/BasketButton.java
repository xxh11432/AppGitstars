package cn.gitstars.app.ui.compare;

import android.content.res.ColorStateList;
import android.widget.Button;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;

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
        boolean primary = button.getId() == R.id.detailCompare;
        if (primary) button.setText(selected ? R.string.detail_selected : R.string.detail_compare);
        else button.setText(selected ? R.string.compare_pill_selected : R.string.compare_pill_add);
        int background = selected ? R.color.gs_ok_bg : primary ? R.color.gs_ink : R.color.gs_surface;
        int ink = selected ? R.color.gs_ok : primary ? R.color.gs_on_ink : R.color.gs_ink;
        button.setTextColor(context.getColor(ink));
        button.setBackgroundTintList(ColorStateList.valueOf(context.getColor(background)));
        button.setMinHeight(Math.round(48 * context.getResources().getDisplayMetrics().density));
        if (button instanceof MaterialButton pill) {
            pill.setCornerRadiusResource(R.dimen.gs_radius_pill);
            pill.setStrokeColorResource(selected ? R.color.gs_ok_border : R.color.gs_hair_strong);
            pill.setStrokeWidthResource(R.dimen.compare_stroke);
        }
        button.setContentDescription(context.getString(R.string.compare_action, name,
                context.getString(selected ? R.string.compare_added : R.string.compare_add)));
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
