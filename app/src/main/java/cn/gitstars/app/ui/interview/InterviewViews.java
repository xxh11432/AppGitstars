package cn.gitstars.app.ui.interview;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import cn.gitstars.app.R;
import cn.gitstars.app.data.interview.InterviewQuestion;
import cn.gitstars.app.data.interview.Mastery;
import cn.gitstars.app.data.interview.QuestionProgress;
import cn.gitstars.app.databinding.ItemInterviewQuestionBinding;

import static cn.gitstars.app.ui.Views.show;

final class InterviewViews {
    private InterviewViews() {}
    private record Icon(int image, int background, int foreground) {}

    static void icon(ImageView view, String id) {
        Icon icon = switch (id) {
            case "java-hot" -> new Icon(R.drawable.iq_code, R.color.gs_navy_bg, R.color.gs_navy_fg);
            case "java-base" -> new Icon(R.drawable.iq_flame, R.color.gs_clay_bg, R.color.gs_clay_fg);
            case "java-col" -> new Icon(R.drawable.iq_layers, R.color.gs_clay_bg, R.color.gs_clay_fg);
            case "java-conc" -> new Icon(R.drawable.iq_branch, R.color.gs_slate_bg, R.color.gs_slate_fg);
            case "jvm" -> new Icon(R.drawable.iq_cube, R.color.gs_navy_bg, R.color.gs_navy_fg);
            case "ai-app" -> new Icon(R.drawable.iq_spark, R.color.gs_sage_bg, R.color.gs_sage_fg);
            case "ai-agent" -> new Icon(R.drawable.ic_cpu, R.color.gs_navy_bg, R.color.gs_navy_fg);
            case "claude-code" -> new Icon(R.drawable.iq_burst, R.color.gs_clay_bg, R.color.gs_clay_fg);
            case "skill-rag" -> new Icon(R.drawable.iq_target, R.color.gs_clay_bg, R.color.gs_clay_fg);
            case "mysql" -> new Icon(R.drawable.iq_db, R.color.gs_teal_bg, R.color.gs_teal_fg);
            case "redis" -> new Icon(R.drawable.iq_stack, R.color.gs_clay_bg, R.color.gs_clay_fg);
            case "spring" -> new Icon(R.drawable.iq_leaf, R.color.gs_sage_bg, R.color.gs_sage_fg);
            case "springboot" -> new Icon(R.drawable.iq_bolt, R.color.gs_sage_bg, R.color.gs_sage_fg);
            case "android" -> new Icon(R.drawable.ic_phone, R.color.gs_sage_bg, R.color.gs_sage_fg);
            case "network" -> new Icon(R.drawable.ic_globe, R.color.gs_navy_bg, R.color.gs_navy_fg);
            case "os" -> new Icon(R.drawable.iq_grid, R.color.gs_navy_bg, R.color.gs_navy_fg);
            case "frontend" -> new Icon(R.drawable.iq_window, R.color.gs_teal_bg, R.color.gs_teal_fg);
            case "python" -> new Icon(R.drawable.ic_terminal, R.color.gs_amber_bg, R.color.gs_amber_fg);
            case "golang" -> new Icon(R.drawable.iq_mono, R.color.gs_teal_bg, R.color.gs_teal_fg);
            case "sysdesign" -> new Icon(R.drawable.ic_server, R.color.gs_slate_bg, R.color.gs_slate_fg);
            default -> new Icon(R.drawable.iq_grid, R.color.gs_slate_bg, R.color.gs_slate_fg);
        };
        view.setImageResource(icon.image);
        view.setImageTintList(ColorStateList.valueOf(view.getContext().getColor(icon.foreground)));
        view.setBackgroundTintList(ColorStateList.valueOf(view.getContext().getColor(icon.background)));
    }

    static void tint(TextView view, int background, int foreground) {
        view.setBackgroundTintList(ColorStateList.valueOf(view.getContext().getColor(background)));
        view.setTextColor(view.getContext().getColor(foreground));
    }

    static void difficulty(TextView view, InterviewQuestion q, boolean solid) {
        int level = q.difficulty().ordinal();
        view.setText(view.getResources().getStringArray(R.array.iq_levels)[level]);
        int fill = switch (q.difficulty()) {
            case EASY -> R.color.gs_ok_bg;
            case MEDIUM -> R.color.gs_gold_bg;
            case HARD -> R.color.gs_err_bg;
        };
        int ink = switch (q.difficulty()) {
            case EASY -> R.color.gs_ok;
            case MEDIUM -> R.color.gs_gold_text;
            case HARD -> R.color.gs_err;
        };
        tint(view, solid ? ink : fill, solid ? fill : ink);
    }

    static void row(ViewGroup parent, InterviewQuestion q, QuestionProgress status, int number,
                    boolean current, Runnable open) {
        var context = parent.getContext();
        var b = ItemInterviewQuestionBinding.inflate(LayoutInflater.from(context), parent, true);
        b.number.setText(context.getString(R.string.iq_number, number));
        b.title.setText(q.title());
        difficulty(b.level, q, false);
        show(b.featured, q.isFeatured());
        show(b.marked, status.marked());
        show(b.done, status.mastery() == Mastery.MASTERED);
        if (current) b.getRoot().setBackgroundResource(R.drawable.compare_warning);
        String spoken = String.join("，", b.number.getText(), q.title(), b.level.getText(),
                context.getResources().getStringArray(R.array.iq_ratings)[status.mastery().ordinal()]);
        if (status.marked()) spoken += "，" + context.getString(R.string.iq_marked);
        if (q.isFeatured()) spoken += "，" + context.getString(R.string.iq_feature);
        if (current) spoken += "，" + context.getString(R.string.iq_current);
        b.getRoot().setContentDescription(spoken);
        b.getRoot().setOnClickListener(v -> open.run());
    }
}
