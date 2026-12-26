package cn.gitstars.app.ui;

import android.content.Context;
import android.app.Activity;
import android.content.Intent;

import cn.gitstars.app.ui.interview.InterviewActivity;
import cn.gitstars.app.ui.skills.SkillsActivity;

/** Shared entry points for discovery, search and the library. */
public final class EcosystemRoutes {
    private EcosystemRoutes() {}

    public static void skills(Context context) {
        launch(context, SkillsActivity.class);
    }

    public static void interview(Context context) {
        launch(context, InterviewActivity.class);
    }

    private static void launch(Context context, Class<? extends Activity> type) {
        Intent intent = new Intent(context, type);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }
}
