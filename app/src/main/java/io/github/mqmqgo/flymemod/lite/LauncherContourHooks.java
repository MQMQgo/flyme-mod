package io.github.mqmqgo.flymemod.lite;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.*;

final class LauncherContourHooks {
    private static final String PREVIEW = "com.android.launcher3.folder.PreviewBackground";
    private static final String WIDGET = "com.meizu.flyme.launcher.widget.BaseFlymeAppWidgetHostView";
    private static final String SPRING = "com.meizu.flyme.launcher.popup.PopupContainerSpringAnimationSet";
    private static final String POPUP = "com.android.launcher3.popup.ArrowPopup";
    private final Consumer<Context> settings;
    private final BooleanSupplier folder, widget, menu, customRadius, icon, alignment;
    private final IntSupplier radiusDp;
    private final BiConsumer<String, Throwable> log;
    private final Field delegate, folderRadius, folderBlur, widgetBlur, widgetRadius,
            hideBlur, blurAlpha, blurVisible, arrow, menuRadius;
    private final Method folderBounds, widgetDragBounds, widgetScale, generatePath;
    private final Field springPopup, blurSmoothness, blurView, leftAligned, iconInfo, iconPixels, iconScale;
    private final Method anchorView, reorient, folderPreview;
    private final Class<?> folderIcon, bubbleTextView, floatingIconView, pressedWidget, widgetTitle;
    private final Method pressedWidgetBounds;
    private final Object customWidgetTag;
    private final Map<Drawable, IconMask> iconMasks = new WeakHashMap<>();
    private final Map<View, LauncherContourRenderer> renderers = new WeakHashMap<>();
    private final Map<View, SmoothShape> smoothShapes = new WeakHashMap<>();
    private final Map<View, WidgetMask> masks = new WeakHashMap<>();
    private final Map<View, Long> nextMaskScan = new WeakHashMap<>();
    private final Map<View, Integer> arrowVisibility = new WeakHashMap<>();
    private final Map<View, MenuContour> menus = new WeakHashMap<>();
    private final Set<View> hosts = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<View> errors = Collections.newSetFromMap(new WeakHashMap<>());
    private final Rect scratchRect = new Rect();
    private final RectF scratchRectF = new RectF();
    private final Matrix scratchTransform = new Matrix();
    private final Matrix scratchInverse = new Matrix();
    private LauncherMenuPillHooks menuPillHooks;
    private ContentObserver observer;

