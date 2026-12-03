// SPDX-FileCopyrightText: 2026 GR2port Android contributors
// SPDX-License-Identifier: GPL-2.0-or-later

package org.gr2port.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;

final class LauncherArtwork extends Drawable {
    static final int INK = 0xff171c2b;
    static final int GOLD = 0xffffd586;

    private final Bitmap splash;
    private final boolean landscape;
    private final int portraitHeight;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF artwork = new RectF();
    private final RectF crop = new RectF();
    private final Path panel = new Path();
    private Shader fade;

    LauncherArtwork(Bitmap splash, boolean landscape, int portraitHeight) {
        this.splash = splash;
        this.landscape = landscape;
        this.portraitHeight = portraitHeight;
    }

    static Bitmap load(Context context, String name) {
        try (InputStream input = context.getAssets().open("launcher/" + name)) {
            return BitmapFactory.decodeStream(input);
        } catch (IOException error) {
            Log.w("GR2port", "Launcher artwork unavailable: " + name, error);
            return null;
        }
    }

    private void setPanel(Rect bounds, float inset) {
        panel.reset();
        panel.moveTo(bounds.left, bounds.top);
        panel.lineTo(bounds.left + bounds.width() * 0.54f - inset, bounds.top);
        panel.lineTo(bounds.left + bounds.width() * 0.42f - inset, bounds.bottom);
        panel.lineTo(bounds.left, bounds.bottom);
        panel.close();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        if (bounds.isEmpty()) return;
        if (landscape) {
            artwork.set(bounds.left + bounds.width() * 0.32f, bounds.top,
                    bounds.right, bounds.bottom);
            fade = new LinearGradient(0, artwork.centerY(), 0, artwork.bottom,
                    0x00171c2b, 0x65171c2b, Shader.TileMode.CLAMP);
        } else {
            artwork.set(bounds.left, bounds.top, bounds.right,
                    Math.min(bounds.bottom, bounds.top + portraitHeight));
            fade = new LinearGradient(0, artwork.centerY(), 0, artwork.bottom,
                    0x00171c2b, INK, Shader.TileMode.CLAMP);
        }
        if (splash != null) {
            float scale = Math.max(artwork.width() / splash.getWidth(),
                    artwork.height() / splash.getHeight());
            float width = splash.getWidth() * scale;
            float height = splash.getHeight() * scale;
            float left = artwork.left + (artwork.width() - width) * (landscape ? 0.93f : 0.86f);
            float top = artwork.top + (artwork.height() - height) * 0.5f;
            crop.set(left, top, left + width, top + height);
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        paint.setColor(INK);
        canvas.drawRect(bounds, paint);
        if (splash == null || artwork.isEmpty()) return;

        int clip = canvas.save();
        canvas.clipRect(artwork);
        canvas.drawBitmap(splash, null, crop, paint);
        paint.setShader(fade);
        canvas.drawRect(artwork, paint);
        paint.setShader(null);
        canvas.restoreToCount(clip);

        if (landscape) {
            setPanel(bounds, 0);
            paint.setColor(GOLD);
            canvas.drawPath(panel, paint);
            setPanel(bounds, bounds.width() * 0.0025f);
            paint.setColor(INK);
            canvas.drawPath(panel, paint);
        }
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
