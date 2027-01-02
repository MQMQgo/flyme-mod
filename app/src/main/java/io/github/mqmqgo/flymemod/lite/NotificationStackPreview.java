package io.github.mqmqgo.flymemod.lite;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import io.github.mqmqgo.flymemod.lite.NotificationStackMotion.Card;

/** Reusable rounded backs, also used to occlude the next child as it slides out. */
final class NotificationStackPreview {
    private final NotificationCornerPath[] shapes = new NotificationCornerPath[NotificationStackLayout.PREVIEWS + 1];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tailFade = new Paint();
    private float center, half, radius, density;

    NotificationStackPreview() {
        for (int i = 0; i < shapes.length; i++) shapes[i] = new NotificationCornerPath();
        tailFade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    }

    void prepare(NotificationStackMotion motion, int peeks, float x, float width, float corner, float density) {
        center = x;
        half = width / 2;
        radius = Math.max(0, corner);
        this.density = density;
        for (int i = 0; i <= peeks; i++) {
            Card card = motion.cards[i];
            float w = half * card.scale, r = radius * card.scale;
            shapes[i].update(center - w, card.top, center + w, card.bottom, r, r);
        }
    }

    // The host has no usable drawChild callback. Fade complete native rows
    // together on the isolated layer, with no cut through a title or action.
    void fadeTail(Canvas canvas, NotificationStackMotion motion, int width, int height) {
        tailFade.setAlpha(Math.round(255 * motion.content));
        canvas.drawRect(0, (float) Math.ceil(motion.cards[0].bottom), width, height, tailFade);
    }

    private void behind(Canvas canvas, NotificationStackMotion motion, int depth) {
        Card previous = motion.cards[depth - 1];
        if (motion.cards[depth].top >= previous.bottom) return;
        // A tall rear notification may reach much higher than the previous card.
        float overlap = Math.min(radius, Math.min(12 * density, (previous.bottom - previous.top) / 2));
        canvas.clipRect(center - half, previous.bottom - overlap, center + half, motion.cards[depth].bottom);
        canvas.clipOutPath(shapes[depth - 1].path);
    }

    void transformChild(Canvas canvas, NotificationStackMotion motion, int depth) {
        Card card = motion.cards[depth];
        behind(canvas, motion, depth);
        if (motion.content < 1f) {
            canvas.saveLayerAlpha(center - half, card.top, center + half, card.bottom, Math.round(255 * motion.content));
        }
        // Transform the complete row, including the Flyme backdrop's RenderNode.
        canvas.translate(center, card.bottom);
        canvas.scale(card.scale, card.scale);
        canvas.translate(-center, -card.nativeBottom);
    }

    void draw(Canvas canvas, NotificationStackMotion motion, int peeks, int color, boolean night, boolean glass, float alpha) {
        alpha *= 1 - motion.content;
        if (alpha <= 0) return;
        // Folded backs have no live backdrop. Keep a translucent material behind
        // the exposed rim, clipped entirely out of the actual notification.
        int material = !night ? daylight(color) : glass ? nightGlass(color) : color;
        int fillAlpha = night ? 178 : 194;
        if (glass) fillAlpha = 96 + (fillAlpha - 96) * Color.alpha(color) / 255;
        for (int depth = peeks; depth > 0; depth--) {
            int save = canvas.save();
            try {
                behind(canvas, motion, depth);
                Path card = shapes[depth].path;
                float opacity = alpha * (depth == 1 ? 1f : depth == 2 ? .70f : .46f);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(material);
                paint.setAlpha(Math.round(opacity * fillAlpha));
                canvas.drawPath(card, paint);

                canvas.clipPath(card);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.BLACK);
                for (int band = 1; band <= 4; band++) {
                    paint.setStrokeWidth(3 * band * density);
                    paint.setAlpha(Math.round(opacity * (5 - band) * 4));
                    canvas.drawPath(shapes[depth - 1].path, paint);
                }
                paint.setColor(Color.WHITE);
                paint.setStrokeWidth(1.4f * density);
                paint.setAlpha(Math.round(opacity * (night ? 48 : 100)));
                canvas.drawPath(card, paint);
            } finally {
                canvas.restoreToCount(save);
            }
        }
    }

    private static int daylight(int color) {
        int tint = Color.alpha(color);
        int glass = 255 - tint;
        return Color.rgb((183 * glass + Color.red(color) * tint) / 255,
                (196 * glass + Color.green(color) * tint) / 255,
                (213 * glass + Color.blue(color) * tint) / 255);
    }

    private static int nightGlass(int color) {
        int glass = 255 - Color.alpha(color);
        return Color.rgb(50 * glass / 255, 54 * glass / 255, 64 * glass / 255);
    }
}