    LauncherContourHooks(ClassLoader loader, Consumer<Context> settings, BooleanSupplier folder,
            BooleanSupplier widget, BooleanSupplier menu, BooleanSupplier customRadius,
            BooleanSupplier icon, BooleanSupplier alignment, IntSupplier radiusDp, BiConsumer<String, Throwable> log) throws ReflectiveOperationException {
        this.settings = settings; this.folder = folder; this.widget = widget; this.menu = menu;
        this.customRadius = customRadius; this.icon = icon; this.alignment = alignment;
        this.radiusDp = radiusDp; this.log = log;
        Class<?> p = loader.loadClass(PREVIEW), w = loader.loadClass(WIDGET), a = loader.loadClass(POPUP);
        pressedWidget = loader.loadClass("com.meizu.flyme.launcher.widget.FlymeLauncherAppWidgetHostView");
        pressedWidgetBounds = pressedWidget.getMethod("getIconBounds", View.class, Rect.class);
        widgetTitle = loader.loadClass("com.meizu.flyme.launcher.widget.view.FlymeWidgetTitleContainer");
        customWidgetTag = loader.loadClass("com.meizu.flyme.launcher.utils.FlymeWidgetUtils")
                .getField("TAG_FLYME_WIDGET_CUSTOM_VIEW").get(null);
        folderIcon = loader.loadClass("com.android.launcher3.folder.FolderIcon");
        folderPreview = folderIcon.getMethod("getFolderBackground");
        bubbleTextView = loader.loadClass("com.android.launcher3.BubbleTextView");
        floatingIconView = loader.loadClass("com.android.launcher3.views.FloatingIconView");
        Class<?> fast = loader.loadClass("com.android.launcher3.icons.FastBitmapDrawable");
        fast.getDeclaredMethod("draw", Canvas.class);
        iconInfo = field(fast, "mBitmapInfo"); iconScale = field(fast, "mScale");
        iconPixels = field(loader.loadClass("com.android.launcher3.icons.BitmapInfo"), "icon");
        anchorView = a.getMethod("getAnchorView"); leftAligned = field(a, "mIsLeftAligned");
        reorient = a.getDeclaredMethod("orientAboutObject"); reorient.setAccessible(true);
        a.getDeclaredMethod("flymeOrientAboutObject", boolean.class, boolean.class);
        Class<?> spring = loader.loadClass(SPRING);
        springPopup = field(spring, "mPopupView");
        spring.getDeclaredMethod("animateOpen");
        Class<?> b = loader.loadClass("com.meizu.flyme.launcher.utils.BackgroundBlurUtils");
        delegate = field(p, "mInvalidateDelegate"); folderRadius = field(p, "mBackgroundCornerRadius");
        folderBlur = field(p, "mBlurUtils"); folderBounds = p.getMethod("getBackgroundBounds");
        widgetBlur = field(w, "mBlurUtils");
        widgetRadius = field(w, "mBackgroundCornerRadius"); hideBlur = field(w, "mForceHideBlur");
        blurSmoothness = field(b, "mSmoothness"); blurView = field(b, "mView");
        widgetDragBounds = w.getMethod("getWorkspaceVisualDragBounds", Rect.class);
        widgetScale = w.getMethod("getWidgetScale");
        generatePath = loader.loadClass("com.meizu.common.util.SmoothCornerPathGenerator").getMethod("genSmoothCornerPath",
                float.class, float.class, float.class, float.class, float.class, float.class, boolean.class);
        blurAlpha = field(b, "mAlpha"); blurVisible = field(b, "mVisible");
        arrow = field(a, "mArrow"); menuRadius = field(a, "mOutlineRadius");
        a.getMethod("showArrow", boolean.class);
        p.getDeclaredMethod("drawBackground", Canvas.class); w.getDeclaredMethod("draw", Canvas.class);
        a.getDeclaredMethod("onLayout", boolean.class, int.class, int.class, int.class, int.class);
    }

