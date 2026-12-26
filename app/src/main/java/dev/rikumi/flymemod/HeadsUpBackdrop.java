package dev.rikumi.flymemod;

import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** The popup moves with its row, even when Flyme detaches the shade's background view. */
final class HeadsUpBackdrop {
    final Rect bounds = new Rect();
    final Rect clip = new Rect();
    float radius;
    float alpha;
    private final RectF mapped = new RectF();
    private final Outline outline = new Outline();

    void measure(View host, int actualHeight, int clipTop, int clipBottom, float corner,
            View surface, Rect surfaceBounds, int drawableAlpha) {
        int height = Math.min(host.getHeight(), actualHeight);
        int width = host.getWidth();
        bounds.set(0, 0, width, height);
        clip.set(0, Math.max(0, clipTop), width, height - Math.max(0, clipBottom));
        radius = corner;
        alpha = 1f;
        if (bounds.isEmpty() || clip.isEmpty()) {
            bounds.setEmpty();
            return;
        }
        if (surface != null && surface.getParent() == host && surface.getVisibility() == View.VISIBLE
                && surface.getWidth() > 0 && surface.getHeight() > 0) {
            // Include Flyme's side insets and swipe translation. The row's own
            // translation/scale is already tracked by the compositor.
            if (surfaceBounds != null && !surfaceBounds.isEmpty()) mapped.set(surfaceBounds);
            else mapped.set(0, 0, surface.getWidth(), surface.getHeight());
            surface.getMatrix().mapRect(mapped);
            mapped.offset(surface.getLeft() - host.getScrollX(), surface.getTop() - host.getScrollY());
            mapped.round(bounds);
            if (!bounds.intersect(0, 0, width, height)) bounds.setEmpty();
            alpha = surface.getAlpha() * Math.max(0, Math.min(255, drawableAlpha)) / 255f;
        } else {
            // Landscape popups draw directly on a LinearLayout. The other case is
            // a pinned row using a push background in place of NotificationBackgroundView.
            Drawable drawable = host.getBackground();
            if (drawable != null) {
                outline.setEmpty();
                drawable.getOutline(outline);
                if (radius <= 0f) radius = outline.getRadius();
                if (radius <= 0f && drawable instanceof GradientDrawable gradient)
                    radius = gradient.getCornerRadius();
                Rect nativeBounds = drawable.getBounds();
                if (!nativeBounds.isEmpty() && !bounds.intersect(nativeBounds)) bounds.setEmpty();
            }
        }
        if (bounds.isEmpty() || !clip.intersect(bounds)) {
            bounds.setEmpty();
            return;
        }
        float shortSide = Math.min(bounds.width(), bounds.height());
        if (!(radius > 0f)) radius = Math.min(26f * host.getResources().getDisplayMetrics().density,
                shortSide * 0.27f);
        radius = Math.min(radius, shortSide * 0.5f);
    }
}
