// SPDX-License-Identifier: GPL-2.0-or-later
package org.gr2port.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/** Drawing aid for the companion's live thumbnail, not part of guest rendering or PNG export. */
final class CompanionCompositionPreview extends ImageView {
    enum Guide {
        OFF("Off", 0f), THIRDS("Thirds", 0f), SQUARE("Square 1:1", 1f), WIDE("Cinema 2.39:1", 2.39f);

        final String label;
        final float aspect;
        Guide(String label, float aspect) { this.label = label; this.aspect = aspect; }
        Guide next() {
            Guide[] modes = values();
            return modes[(ordinal() + 1) % modes.length];
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF picture = new RectF();
    private final RectF frame = new RectF();
    private Guide guide = Guide.OFF;
    private boolean live = true;

    CompanionCompositionPreview(Context context) {
        super(context);
        setScaleType(ScaleType.FIT_CENTER);
        paint.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
    }

    void setGuide(Guide next) { guide = next; invalidate(); }
    void setLive(boolean value) { live = value; invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Drawable drawable = getDrawable();
        if (!live || guide == Guide.OFF || drawable == null || drawable.getBounds().isEmpty()) return;
        // Use the actual drawable transform (including resource density, FIT_CENTER and padding).
        picture.set(drawable.getBounds());
        getImageMatrix().mapRect(picture);
        picture.offset(getPaddingLeft(), getPaddingTop());
        frame.set(picture);
        int save = canvas.save();
        canvas.clipRect(picture);
        if (guide == Guide.THIRDS) {
            // Dark border and translucent light core remain legible against both sand and shadow.
            float stroke = Math.max(1f, getResources().getDisplayMetrics().density);
            paint.setColor(0x88000000);
            paint.setStrokeWidth(2.5f * stroke);
            thirds(canvas);
            paint.setColor(0xc0ffffff);
            paint.setStrokeWidth(stroke);
            thirds(canvas);
        } else {
            float width = Math.min(frame.width(), frame.height() * guide.aspect);
            float height = Math.min(frame.height(), frame.width() / guide.aspect);
            frame.inset((frame.width() - width) * .5f, (frame.height() - height) * .5f);
            paint.setColor(0xa8000000);
            canvas.drawRect(picture.left, picture.top, picture.right, frame.top, paint);
            canvas.drawRect(picture.left, frame.bottom, picture.right, picture.bottom, paint);
            canvas.drawRect(picture.left, frame.top, frame.left, frame.bottom, paint);
            canvas.drawRect(frame.right, frame.top, picture.right, frame.bottom, paint);
        }
        canvas.restoreToCount(save);
    }

    private void thirds(Canvas canvas) {
        for (int n = 1; n <= 2; ++n) {
            float x = frame.left + frame.width() * n / 3f;
            float y = frame.top + frame.height() * n / 3f;
            canvas.drawLine(x, frame.top, x, frame.bottom, paint);
            canvas.drawLine(frame.left, y, frame.right, y, paint);
        }
    }
}