    void install(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize) throws ReflectiveOperationException {
        installer.hook(PREVIEW, "drawBackground", chain -> {
            Object result = chain.proceed();
            Object preview = chain.getThisObject();
            View host = (View) delegate.get(preview);
            if (host == null) return result;
            track(host);
            if (folder.getAsBoolean()) try {
                Rect r = (Rect) folderBounds.invoke(preview);
                float radius = customRadius.getAsBoolean() ? FolderAppearanceHooks.boundedRadius(
                        radiusDp.getAsInt(), density(host), r.width(), r.height()) : folderRadius.getFloat(preview);
                Object blur = folderBlur.get(preview);
                scratchRectF.set(r);
                drawSurface(host, (Canvas) chain.getArg(0), scratchRectF, radius, alpha(blur), blur,
                        ContourInnerLight.SCENE_LAUNCHER_CARD);
            } catch (Exception | LinkageError e) { report(host, e); }
            return result;
        }, Canvas.class);
        installer.hook(WIDGET, "dispatchDraw", chain -> {
            Object result = chain.proceed();
            ViewGroup host = (ViewGroup) chain.getThisObject(); track(host);
            if (!widget.getAsBoolean()) return result;
            try {
                Canvas canvas = (Canvas) chain.getArg(0);
                Object blur = widgetBlur.get(host);
                if (blur != null) {
                    if (!hideBlur.getBoolean(host)) {
                        widgetDragBounds.invoke(host, scratchRect);
                        float scale = ((Number) widgetScale.invoke(host)).floatValue();
                        int x = (int)(scratchRect.width()*(1f-scale)/2f), y = (int)(scratchRect.height()*(1f-scale)/2f);
                        scratchRect.inset(x+(int)(host.getPaddingLeft()*scale), y+(int)(host.getPaddingTop()*scale),
                                x+(int)(host.getPaddingRight()*scale), y+(int)(host.getPaddingBottom()*scale));
                        scratchRectF.set(scratchRect);
                        drawSurface(host, canvas, scratchRectF, widgetRadius.getFloat(host), alpha(blur), blur,
                                ContourInnerLight.SCENE_LAUNCHER_WIDGET);
                    }
                } else drawWidgetMask(host, canvas);
            } catch (Exception | LinkageError e) { report(host, e); }
            return result;
        }, Canvas.class);
        installer.hook(WIDGET, "onLayout", chain -> {
            View host = (View) chain.getThisObject();
            int prevW = host.getWidth(), prevH = host.getHeight();
            Object result = chain.proceed();
            if (host.getWidth() != prevW || host.getHeight() != prevH) masks.remove(host);
            return result;
        }, boolean.class, int.class, int.class, int.class, int.class);
        installer.hook(WIDGET, "updateAppWidget", chain -> {
            masks.remove((View) chain.getThisObject()); return chain.proceed();
        }, android.widget.RemoteViews.class);
        try {
            menuPillHooks = new LauncherMenuPillHooks(loader, menu, menuRadius, log);
            menuPillHooks.install(loader, installer, deoptimize);
        } catch (ReflectiveOperationException | RuntimeException error) {
            log.accept("Cannot initialize launcher menu pill hooks", error);
        }
        installer.hook(POPUP, "onLayout", chain -> {
            Object result = chain.proceed();
            View host = (View) chain.getThisObject();
            MenuContour contour = menus.get(host);
            if (contour == null) {
                contour = new MenuContour(host); menus.put(host, contour); host.getOverlay().add(contour);
            }
            contour.setBounds(0, 0, host.getWidth(), host.getHeight());
            track(host);
            suppressArrow(host, false);
            if (menuPillHooks != null) menuPillHooks.syncPopup(host);
            if (alignment.getAsBoolean()) alignFolderMenu(host);
            return result;
        }, boolean.class, int.class, int.class, int.class, int.class);
        installer.hook(POPUP, "showArrow", chain -> {
            Object result = chain.proceed();
            suppressArrow((View) chain.getThisObject(), true);
            return result;
        }, boolean.class);
        installer.hook(SPRING, "animateOpen", chain -> {
            Object result = chain.proceed();
            View popup = (View) springPopup.get(chain.getThisObject());
            track(popup); suppressArrow(popup, true);
            if (menuPillHooks != null) menuPillHooks.syncPopup(popup);
            return result;
        });
        installer.hook(POPUP, "addArrow", chain -> {
            Object result = chain.proceed();
            suppressArrow((View) chain.getThisObject(), true);
            return result;
        });
        installer.hook(POPUP, "flymeOrientAboutObject", chain -> {
            Object result = chain.proceed();
            View popup = (View) chain.getThisObject(); track(popup);
            if (alignment.getAsBoolean()) alignFolderMenu(popup);
            return result;
        }, boolean.class, boolean.class);
        installer.hook("com.android.launcher3.icons.FastBitmapDrawable", "draw", chain -> {
            Object result = chain.proceed();
            if (!icon.getAsBoolean() && observer != null) {
                Drawable drawable = (Drawable) chain.getThisObject();
                if (drawable.getCallback() instanceof View host && !hosts.contains(host)
                        && (bubbleTextView.isInstance(host)
                        || host instanceof ImageView && floatingIconView.isInstance(host.getParent()))) {
                    hosts.add(host);
                }
                return result;
            }
            Drawable drawable = (Drawable) chain.getThisObject();
            if(IconContourDrawScope.isRaw() || LauncherPreviewContourHooks.drawsTransitionIcon())return result;
            if (!(drawable.getCallback() instanceof View host) || !(bubbleTextView.isInstance(host)
                    || host instanceof ImageView && floatingIconView.isInstance(host.getParent()))) return result;
            track(host);
            if (icon.getAsBoolean()) try { drawIcon(host, drawable, (Canvas)chain.getArg(0)); }
            catch (Exception | LinkageError error) { report(host, error); }
            return result;
        }, Canvas.class);
        new LauncherIconSurfaceContourHooks(loader, settings, icon, log).install(installer, deoptimize);
        Class<?> drag = loader.loadClass("com.android.launcher3.dragndrop.DragView");
        Field dragMask = field(drag, "mScaledMaskPath");
        Method dragDraw = drag.getDeclaredMethod("draw", Canvas.class);
        installer.hook(drag.getName(), "draw", chain -> {
            Object result = chain.proceed();
            View host = (View) chain.getThisObject();
            Canvas canvas = (Canvas) chain.getArg(0);
            if (IconContourDrawScope.isRaw() || !canvas.isHardwareAccelerated()) return result;
            track(host);
            if (!icon.getAsBoolean()) return result;
            try {

                Path path = (Path) dragMask.get(host);
                if (path == null || path.isEmpty() || host.getWidth() <= 0 || host.getHeight() <= 0) return result;
                scratchRectF.set(0, 0, host.getWidth(), host.getHeight());
                renderer(host).drawSurface(host, canvas, scratchRectF, 0f, 1f, path,
                        ContourInnerLight.SCENE_LAUNCHER_ICON);
            } catch (Exception | LinkageError error) { report(host, error); }
            return result;
        }, Canvas.class);
        deoptimize.accept(dragDraw);
        for (String method : new String[]{"setAlpha", "setVisible"}) {
            installer.hook("com.meizu.flyme.launcher.utils.BackgroundBlurUtils", method, chain -> {
                Object result = chain.proceed();
                if (folder.getAsBoolean() && blurView.get(chain.getThisObject()) instanceof View view
                        && folderIcon.isInstance(view)) {

                    view.postInvalidateOnAnimation();
                }
                return result;
            }, method.equals("setAlpha") ? float.class : boolean.class);
        }
        // Avoid compiled callers bypassing the small draw/layout/visibility methods without deoptimizing unrelated methods.
        deoptimizeByName(loader, deoptimize, PREVIEW, "drawBackground", "draw");
        deoptimizeByName(loader, deoptimize, "com.android.launcher3.folder.FolderIcon", "dispatchDraw", "onDraw", "draw");
        deoptimizeByName(loader, deoptimize, WIDGET, "dispatchDraw", "draw", "onLayout", "updateAppWidget");
        deoptimizeByName(loader, deoptimize, "com.android.launcher3.widget.LauncherAppWidgetHostView", "dispatchDraw", "draw", "onLayout", "updateAppWidget");
        deoptimizeByName(loader, deoptimize, "com.meizu.flyme.launcher.widget.FlymeLauncherAppWidgetHostView", "dispatchDraw", "draw", "onLayout", "updateAppWidget");
        deoptimizeByName(loader, deoptimize, POPUP, "onLayout", "showArrow", "addArrow", "flymeOrientAboutObject", "orientAboutObject");
        deoptimizeByName(loader, deoptimize, "com.android.launcher3.popup.PopupContainerWithArrow", "onLayout", "showArrow", "addArrow", "orientAboutObject");
        deoptimizeByName(loader, deoptimize, SPRING, "animateOpen");
        deoptimizeByName(loader, deoptimize, "com.meizu.flyme.launcher.popup.PopupContainerSpringAnimationSet$$ExternalSyntheticLambda0", "run", "onAnimationStart", "onAnimationEnd");
        deoptimizeByName(loader, deoptimize, "com.android.launcher3.icons.FastBitmapDrawable", "draw");
        deoptimizeByName(loader, deoptimize, "com.android.launcher3.BubbleTextView", "onDraw", "draw");
        deoptimizeByName(loader, deoptimize, "com.meizu.flyme.launcher.utils.BackgroundBlurUtils", "setAlpha", "setVisible");
        for (Method method : ViewGroup.class.getDeclaredMethods()) {
            if (method.getName().equals("dispatchDraw")) deoptimize.accept(method);
        }
    }

