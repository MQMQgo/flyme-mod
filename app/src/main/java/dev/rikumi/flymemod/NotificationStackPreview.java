package dev.rikumi.flymemod;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

/** Draw only the exposed outlines and fills. Never draw a hidden notification or its content. */
final class NotificationStackPreview {
    private final NotificationCornerPath[] cards = {
            new NotificationCornerPath(), new NotificationCornerPath(), new NotificationCornerPath()
    };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    void draw(Canvas canvas, NotificationStackLayout layout, float center, float width,
              float radius, float density, int color, boolean night, float alpha) {
        int save = canvas.save();
        try {
            canvas.clipRect(center - width / 2, layout.bottom - 8 * density,
                    center + width / 2, layout.edge(layout.peeks) + 1);
            for (int depth = 0; depth <= layout.peeks; depth++) {
                float scale = NotificationStackLayout.width(depth);
                float half = width * scale / 2;
                float edge = layout.edge(depth);
                float r = radius * scale;
                Path card = cards[depth].update(center - half, edge - (layout.bottom - layout.top),
                        center + half, edge, r, r);
                if (depth > 0) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(color);
                    paint.setAlpha(Math.round(Color.alpha(color) * alpha * (depth == 1 ? .80f : .53f)));
                    canvas.drawPath(card, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    // Shade the contact edge on the rear layer only. On a light
                    // wallpaper two white fills otherwise read as a single tall card.
                    int shadow = canvas.save();
                    canvas.clipPath(card);
                    paint.setColor(Color.BLACK);
                    paint.setStrokeWidth(6 * density);
                    paint.setAlpha(Math.round(alpha * (depth == 1 ? 12 : 7)));
                    canvas.drawPath(cards[depth - 1].path, paint);
                    paint.setStrokeWidth(2 * density);
                    paint.setAlpha(Math.round(alpha * (depth == 1 ? 23 : 12)));
                    canvas.drawPath(cards[depth - 1].path, paint);
                    canvas.restoreToCount(shadow);
                    paint.setStrokeWidth(density);
                    paint.setColor(night ? Color.WHITE : Color.BLACK);
                    paint.setAlpha(Math.round(alpha * (depth == 1 ? 37 : 24)));
                    canvas.drawPath(card, paint);
                }
                // Never change the foreground, even with a fully transparent notification tint.
                if (depth < layout.peeks) canvas.clipOutPath(card);
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }
}
