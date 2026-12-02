package ir.pcremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** The big round button: amber when the PC is unreachable (turn it on), mint ring when connected. */
public class PowerButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private boolean online;

    public PowerButton(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
    }

    void setOnline(boolean value) {
        online = value;
        invalidate();
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f;
        float r = Math.min(x, y);
        int signal = online ? Ui.MINT : Ui.AMBER;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(signal);
        paint.setAlpha(28);
        c.drawCircle(x, y, r, paint);               // halo
        paint.setAlpha(255);
        paint.setColor(Ui.EDGE);
        c.drawCircle(x, y, r * 0.84f, paint);        // socket
        float sink = isPressed() ? r * 0.025f : 0;
        paint.setColor(online ? Ui.KEY : Ui.AMBER);
        c.drawCircle(x, y - r * 0.035f + sink, r * 0.76f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(r * 0.035f);
        paint.setColor(signal);
        c.drawCircle(x, y, r * 0.92f, paint);        // status ring

        float cy = y - r * 0.035f + sink, s = r * 0.27f;
        paint.setColor(online ? Ui.MINT : Ui.BG);
        paint.setStrokeWidth(r * 0.085f);
        arc.set(x - s, cy - s, x + s, cy + s);
        c.drawArc(arc, -55, 290, false, paint);
        c.drawLine(x, cy - s * 1.35f, x, cy - s * 0.15f, paint);
    }
}
