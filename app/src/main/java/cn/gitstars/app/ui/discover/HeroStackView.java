package cn.gitstars.app.ui.discover;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.util.List;
import java.util.function.IntConsumer;

import cn.gitstars.app.R;
import cn.gitstars.app.data.repo.Repo;
import cn.gitstars.app.ui.Views;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

/** A four-slot circular deck with fixed left peeks. Children stay bound across swipes. */
public final class HeroStackView extends FrameLayout {
    private static final int[] OFFSET = {0, -17, -34, -44};
    private static final float[] SCALE = {1f, .92f, .84f, .78f};
    private static final float[] OPACITY = {1f, .96f, .86f, 0f};

    private LinearLayout indicators;
    private IntConsumer onSelected;
    private int current;
    private ValueAnimator animator;
    private VelocityTracker velocity;
    private boolean dragging;
    private float startX, startY;

    public HeroStackView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setup(LinearLayout indicators, IntConsumer onSelected) {
        this.indicators = indicators;
        this.onSelected = onSelected;
    }

    void submit(List<Repo> repos, int selected) {
        resetMotion();
        removeAllViews();
        indicators.removeAllViews();
        int count = Math.min(4, repos.size());
        Views.show(this, count > 0);
        Views.show(indicators, count > 1);
        if (count == 0) return;
        for (int i = 0; i < count; i++) {
            Repo repo = repos.get(i);
            int index = i;
            String label = getContext().getString(R.string.discover_slide, i + 1, count, repo.fullName());
            HeroCardView card = new HeroCardView(getContext(), repo, i, label, () -> jump(index));
            LayoutParams params = new LayoutParams(MATCH_PARENT, MATCH_PARENT);
            params.leftMargin = dp(17 * Math.min(count - 1, 2));
            addView(card, params);

            FrameLayout target = new FrameLayout(getContext());
            target.setContentDescription(getContext().getString(R.string.discover_jump, label));
            target.setFocusable(true);
            target.setOnClickListener(v -> jump(index));
            View bar = new View(getContext());
            bar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            target.addView(bar, new LayoutParams(dp(6), dp(4), Gravity.CENTER));
            indicators.addView(target, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        select(selected >= 0 && selected < count ? selected : 0);
    }

    void refreshBasket() {
        for (int i = 0; i < getChildCount(); i++) card(i).refreshBasket();
    }

    private HeroCardView card(int index) { return (HeroCardView) getChildAt(index); }

    private void select(int index) {
        current = index;
        onSelected.accept(index);
        for (int i = 0; i < getChildCount(); i++) {
            boolean front = i == index;
            card(i).setFront(front);
            FrameLayout target = (FrameLayout) indicators.getChildAt(i);
            target.setSelected(front);
            View bar = target.getChildAt(0);
            bar.getLayoutParams().width = dp(front ? 22 : 6);
            bar.setBackground(RepoPresentation.rounded(
                    getContext().getColor(front ? R.color.gs_ink : R.color.gs_hair_strong), dp(2)));
            bar.requestLayout();
        }
        drawDepths(current, 0, 0);
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        for (int i = 0; i < getChildCount(); i++) card(i).setPivotY(h / 2f);
    }

    private void drawDepths(int target, float progress, float dx) {
        int count = getChildCount();
        for (int i = 0; i < count; i++) {
            HeroCardView card = card(i);
            int from = (i - current + count) % count;
            int to = (i - target + count) % count;
            float scale = lerp(SCALE[from], SCALE[to], progress);
            float x = lerp(dp(OFFSET[from]), dp(OFFSET[to]), progress);
            float alpha = lerp(OPACITY[from], OPACITY[to], progress);
            int z = 4 - to;
            if (from == 0 && target != current) {
                // Leave horizontally, then reappear behind the stack on short (2/3-card) lists.
                if (progress < .85f) {
                    x = dx;
                    scale = 1;
                    alpha = 1 - progress / .85f;
                    z = 5;
                } else {
                    x = dp(OFFSET[to]);
                    scale = SCALE[to];
                    alpha = OPACITY[to] * (progress - .85f) / .15f;
                }
            }
            card.setPivotX(0);
            card.setPivotY(getHeight() / 2f);
            card.setTranslationX(x);
            card.setTranslationZ(dp(z));
            card.setScaleX(scale);
            card.setScaleY(scale);
            card.setAlpha(alpha);
            card.setVisibility(alpha > 0 ? VISIBLE : INVISIBLE);
        }
    }

    private static float lerp(float start, float end, float progress) {
        return start + (end - start) * progress;
    }

    private void jump(int index) {
        if (current == index || animator != null || dragging) return;
        settle(index, 0, true);
    }

    private int neighbor(float dx) {
        return (current + (dx < 0 ? -1 : 1) + getChildCount()) % getChildCount();
    }

    private float travel() { return getWidth() + dp(40); }

    private void settle(int target, float dx, boolean advance) {
        int destination = advance ? target : current;
        if (!ValueAnimator.areAnimatorsEnabled()) {
            select(destination);
            return;
        }
        float end = advance ? (dx < 0 ? -travel() : travel()) : 0;
        animator = ValueAnimator.ofFloat(dx, end);
        animator.setDuration(advance ? 300 : 180);
        animator.setInterpolator(new PathInterpolator(.32f, .72f, 0, 1));
        animator.addUpdateListener(value -> {
            float offset = (float) value.getAnimatedValue();
            drawDepths(target, Math.min(1, Math.abs(offset) / travel()), offset);
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                animator = null;
                select(destination);
            }
        });
        animator.start();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (animator != null) return false;
            if (getChildCount() < 2) return super.dispatchTouchEvent(event);
            startX = event.getX();
            startY = event.getY();
            if (!super.dispatchTouchEvent(event)) return false;
            velocity = VelocityTracker.obtain();
            velocity.addMovement(event);
            // Resolve the axis before RecyclerView can steal a diagonal horizontal drag.
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (velocity == null) return super.dispatchTouchEvent(event);
        velocity.addMovement(event);
        float dx = event.getX() - startX;
        float dy = event.getY() - startY;
        if (action == MotionEvent.ACTION_MOVE) {
            if (!dragging && Math.abs(dy) > dp(6) && Math.abs(dy) > Math.abs(dx)) {
                releaseTouch();
                return super.dispatchTouchEvent(event);
            }
            if (!dragging && Math.abs(dx) > dp(6) && Math.abs(dx) >= Math.abs(dy)) {
                dragging = true;
                // Cancel the original target (including footer buttons) exactly once at lock.
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
            }
            if (dragging && ValueAnimator.areAnimatorsEnabled()) {
                drawDepths(neighbor(dx), Math.min(.8f, Math.abs(dx) / travel()), dx);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) {
            boolean locked = dragging;
            velocity.computeCurrentVelocity(1000);
            float vx = velocity.getXVelocity();
            releaseTouch();
            if (locked) {
                boolean fling = Math.abs(vx) > dp(700) && vx * dx > 0;
                settle(neighbor(dx), dx, action == MotionEvent.ACTION_UP && (Math.abs(dx) > dp(56) || fling));
                return true;
            }
        }
        return dragging || super.dispatchTouchEvent(event);
    }

    private void releaseTouch() {
        dragging = false;
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        }
    }

    private void resetMotion() {
        releaseTouch();
        if (animator != null) {
            animator.removeAllListeners();
            animator.cancel();
            animator = null;
        }
    }

    @Override protected void onDetachedFromWindow() {
        resetMotion();
        drawDepths(current, 0, 0);
        super.onDetachedFromWindow();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
