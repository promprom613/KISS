package fr.neamar.kiss.ui;

import android.content.Context;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.widget.AdapterView;

import java.util.HashMap;

public class AnimatedListView extends BlockableListView {

    protected final HashMap<Long, ItemInfo> mItemMap = new HashMap<>();

    public interface P3xLongClick {
        void onLongClick(int position, View v);
    }

    private P3xLongClick p3xLongClick;
    private float p3xDownX, p3xDownY;
    private boolean p3xLongDone;
    private int p3xTouchSlop = -1;
    private final Runnable p3xLongRunnable = new Runnable() {
        @Override
        public void run() {
            if (p3xLongDone || p3xLongClick == null) return;
            int pos = pointToPosition((int) p3xDownX, (int) p3xDownY);
            if (pos == AdapterView.INVALID_POSITION) return;
            View child = getChildAt(pos - getFirstVisiblePosition());
            if (child == null) return;
            p3xLongDone = true;
            p3xCancelTouch();
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            p3xLongClick.onLongClick(pos, child);
        }
    };

    public void setP3xLongClick(P3xLongClick l) {
        this.p3xLongClick = l;
    }

    public boolean isP3xLongDone() {
        return p3xLongDone;
    }

    private void p3xCancelTouch() {
        MotionEvent cancel = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, p3xDownX, p3xDownY, 0);
        super.onTouchEvent(cancel);
        cancel.recycle();
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            p3xLongDone = false;
            p3xDownX = ev.getX();
            p3xDownY = ev.getY();
            if (p3xTouchSlop < 0) {
                p3xTouchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            }
            removeCallbacks(p3xLongRunnable);
            postDelayed(p3xLongRunnable, 300);
            return super.onTouchEvent(ev);
        }
        if (p3xLongDone) {
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (Math.abs(ev.getX() - p3xDownX) > p3xTouchSlop || Math.abs(ev.getY() - p3xDownY) > p3xTouchSlop) {
                removeCallbacks(p3xLongRunnable);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(p3xLongRunnable);
        }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(p3xLongRunnable);
        super.onDetachedFromWindow();
    }

    public AnimatedListView(Context context) {
        super(context);
    }

    public AnimatedListView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public AnimatedListView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void prepareChangeAnim() {
        // prom3x: animations disabled, skip bookkeeping
        if (true) {
            return;
        }
        mItemMap.clear();

        // store positions before the update
        int firstVisiblePosition = this.getFirstVisiblePosition();
        int nCount = Math.min(this.getChildCount(), getAdapter().getCount() - firstVisiblePosition);
        for (int i = 0; i < nCount; i += 1) {
            View child = this.getChildAt(i);
            child.clearAnimation();
            int position = firstVisiblePosition + i;
            long itemId = getAdapter().getItemId(position);
            mItemMap.put(itemId, new ItemInfo(i, child.getTop()));
        }
    }

    public void animateChange() {
        // prom3x: no list animations, everything is instant
        if (true) {
            return;
        }
        if (mItemMap.isEmpty())
            return;

        // check if we can use the ViewTreeObserver for animations
        final ViewTreeObserver observer = this.getViewTreeObserver();
        if (!observer.isAlive())
            return;

        int animationDuration = getContext().getResources().getInteger(android.R.integer.config_shortAnimTime);

        // postpone animation to after the layout is computed and views are rebound
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (!observer.isAlive())
                    return true;
                observer.removeOnPreDrawListener(this);
                AnimatedListView listView = AnimatedListView.this;

                // this is called after the layout is updated to the new list
                int firstVisiblePosition = listView.getFirstVisiblePosition();
                int nCount = Math.min(listView.getChildCount(), getAdapter().getCount() - firstVisiblePosition);
                for (int i = 0; i < nCount; i += 1) {
                    int position = firstVisiblePosition + i;
                    long itemId = getAdapter().getItemId(position);
                    View child = listView.getChildAt(i);
                    int delta = 0;
                    ItemInfo itemInfo = mItemMap.get(itemId);

                    if (itemInfo != null) {
                        int topBeforeLayout = itemInfo.top;
                        // this view may have moved
                        int topAfterLayout = child.getTop();
                        delta = topBeforeLayout - topAfterLayout;
                    } else {
                        // this is a new view
                        if (i == 0) {
                            // the first visible position can slide from the top
                            delta = -child.getHeight() - listView.getDividerHeight();
                        } else {
                            // animate new views
                            child.setScaleY(0.f);
                            child.animate()
                                    .setDuration(animationDuration)
                                    .scaleY(1.f);
                        }
                    }
                    if (delta != 0) {
                        child.setTranslationY(delta);
                        child.animate()
                                .setDuration(animationDuration)
                                .translationY(0);
                    }
                }

                return false;
            }
        });
    }

    protected static class ItemInfo {
        final int top;
        final int viewIndex;

        ItemInfo(int viewIndex, int top) {
            this.viewIndex = viewIndex;
            this.top = top;
        }
    }
}