    private static void deoptimizeByName(ClassLoader loader, Consumer<Method> deoptimize, String className, String... names)
            throws ClassNotFoundException {
        for (Method method : loader.loadClass(className).getDeclaredMethods()) {
            String methodName = method.getName();
            for (String target : names) {
                if (methodName.equals(target)) {
                    deoptimize.accept(method);
                    break;
                }
            }
        }
    }

    private void track(View host) {
        hosts.add(host);
        if (observer != null) return;
        Context ctx = host.getContext().getApplicationContext(); settings.accept(ctx);
        observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override public void onChange(boolean selfChange) {
                settings.accept(ctx);
                refresh();
            }
        };
        ctx.getContentResolver().registerContentObserver(ModuleSettings.URI, false, observer);
    }

    void refresh() {
        // Style changes reuse the same silhouettes. Layout and RemoteViews updates invalidate widgets.
        if (!widget.getAsBoolean()) {
            masks.clear();
            nextMaskScan.clear();
        }
        if (!icon.getAsBoolean()) iconMasks.clear();
        for (View view : new ArrayList<>(hosts)) if (view != null) {
            if (arrow.getDeclaringClass().isInstance(view)) {
                try {
                    suppressArrow(view, false);
                    MenuContour overlay = menus.get(view);
                    if (overlay != null) overlay.invalidateSelf();
                    if (menuPillHooks != null) menuPillHooks.syncPopup(view);
                    if (view.isAttachedToWindow()) reorient.invoke(view);
                }
                catch (ReflectiveOperationException e) { report(view, e); }
            }
            view.invalidate();
        }
    }

    private void suppressArrow(View host, boolean nativeUpdated) throws IllegalAccessException {
        View pointer = (View) arrow.get(host);
        if (menu.getAsBoolean()) {
            if (nativeUpdated || !arrowVisibility.containsKey(host)) arrowVisibility.put(host, pointer.getVisibility());
            pointer.setVisibility(View.INVISIBLE);
        } else {
            Integer previous = arrowVisibility.remove(host);
            if (previous != null && !nativeUpdated) pointer.setVisibility(previous);
        }
    }

    private float alpha(Object blur) throws IllegalAccessException {
        return blur == null ? 1f : blurVisible.getBoolean(blur) ? blurAlpha.getFloat(blur) : 0f;
    }
    private void report(View host, Throwable error) {
        if (errors.add(host)) log.accept("Cannot render launcher background contour", error);
    }
    private static float density(View v) { return v.getResources().getDisplayMetrics().density; }
    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field f = type.getDeclaredField(name); f.setAccessible(true); return f;
    }

    private LauncherContourRenderer renderer(View host) throws Exception {
        LauncherContourRenderer renderer = renderers.get(host);
        if (renderer == null) { renderer = new LauncherContourRenderer(host); renderers.put(host, renderer); }
        return renderer;
    }
    private static final class SmoothShape {
        int width, height; float radius, smoothness; Path path;
    }
    private void drawSurface(View host, Canvas canvas, RectF bounds, float radius, float alpha, Object blur,
                             int scene) throws Exception {
        if (bounds.isEmpty() || alpha <= 0) return;
        LauncherContourRenderer renderer = renderer(host);
        Path path = null;
        float smoothness = blur == null ? 0 : blurSmoothness.getFloat(blur);
        if (smoothness > 0) {
            SmoothShape shape = smoothShapes.computeIfAbsent(host, key -> new SmoothShape());
            int width = Math.round(bounds.width()), height = Math.round(bounds.height());
            if (shape.path == null || shape.width != width || shape.height != height
                    || shape.radius != radius || shape.smoothness != smoothness) {
                shape.path = (Path) generatePath.invoke(null, 0f, 0f, (float)width, (float)height, smoothness, radius, false);
                shape.width = width; shape.height = height; shape.radius = radius; shape.smoothness = smoothness;
            }
            path = shape.path;
        }
        renderer.drawSurface(host, canvas, bounds, radius, alpha, path, scene);
    }

    private final class MenuContour extends Drawable {
        private final WeakReference<View> owner;
        MenuContour(View host) { owner = new WeakReference<>(host); }
        @Override public void draw(Canvas canvas) {
            View host = owner.get(); if (host == null || !menu.getAsBoolean()) return;
            try { renderer(host).drawMenu(host, canvas, new RectF(0, 0, host.getWidth(), host.getHeight()),
                    menuRadius.getFloat(host)); }
            catch (Exception | LinkageError e) { report(host, e); }
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private void alignFolderMenu(View popup) {
        try {
            View folder = (View) anchorView.invoke(popup);
            if (!folderIcon.isInstance(folder) || !(popup.getParent() instanceof ViewGroup parent)) return;
            Rect rect = (Rect) folderBounds.invoke(folderPreview.invoke(folder));
            RectF visible = new RectF(rect);
            Matrix transform = new Matrix(), inverse = new Matrix();
            folder.transformMatrixToGlobal(transform); parent.transformMatrixToGlobal(inverse);
            if (!inverse.invert(inverse)) return;
            transform.postConcat(inverse); transform.mapRect(visible);
            Rect insets = (Rect) parent.getClass().getMethod("getInsets").invoke(parent);
            boolean left = leftAligned.getBoolean(popup);
            float width = popup.getMeasuredWidth();
            float start = visible.left, end = visible.right-width;
            float x = left ? start : end;
            if (x < insets.left || x+width > parent.getWidth()-insets.right) {
                float other = left ? end : start;
                if (other >= insets.left && other+width <= parent.getWidth()-insets.right) {
                    x = other; left = !left;
                }
            }
            x = Math.max(insets.left, Math.min(x, parent.getWidth()-insets.right-width));
            leftAligned.setBoolean(popup, left); popup.setX(x);
            View pointer = (View) arrow.get(popup);
            pointer.setX(visible.centerX()-pointer.getMeasuredWidth()/2f);
        } catch (ReflectiveOperationException | RuntimeException error) { report(popup, error); }
    }
    private static final class IconMask {
        final Bitmap source;
        final LauncherContourRenderer.IconLayers layers;
        final int generation, width, height;
        final float density;
        IconMask(Bitmap source, LauncherContourRenderer.IconLayers layers, Rect bounds, float density) {
            this.source = source; this.layers = layers; generation = source.getGenerationId();
            width=bounds.width(); height=bounds.height(); this.density=density;
        }
    }
    private void drawIcon(View host, Drawable drawable, Canvas canvas) throws Exception {
        Bitmap source = (Bitmap) iconPixels.get(iconInfo.get(drawable));
        Rect bounds = drawable.getBounds();
        if (source == null || source.isRecycled() || bounds.isEmpty() || !canvas.isHardwareAccelerated()) return;
        IconMask cache = iconMasks.get(drawable);
        float density = density(host);
        if (cache == null || cache.source != source || cache.generation != source.getGenerationId()
                || cache.width != bounds.width() || cache.height != bounds.height() || cache.density != density) {
            // Launcher stores the actual themed/icon-pack silhouette in BitmapInfo.icon.
            Bitmap readable = source.getConfig() == Bitmap.Config.HARDWARE ? source.copy(Bitmap.Config.ARGB_8888, false) : source;
            int w=readable.getWidth(), h=readable.getHeight();
            int[] pixels=new int[w*h]; readable.getPixels(pixels,0,w,0,0,w,h);
            if (readable != source) readable.recycle();
            var layers = new LauncherContourRenderer.IconLayers(pixels, w, h, density, bounds.width());
            cache = new IconMask(source, layers, bounds, density);
            iconMasks.put(drawable, cache);
        }
        int save=canvas.save(); float scale=iconScale.getFloat(drawable);
        canvas.scale(scale,scale,bounds.exactCenterX(),bounds.exactCenterY());
        try {
            scratchRectF.set(bounds);
            renderer(host).drawIcon(host.getContext(), canvas, scratchRectF, drawable.getAlpha() / 255f, cache.layers);
        } finally { canvas.restoreToCount(save); }
    }

    private static final class WidgetMask {
        final WeakReference<View> target;
        final Drawable background;
        final int width, height;
        final float density;
        final Bitmap edge;
        WidgetMask(View view, Bitmap edge) {
            target = new WeakReference<>(view); background = surface(view);
            density = density(view);
            width = view.getWidth(); height = view.getHeight(); this.edge = edge;
        }
    }
    private void drawWidgetMask(ViewGroup host, Canvas canvas) throws Exception {
        WidgetMask mask = masks.get(host);
        if (mask == null && masks.containsKey(host)) {
            if (android.os.SystemClock.uptimeMillis() < nextMaskScan.getOrDefault(host, 0L)) return;
            masks.remove(host);
        }
        View target = mask == null ? null : mask.target.get();
        if (target == null || surface(target) != mask.background || density(target) != mask.density
                || target.getWidth() != mask.width || target.getHeight() != mask.height) {
            List<View> candidates = new ArrayList<>(); collect(host, candidates);
            candidates.sort((a, b) -> Long.compare((long)b.getWidth()*b.getHeight(), (long)a.getWidth()*a.getHeight()));
            mask = null;
            for (View v : candidates) {
                Bitmap edge = backgroundMask(v);
                if (edge != null) { mask = new WidgetMask(v, edge); break; }
            }
            if (mask == null) {
                masks.put(host, null); nextMaskScan.put(host, android.os.SystemClock.uptimeMillis()+500L); return;
            }
            masks.put(host, mask); target = mask.target.get();
        }
        if (target == null || !target.isShown()) return;
        scratchTransform.reset(); scratchInverse.reset();
        target.transformMatrixToGlobal(scratchTransform); host.transformMatrixToGlobal(scratchInverse);
        if (!scratchInverse.invert(scratchInverse)) return;
        scratchTransform.postConcat(scratchInverse);
        float alpha = 1f;
        for (View v = target; v != host; ) {
            alpha *= v.getAlpha(); if (!(v.getParent() instanceof View parent)) return; v = parent;
        }
        int save = canvas.save();
        try {
            if (pressedWidget.isInstance(host) && target != host) {
                // Flyme drawChild applies this scale outside the child View matrix.
                View content = target;
                while (content.getParent() instanceof View parent && parent != host) content = parent;
                if (!widgetTitle.isInstance(content) && !customWidgetTag.equals(content.getTag())) {
                    pressedWidgetBounds.invoke(host, content, scratchRect);
                    float scale = ((Number)widgetScale.invoke(host)).floatValue();
                    canvas.scale(scale, scale, scratchRect.exactCenterX(), scratchRect.exactCenterY());
                }
            }
            canvas.concat(scratchTransform);
            scratchRectF.set(0, 0, mask.width, mask.height);
            renderer(host).drawWidgetMask(host, canvas, scratchRectF, alpha, mask.edge);
        } finally { canvas.restoreToCount(save); }
    }
    private static void collect(View v, List<View> candidates) {
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0) return;
        if (surface(v) != null && v.getWidth() > 0 && v.getHeight() > 0) candidates.add(v);
        if (v instanceof ViewGroup group) for (int i=0; i<group.getChildCount(); i++) collect(group.getChildAt(i), candidates);
    }
    private static Drawable surface(View view) {
        Drawable background = view.getBackground();
        return background != null ? background : view instanceof ImageView image ? image.getDrawable() : null;
    }
    private static Bitmap backgroundMask(View view) {
        Drawable drawable = surface(view);
        float scale = Math.min(1f, 512f / Math.max(view.getWidth(), view.getHeight()));
        int w = Math.max(1, Math.round(view.getWidth()*scale)), h = Math.max(1, Math.round(view.getHeight()*scale));
        Bitmap sample = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sample); canvas.scale(scale, scale);
        Rect saved = new Rect(drawable.getBounds());
        try {
            if (view.getBackground() == null && view instanceof ImageView image) {
                canvas.translate(view.getPaddingLeft(), view.getPaddingTop());
                canvas.concat(image.getImageMatrix());
                drawable.draw(canvas);
            } else {
                drawable.setBounds(0, 0, view.getWidth(), view.getHeight()); drawable.draw(canvas);
            }
        } finally { drawable.setBounds(saved); }
        int[] pixels = new int[w*h]; sample.getPixels(pixels, 0, w, 0, 0, w, h); sample.recycle();
        int filled = 0;
        for (int pixel : pixels) if ((pixel >>> 24) >= 8) filled++;
        // Both opaque and translucent backgrounds qualify; sparse glyphs do not.
        if (filled < pixels.length*.5) return null;
        return Bitmap.createBitmap(IconContourPixels.widgetMask(pixels, w, h, 2f * density(view) * scale),
                w, h, Bitmap.Config.ARGB_8888);
    }
}
