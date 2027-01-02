package io.github.mqmqgo.flymemod.lite;

import android.graphics.Matrix;
import android.graphics.RectF;
import android.view.ViewGroup;

/** Walk from a backdrop to its parents, mapping each native clip back to local coordinates. */
final class BackdropTransform {
    private final Matrix forward = new Matrix(), inverse = new Matrix();
    private final float[] values = new float[9];
    private final RectF scratch = new RectF();
    private boolean transformed;
    private float x, y;

    void reset() {
        transformed = false;
        x = y = 0;
    }

    boolean advance(Matrix child, int dx, int dy) {
        if (!transformed) {
            if (child.isIdentity()) {
                x += dx;
                y += dy;
                return true;
            }
            // QS translates several ancestors at once during a swipe. A translation
            // need not force a matrix concat, inverse and map for every parent above it.
            child.getValues(values);
            if (values[Matrix.MSCALE_X] == 1 && values[Matrix.MSCALE_Y] == 1
                    && values[Matrix.MSKEW_X] == 0 && values[Matrix.MSKEW_Y] == 0
                    && values[Matrix.MPERSP_0] == 0 && values[Matrix.MPERSP_1] == 0
                    && values[Matrix.MPERSP_2] == 1) {
                x += values[Matrix.MTRANS_X] + dx;
                y += values[Matrix.MTRANS_Y] + dy;
                return true;
            }
            forward.setTranslate(x, y);
            transformed = true;
        }
        forward.postConcat(child);
        forward.postTranslate(dx, dy);
        return forward.invert(inverse);
    }

    Matrix toAncestor() {
        if (!transformed) forward.setTranslate(x, y);
        return forward;
    }

    void toLocal(RectF rect) {
        if (transformed) inverse.mapRect(rect);
        else rect.offset(-x, -y);
    }

    void localVectors(float[] vectors) {
        if (transformed) inverse.mapVectors(vectors);
    }

    void intersect(RectF visible, float left, float top, float right, float bottom) {
        if (left < right && top < bottom) {
            if (!transformed) {
                if (visible.intersect(left - x, top - y, right - x, bottom - y)) return;
            } else {
                scratch.set(left, top, right, bottom);
                inverse.mapRect(scratch);
                if (visible.intersect(scratch)) return;
            }
        }
        visible.setEmpty();
    }

    void clipGroup(RectF visible, ViewGroup group, boolean forceBounds) {
        // Like ViewGroup.dispatchDraw, clipToPadding only acts with non-zero padding.
        // The unclipped wrapper behind a returning shade can briefly have zero height.
        boolean clip = group.getClipChildren() || forceBounds;
        if (group.getClipToPadding()) {
            int l = group.getPaddingLeft(), t = group.getPaddingTop();
            int r = group.getPaddingRight(), b = group.getPaddingBottom();
            int insets = l | t | r | b;
            if (insets != 0) {
                intersect(visible, l, t, group.getWidth() - r, group.getHeight() - b);
                if (insets > 0) return; // Already inside the frame unless an inset is negative.
            }
        }
        if (clip) intersect(visible, 0, 0, group.getWidth(), group.getHeight());
    }
}
