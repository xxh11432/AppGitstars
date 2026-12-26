package cn.gitstars.app.ui.discover;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;

import java.text.NumberFormat;

import cn.gitstars.app.GitStarsApp;
import cn.gitstars.app.R;
import cn.gitstars.app.data.compare.CompareBasket;
import cn.gitstars.app.data.detail.SafeLinks;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.ui.Views;

import static cn.gitstars.app.network.Json.or;

/** Display conventions shared by ranked, unranked and featured repositories. */
public final class RepoPresentation {
    private RepoPresentation() {}

    static String name(Repo repo) {
        return or(repo.name(), repo.fullName().substring(repo.fullName().lastIndexOf('/') + 1));
    }

    static String owner(Repo repo) {
        return or(repo.owner(), repo.fullName().split("/", 2)[0]);
    }

    public static String skillKind(Context context, String kind) {
        return switch (kind) {
            case "skill_pack" -> context.getString(R.string.card_skill_pack);
            case "single_skill" -> context.getString(R.string.card_single_skill);
            case "mcp_server" -> context.getString(R.string.card_mcp);
            case "coding_harness" -> context.getString(R.string.card_harness);
            default -> kind;
        };
    }

    public static String stars(Integer count) {
        if (count == null) return "—";
        NumberFormat format = NumberFormat.getNumberInstance();
        format.setMaximumFractionDigits(1);
        if (count >= 1_000_000_000) return format.format(count / 1e9) + "B";
        if (count >= 1_000_000) return format.format(count / 1e6) + "M";
        if (count >= 10_000) return format.format(count / 1e3) + "k";
        return format.format(count);
    }

    static GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(radius);
        shape.setColor(color);
        return shape;
    }

    static void bindCompare(MaterialButton button, Repo repo, boolean hero) {
        Context context = button.getContext();
        String key = repo.fullName();
        boolean valid = repo.id() > 0 && SafeLinks.validName(key);
        Views.show(button, valid);
        button.setOnClickListener(null);
        if (!valid) return;
        CompareBasket basket = GitStarsApp.from(context).accounts().basket();
        boolean selected = basket.contains(key);
        button.setText(selected ? R.string.discover_selected : R.string.discover_select);
        button.setContentDescription(context.getString(R.string.compare_action, key,
                context.getString(selected ? R.string.discover_remove : R.string.compare_add)));
        int fill = hero ? (selected ? context.getColor(R.color.gs_hero_gold) : 0x1AFFFFFF)
                : context.getColor(selected ? R.color.gs_ink : R.color.gs_surface);
        int ink = hero ? (selected ? context.getColor(R.color.gs_hero_obsidian) : context.getColor(R.color.gs_hero_ink))
                : context.getColor(selected ? R.color.gs_on_ink : R.color.gs_ink);
        button.setBackgroundTintList(ColorStateList.valueOf(fill));
        button.setStrokeColor(ColorStateList.valueOf(selected ? Color.TRANSPARENT
                : hero ? 0x52FFFFFF : context.getColor(R.color.gs_hair_strong)));
        button.setTextColor(ink);
        button.setOnClickListener(v -> {
            if (basket.contains(key)) {
                basket.remove(key);
            } else if (basket.add(repo.id(), key) == CompareBasket.Result.FULL) {
                Toast.makeText(context, R.string.compare_full, Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(context, context.getString(R.string.compare_count, basket.snapshot().size()),
                    Toast.LENGTH_SHORT).show();
        });
    }
}
