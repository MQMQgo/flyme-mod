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
        // These are the exposed backs of the stack, not the white fill of the
        // foreground card. A zero tint still needs a visible edge over wallpaper.
        int material = night ? color : daylight(color);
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
                    paint.setColor(material);
                    paint.setAlpha(Math.round(alpha * (depth == 1 ? 212 : 156)));
                    canvas.drawPath(card, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    // Contact shadow and a thin reflective lip. Keep both inside
                    // the edge so they never paint over text or the first card.
                    int shadow = canvas.save();
                    canvas.clipPath(card);
                    paint.setColor(Color.BLACK);
                    paint.setStrokeWidth(8 * density);
                    paint.setAlpha(Math.round(alpha * (depth == 1 ? 22 : 16)));
                    canvas.drawPath(cards[depth - 1].path, paint);
                    paint.setStrokeWidth(3 * density);
                    paint.setAlpha(Math.round(alpha * (depth == 1 ? 42 : 32)));
                    canvas.drawPath(cards[depth - 1].path, paint);
                    paint.setColor(Color.WHITE);
                    paint.setAlpha(Math.round(alpha * (night ? 55 : 128)));
                    canvas.drawPath(card, paint);
                    canvas.restoreToCount(shadow);
                    paint.setStrokeWidth(density);
                    paint.setColor(night ? Color.WHITE : Color.BLACK);
                    paint.setAlpha(Math.round(alpha * (depth == 1 ? 60 : 48)));
                    canvas.drawPath(card, paint);
                }
                // Never change the foreground, even with a fully transparent notification tint.
                if (depth < layout.peeks) canvas.clipOutPath(card);
            }
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private static int daylight(int color) {
        int tint = Color.alpha(color);
        int glass = 255 - tint;
        return Color.rgb((183 * glass + Color.red(color) * tint) / 255,
                (196 * glass + Color.green(color) * tint) / 255,
                (213 * glass + Color.blue(color) * tint) / 255);
    }
}
