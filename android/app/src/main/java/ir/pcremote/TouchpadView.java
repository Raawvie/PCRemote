package ir.pcremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 1 finger: move, tap = left click, double-tap and hold = drag.
 * 2 fingers: scroll, tap = right click. 3 fingers: tap = middle click.
 */
public class TouchpadView extends View {
    private final RemoteClient client;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int slop;
    public float sensitivity = 1.4f;

    private float lastX, lastY, startX, startY, restX, restY, scrollRestX, scrollRestY;
    private long downTime, lastTapUp, lastMoveTime;
    private int maxFingers;
    private boolean moved, dragging, stripMode;
    private static final int STRIP = 52;   // dp
    private final float[] touchX = new float[3], touchY = new float[3];
    private int touchCount;
    private final Runnable singleClick;

    public TouchpadView(Context context, RemoteClient client) {
        super(context);
        this.client = client;
        density = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setBackground(Ui.round(context, Ui.PANEL, 20));
        singleClick = () -> client.button("left", "click");
    }

    /** Dot grid, a scroll strip on the right edge and a glow under every finger. */
    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight(), strip = STRIP * density;
        paint.setColor(Ui.KEY);
        for (float y = 20 * density; y < h - 10 * density; y += 24 * density) {
            for (float x = 20 * density; x < w - strip - 8 * density; x += 24 * density) {
                c.drawCircle(x, y, 1.3f * density, paint);
            }
        }
        paint.setColor(Ui.KEY_DARK);
        c.drawRect(w - strip, 14 * density, w - strip + density, h - 14 * density, paint);
        paint.setColor(Ui.MUTED);
        float mid = w - strip / 2f;
        for (int i = -3; i <= 3; i++) c.drawCircle(mid, h / 2f + i * 14 * density, 2 * density, paint);

        if (touchCount == 0) {
            paint.setTextSize(15 * density);
            paint.setColor(Ui.TEXT);
            c.drawText("Slide to move, tap to click",
                    (w - strip) / 2f, h / 2f - 6 * density, paint);
            paint.setTextSize(12 * density);
            paint.setColor(Ui.MUTED);
            c.drawText("Two fingers scroll or right-click. Double-tap and hold to drag.",
                    (w - strip) / 2f, h / 2f + 18 * density, paint);
        }
        for (int i = 0; i < touchCount; i++) {
            paint.setColor(Ui.AMBER);
            paint.setAlpha(45);
            c.drawCircle(touchX[i], touchY[i], 44 * density, paint);
            paint.setAlpha(150);
            c.drawCircle(touchX[i], touchY[i], 14 * density, paint);
            paint.setAlpha(255);
        }
    }

    private void trackFingers(MotionEvent e, int skip) {
        int action = e.getActionMasked();
        touchCount = 0;
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
            for (int i = 0; i < e.getPointerCount() && touchCount < touchX.length; i++) {
                if (i == skip) continue;
                touchX[touchCount] = e.getX(i);
                touchY[touchCount] = e.getY(i);
                touchCount++;
            }
        }
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int skip = action == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1;
        float x = 0, y = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == skip) continue;
            x += e.getX(i);
            y += e.getY(i);
            n++;
        }
        x /= n;
        y /= n;
        trackFingers(e, skip);

        if (action == MotionEvent.ACTION_DOWN) {
            stripMode = e.getX(0) > getWidth() - STRIP * density;
            if (stripMode) {
                lastY = y;
                scrollRestY = 0;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
        } else if (stripMode) {          // one finger on the strip only scrolls
            if (action == MotionEvent.ACTION_MOVE) {
                scrollRestY += (y - lastY) / density * 6;
                int sy = (int) scrollRestY;
                scrollRestY -= sy;
                if (sy != 0) client.scroll(0, sy);
            }
            lastY = y;
            return true;
        }

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                downTime = lastMoveTime = e.getEventTime();
                maxFingers = 1;
                moved = false;
                restX = restY = scrollRestX = scrollRestY = 0;
                startX = lastX = x;
                startY = lastY = y;
                if (downTime - lastTapUp < 250) {   // second tap of a pair: start dragging
                    removeCallbacks(singleClick);
                    dragging = true;
                    lastTapUp = 0;
                    client.button("left", "down");
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                maxFingers = Math.max(maxFingers, e.getPointerCount());
                startX = lastX = x;   // centroid jumps, so restart from here
                startY = lastY = y;
                break;
            case MotionEvent.ACTION_MOVE: {
                if (!moved && Math.hypot(x - startX, y - startY) > slop) {
                    moved = true;
                    lastX = x;
                    lastY = y;
                }
                if (!moved) break;
                float dx = (x - lastX) / density, dy = (y - lastY) / density;
                long dt = Math.max(1, e.getEventTime() - lastMoveTime);
                lastMoveTime = e.getEventTime();
                lastX = x;
                lastY = y;
                if (n >= 2 && !dragging) {
                    scrollRestX += -dx * 5;   // natural (phone-like) scrolling
                    scrollRestY += dy * 5;
                    int sx = (int) scrollRestX, sy = (int) scrollRestY;
                    scrollRestX -= sx;
                    scrollRestY -= sy;
                    if (sx != 0 || sy != 0) client.scroll(sx, sy);
                } else if (maxFingers == 1 || dragging) {
                    float speed = (float) Math.hypot(dx, dy) / dt;   // dp per ms
                    float gain = sensitivity * (1f + Math.min(speed, 2.5f) * 0.8f);
                    restX += dx * gain;
                    restY += dy * gain;
                    int mx = (int) restX, my = (int) restY;
                    restX -= mx;
                    restY -= my;
                    if (mx != 0 || my != 0) client.move(mx, my);
                }
                break;
            }
            case MotionEvent.ACTION_UP: {
                boolean tap = !moved && e.getEventTime() - downTime < 250;
                if (dragging) {
                    dragging = false;
                    client.button("left", "up");
                    if (tap) client.button("left", "click");   // a plain double click
                } else if (tap) {
                    performClick();
                    if (maxFingers == 1) {
                        lastTapUp = e.getEventTime();
                        postDelayed(singleClick, 250);
                    } else {
                        client.button(maxFingers == 2 ? "right" : "middle", "click");
                    }
                }
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                if (dragging) client.button("left", "up");
                dragging = false;
                break;
            default:
                break;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
