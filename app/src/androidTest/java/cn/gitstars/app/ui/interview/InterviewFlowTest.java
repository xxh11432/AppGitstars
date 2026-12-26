package cn.gitstars.app.ui.interview;

import android.content.Context;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import cn.gitstars.app.R;
import cn.gitstars.app.data.interview.LocalInterviewRepository;
import cn.gitstars.app.data.interview.Mastery;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class InterviewFlowTest {
    private final Context context = ApplicationProvider.getApplicationContext();

    @Before @After public void clearTestProgress() {
        var db = cn.gitstars.app.GitStarsApp.from(context).database().getWritableDatabase();
        db.delete("interview_progress", null, null);
        db.delete("interview_meta", "metaKey NOT IN ('seedVersion','preferencesMigrated')", null);
    }

    private static void absent(String label) {
        onView(anyOf(withText(containsString(label)), withContentDescription(containsString(label))))
                .check(doesNotExist());
    }

    @Test public void gridBankAnswerSelfAssessmentAndDirectory() {
        try (var scenario = ActivityScenario.launch(InterviewActivity.class)) {
            onView(withText(R.string.iq_local)).check(matches(isDisplayed()));
            onView(withId(R.id.basicsTab)).perform(click()).check(matches(isSelected()));
            onView(withId(R.id.casesTab)).perform(click()).check(matches(isSelected()));
            onView(withId(R.id.gridTab)).perform(click()).check(matches(isSelected()));
            onView(withText(R.string.iq_more)).perform(scrollTo(), click());
            onView(withText("面试真题")).check(matches(isDisplayed()));
            onView(withText(R.string.iq_less)).perform(click());
            onView(withText("Java 热题")).perform(scrollTo(), click());
            onView(withId(R.id.start)).inRoot(withDecorView(hasDescendant(withId(R.id.resumeTest))))
                    .check(matches(isDisplayed()));
            absent("分享");
            onView(withId(R.id.start)).perform(click());
            onView(withId(R.id.reveal)).inRoot(withDecorView(hasDescendant(withId(R.id.directory))))
                    .check(matches(isDisplayed()));
            absent("分享");
            absent("视频图解");
            absent("讨论");
            onView(withId(R.id.answer)).check(matches(not(isDisplayed())));
            onView(withId(R.id.reveal)).perform(scrollTo(), click());
            onView(withId(R.id.answer)).perform(scrollTo()).check(matches(withText(containsString("哈希值"))));
            onView(withId(R.id.testTab)).perform(scrollTo(), click());
            onView(withText("讲出相等对象的哈希约束")).perform(scrollTo(), click()).check(matches(isChecked()));
            onView(withId(R.id.mastered)).perform(scrollTo(), click()).check(matches(isSelected()));
            onView(withId(R.id.directory)).perform(click());
            onView(withText("线程池队列持续增长，如何定位？")).inRoot(isDialog()).perform(click());
            onView(withId(R.id.heading)).check(matches(withText("第 2 / 6 题")));
            var repo = new LocalInterviewRepository(context);
            var bank = repo.bank("java-hot");
            assertEquals(bank.questions().get(1), repo.last());
            var first = repo.progress(bank.questions().get(0));
            assertTrue(first.checked(0));
            assertEquals(Mastery.MASTERED, first.mastery());
            assertEquals(1, repo.mastered());
            onView(withId(R.id.previous)).perform(click());
            onView(withId(R.id.mastered)).perform(scrollTo()).check(matches(isSelected()));
            pressBack();
            onView(withId(R.id.stats)).inRoot(withDecorView(hasDescendant(withId(R.id.resumeTest))))
                    .check(matches(withText(containsString("17%"))));
            pressBack();
            onView(withId(R.id.resume)).inRoot(withDecorView(hasDescendant(withId(R.id.gridTab))))
                    .check(matches(isDisplayed()));
            onView(withId(R.id.dismiss)).perform(click());
            assertFalse(repo.reminderVisible());
        }
    }
}
