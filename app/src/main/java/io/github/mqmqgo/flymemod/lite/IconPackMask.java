package io.github.mqmqgo.flymemod.lite;

import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import java.util.Locale;
import org.xmlpull.v1.XmlPullParser;

/** Standard appfilter layers. Read in the module, composed on each client's icon worker. */
final class IconPackMask {
    int back, mask, front;
    float scale;

    void read(XmlPullParser xml, Resources resources, String pack) {
        switch (xml.getName().toLowerCase(Locale.ROOT)) {
            case "iconback" -> back = image(xml, resources, pack);
            case "iconmask" -> mask = image(xml, resources, pack);
            case "iconupon" -> front = image(xml, resources, pack);
            case "scale" -> {
                String value = xml.getAttributeValue(null, "factor");
                if (value == null) return;
                try {
                    float factor = Float.parseFloat(value);
                    if (factor >= .1f && factor <= 2f) scale = factor;
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    private static int image(XmlPullParser xml, Resources res, String pkg) {
        for (int i = 0; i < xml.getAttributeCount(); i++) {
            if (!xml.getAttributeName(i).startsWith("img")) continue;
            if (xml instanceof XmlResourceParser compiled) {
                int id = compiled.getAttributeResourceValue(i, 0);
                if (id != 0) return id;
            }
            String value = xml.getAttributeValue(i);
            if (value == null || value.isEmpty()) continue;
            String name = ColorOsIconPackCatalog.resourceName(value);
            int id = resource(res, pkg, name);
            if (id != 0) return id;
        }
        return 0;
    }

    static int resource(Resources res, String pkg, String name) {
        int id = res.getIdentifier(name, "drawable", pkg);
        return id != 0 ? id : res.getIdentifier(name, "mipmap", pkg);
    }

    static Drawable original(PackageManager pm, String pkg, String component)
            throws PackageManager.NameNotFoundException {
        // Never receive an app's pixels over the exported provider. Resolve its unbadged
        // source under the caller's own package visibility and user, outside the UI thread.
        ApplicationInfo app = pm.getApplicationInfo(pkg, 0);
        int id = app.icon;
        ComponentName entry = component == null ? null : ComponentName.unflattenFromString(component);
        if (entry != null && pkg.equals(entry.getPackageName())) {
            try {
                ActivityInfo info = pm.getActivityInfo(entry, 0);
                if (info.icon != 0) id = info.icon;
            } catch (PackageManager.NameNotFoundException ignored) {}
        }
        return id == 0 ? null : pm.getDrawable(pkg, id, app);
    }

    static Bitmap compose(Drawable source, Bitmap mask, Bitmap back, Bitmap front,
                          float scale, int inset, int density) {
        if (source == null || mask == null) return null;
        int size = mask.getWidth();
        Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        result.setDensity(density);
        Canvas canvas = new Canvas(result);
        Rect full = new Rect(0, 0, size, size);
        int padding = scale > 0f ? Math.round((1f - scale) * size * .5f) : inset;
        Rect box = new Rect(padding, padding, size - padding, size - padding);
        if (back == null) canvas.drawColor(Color.WHITE);
        // AdaptiveIconDrawable.draw() would bake in the device's own outline first.
        if (source instanceof AdaptiveIconDrawable adaptive) {
            int extra = Math.round(box.width() * AdaptiveIconDrawable.getExtraInsetFraction());
            box.inset(-extra, -extra);
            int save = canvas.save();
            canvas.clipRect(padding, padding, size - padding, size - padding);
            draw(canvas, adaptive.getBackground(), box);
            draw(canvas, adaptive.getForeground(), box);
            canvas.restoreToCount(save);
        } else {
            int w = source.getIntrinsicWidth(), h = source.getIntrinsicHeight();
            if (w > 0 && h > 0 && w != h) {
                if (w > h) box.inset(0, Math.round(box.height() * (1f - (float) h / w) * .5f));
                else box.inset(Math.round(box.width() * (1f - (float) w / h) * .5f), 0);
            }
            draw(canvas, source, box);
        }
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        canvas.drawBitmap(mask, null, full, paint);
        if (back != null) {
            paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OVER));
            canvas.drawBitmap(back, null, full, paint);
        }
        if (front != null) canvas.drawBitmap(front, null, full, null);
        return result;
    }

    private static void draw(Canvas canvas, Drawable drawable, Rect box) {
        if (drawable == null) return;
        Rect before = drawable.copyBounds();
        try {
            drawable.setBounds(box);
            drawable.draw(canvas);
        } finally {
            drawable.setBounds(before);
        }
    }
}
