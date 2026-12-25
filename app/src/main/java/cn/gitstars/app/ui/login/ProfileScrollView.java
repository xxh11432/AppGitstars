package cn.gitstars.app.ui.login;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.widget.ScrollView;

/** Pull from the top, including when the gesture starts on a child button. */
public final class ProfileScrollView extends ScrollView {
    private float x, y;
    private boolean tracking;
    Runnable refresh;

    public ProfileScrollView(Context context, AttributeSet attrs) { super(context, attrs); }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                x = event.getX();
                y = event.getY();
                tracking = !canScrollVertically(-1);
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> tracking = false;
            case MotionEvent.ACTION_UP -> {
                float dy = event.getY() - y;
                if (tracking && refresh != null && dy > 80 * getResources().getDisplayMetrics().density
                        && dy > Math.abs(event.getX() - x)) {
                    event.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(event);
                    event.setAction(MotionEvent.ACTION_UP);
                    refresh.run();
                    return true;
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }
}
