package io.github.mqmqgo.flymemod.lite;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;

/** Geometry in the popup row's coordinate system, shared by the fill and the glass region. */
final class HeadsUpBackdrop {
    final HeadsUpStatus status = new HeadsUpStatus();
    final TileBackdropBatch.Popup window = new TileBackdropBatch.Popup(status);
    final Rect bounds = new Rect();
    final Rect clip = new Rect();
    float radius;
    float alpha;
    boolean rendering;
    boolean inlineBackground, awaitingChild, missingChildHook;
    View surface;
    private final RectF mapped = new RectF();
    private final int[] location = new int[2];
    private final float[] origin = new float[2];
    private final Outline outline = new Outline();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect drawnBounds = new Rect(), drawnClip = new Rect();
    private float drawnRadius;
    private int drawnColor;

    HeadsUpBackdrop() {
        // Replace the native background already drawn by View.draw(). SRC_OVER
        // would leave an opaque base underneath even with the slider at zero.
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
    }

    static boolean visible(View host, View child) {
        if (child == null || child == host || child.getWidth() <= 0 || child.getHeight() <= 0) return false;
        for (View current = child; current != host; ) {
            if (current.getVisibility() != View.VISIBLE || current.getAlpha() <= 0
                    || !(current.getParent() instanceof View parent)) return false;
            current = parent;
        }
        return true;
    }

    void measure(View host, int actualHeight, int clipTop, int clipBottom, float corner,
            View child, Rect surfaceBounds, int drawableAlpha, Drawable push, boolean independent) {
        surface = child;
        int width = host.getWidth(), height = host.getHeight();
        radius = corner;
        alpha = 1f;
        if (child != null) {
            if (surfaceBounds != null && !surfaceBounds.isEmpty()) mapped.set(surfaceBounds);
            else mapped.set(0, 0, child.getWidth(), child.getHeight());
            // Push backgrounds can be nested in a translated wrapper during the
            // entrance animation. The compositor already tracks the row itself.
            for (View current = child; current != host; ) {
                if (!(current.getParent() instanceof View parent)) { bounds.setEmpty(); return; }
                current.getMatrix().mapRect(mapped);
                mapped.offset(current.getLeft() - parent.getScrollX(), current.getTop() - parent.getScrollY());
                alpha *= current.getAlpha();
                current = parent;
            }
            mapped.round(bounds);
            if (drawableAlpha >= 0) alpha *= Math.min(255, drawableAlpha) / 255f;
        } else {
            bounds.set(0, 0, width, height);
            Drawable drawable = push != null ? push : host.getBackground();
            if (drawable != null) {
                outline.setEmpty();
                drawable.getOutline(outline);
                if (radius <= 0f) radius = outline.getRadius();
                if (radius <= 0f && drawable instanceof GradientDrawable gradient)
                    radius = gradient.getCornerRadius();
                Rect nativeBounds = drawable.getBounds();
                if (!nativeBounds.isEmpty()) bounds.set(nativeBounds);
            }
        }

        // A separate push surface can be fully visible after the shade has
        // clipped its own list row down to zero. Keep real partial swipe clips.
        int listHeight = Math.min(height, actualHeight);
        clip.set(0, Math.max(0, clipTop), width, listHeight - Math.max(0, clipBottom));
        if (independent && (clip.isEmpty() || !Rect.intersects(bounds, clip))) {
            clip.set(0, 0, width, height);
        } else height = listHeight;
        if (alpha <= 0f || !bounds.intersect(0, 0, width, height) || !clip.intersect(bounds)) {
            bounds.setEmpty();
            return;
        }
        float shortSide = Math.min(bounds.width(), bounds.height());
        if (!(radius > 0f)) radius = Math.min(26f * host.getResources().getDisplayMetrics().density,
                shortSide * 0.27f);
        radius = Math.min(radius, shortSide * 0.5f);
    }

    // Use window coordinates, never screen coordinates. The child transforms are
    // already included in bounds, so only apply the row and its ancestors here.
    boolean mapToWindow(View host, Matrix toRoot, RectF visible) {
        Matrix rootMatrix = host.getRootView().getMatrix();
        if (!rootMatrix.isIdentity()) toRoot.postConcat(rootMatrix);
        if (!toRoot.rectStaysRect()) return false;
        host.getLocationInWindow(location);
        origin[0] = origin[1] = 0;
        toRoot.mapPoints(origin);
        toRoot.postTranslate(location[0] - origin[0], location[1] - origin[1]);
        mapped.set(bounds);
        toRoot.mapRect(mapped);
        mapped.round(window.bounds);
        if (window.bounds.isEmpty()) return false;
        window.clip.set(visible);
        toRoot.mapRect(window.clip);
        window.radius = radius * Math.min(mapped.width() / bounds.width(), mapped.height() / bounds.height());
        return window.clip.intersect(window.bounds.left, window.bounds.top, window.bounds.right, window.bounds.bottom);
    }

    void updateFill(View host, int color) {
        int tint = (color & 0xffffff) | (Math.round((color >>> 24) * alpha) << 24);
        if (drawnColor == tint && drawnRadius == radius && drawnBounds.equals(bounds) && drawnClip.equals(clip)) return;
        drawnBounds.set(bounds);
        drawnClip.set(clip);
        drawnRadius = radius;
        drawnColor = tint;
        paint.setColor(tint);
        if (rendering) host.invalidate();
    }

    boolean isBackgroundOnly(View child) {
        // A push view may sit in a wrapper. Never skip a container holding
        // another child, or a content subtree used as the blur target.
        if (surface == null) return false;
        while (child != surface && child instanceof ViewGroup wrapper && wrapper.getChildCount() == 1)
            child = wrapper.getChildAt(0);
        return child == surface && (!(child instanceof ViewGroup group) || group.getChildCount() == 0);
    }

    void drawFill(Canvas canvas) {
        int save = canvas.save();
        try {
            canvas.clipRect(clip);
            canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, paint);
            status.drewFill();
        } finally {
            canvas.restoreToCount(save);
        }
    }
}
