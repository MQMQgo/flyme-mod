package io.github.mqmqgo.flymemod.lite;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.ImageView;
import android.graphics.ColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.util.SparseBooleanArray;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

final class NotificationAppearanceHooks {
    // Flyme's native night-mode blur tint and opaque heads-up fallback.
    private static final int DARK_BLUR_COLOR = 0xB21A1A1A;
    private static final int DARK_SOLID_COLOR = 0xFF1A1A1A;
    private final Consumer<Context> settings;
    private final Supplier<NotificationFill> fill;
    private final BiConsumer<View, HeadsUpBackdrop> popupBackdrop;
    private final BooleanSupplier corners, dismissBackground, blurEnabled, shadeBackdropShrunk;
    private final IntSupplier percent, blurRadius;
    private final TileCornerHooks tileCorners;
    private final BiConsumer<String, Throwable> log;
    private final Class<?> rowClass, backgroundClass, mediaClass, landscapeClass, stackClass;
    private final Method wallpaperBlurRadiusMethod;
    private final Field wallpaperContextField;
    private WeakReference<Object> wallpaperManagerRef = new WeakReference<>(null);
    private int lastWallpaperNativeRadius = -1;
    private boolean applyingWallpaperBlur;
    private final Field stackExpanded;
    private final HeadsUpSignals signals;
    private final Field dedicatedBackground;
    private State drawingPopup;
    private ColorOsMaterialHooks materials;
    private final Field barState;
    private final Method actualHeight, clipTop, clipBottom;
    private final Field normalBackground, drawableAlpha;
    private final Field clipRadius, roundable, maxRadius, mediaRadius, pushBackground, flymeBackground, nativeBackground;
    private final Method rowBackground, mediaBackground, landscapeBackground, applyRoundness, tintNoBlur;
    private final ColorFilter dismissFilter = new PorterDuffColorFilter(0xFF808080, PorterDuff.Mode.SRC_ATOP);
    private final Map<Resources, SparseBooleanArray> dismissIds = new WeakHashMap<>();
    private final Map<ImageView, ColorFilter> dismissOriginals = new WeakHashMap<>();
    private final Map<Object, Float> headerRadii = new WeakHashMap<>();
    private final Map<View, Float> imageRadii = new WeakHashMap<>();
    private final Map<View, Float> maskRadii = new WeakHashMap<>();
    private final Map<View, WeakReference<State>> states = new WeakHashMap<>();
    private final Map<View, BackgroundCorners> backgroundCorners = new WeakHashMap<>();
    private final Map<View, NotificationCornerPath> clipPaths = new WeakHashMap<>();
    private final Method backgroundBounds;
    private final Field backgroundRadii, backgroundRadius;
    private Field headerRoundableState, headerViewField;
    private Method setMaxRadiusMethod, setRoundMethod;

    NotificationAppearanceHooks(ClassLoader loader, Consumer<Context> settings, Supplier<NotificationFill> fill,
            BiConsumer<View, HeadsUpBackdrop> popupBackdrop,
            BooleanSupplier dismissBackground, BooleanSupplier corners, IntSupplier percent,
            BooleanSupplier blurEnabled, IntSupplier blurRadius, BooleanSupplier shadeBackdropShrunk, TileCornerHooks tileCorners,
            BiConsumer<String, Throwable> log) throws ReflectiveOperationException {
        this.settings=settings; this.fill=fill; this.corners=corners;
        this.dismissBackground=dismissBackground;
        this.popupBackdrop=popupBackdrop;
        this.percent=percent; this.blurEnabled=blurEnabled; this.blurRadius=blurRadius; this.shadeBackdropShrunk=shadeBackdropShrunk; this.tileCorners=tileCorners; this.log=log;
        rowClass=loader.loadClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow");
        landscapeClass=loader.loadClass("com.flyme.notification.view.LandscapeHeadsUpNotificationView");
        stackClass=loader.loadClass("com.android.systemui.statusbar.notification.stack.NotificationStackScrollLayout");
        stackExpanded=stackClass.getField("mIsExpanded");
        signals = new HeadsUpSignals(rowClass);
        barState=optionalField(stackClass, "mStatusBarState");
        backgroundClass=loader.loadClass("com.android.systemui.statusbar.notification.row.NotificationBackgroundView");
        mediaClass=loader.loadClass("com.flyme.systemui.media.controls.ui.view.MediaCarouseTransitionLayout");
        clipRadius=rowClass.getField("mClipCornerRadius"); roundable=rowClass.getField("mRoundableState");
        maxRadius=loader.loadClass("com.android.systemui.statusbar.notification.RoundableState").getField("maxRadius");
        mediaRadius=mediaClass.getField("mClipCornerRadius");
        pushBackground = optionalField(rowClass, "mPushNotificationBg");
        Field dedicated = optionalField(rowClass, "mBackgroundFlymeHeadsup");
        dedicatedBackground = dedicated != null ? dedicated : optionalField(rowClass, "mBackgroundFlymeHeadsUp");
        flymeBackground=rowClass.getField("mBackgroundFlyme");
        nativeBackground=backgroundClass.getField("mBackground");
        actualHeight=optionalGetter(rowClass, "getActualHeight");
        clipTop=optionalGetter(rowClass, "getClipTopAmount");
        clipBottom=optionalGetter(rowClass, "getClipBottomAmount");
        normalBackground=optionalField(rowClass, "mBackgroundNormal");
        drawableAlpha=optionalField(backgroundClass, "mDrawableAlpha");
        rowBackground=rowClass.getMethod("setBackground"); mediaBackground=mediaClass.getMethod("setBackground");
        landscapeBackground=landscapeClass.getMethod("setBackground");
        applyRoundness=rowClass.getMethod("applyRoundnessAndInvalidate");
        tintNoBlur=backgroundClass.getMethod("setTintForNoBlur",int.class);
        backgroundBounds=backgroundClass.getMethod("calculateBackgroundBounds");
        backgroundRadii=backgroundClass.getField("mCornerRadii");
        backgroundRadius=backgroundClass.getField("mClipCornerRadius");
        Method wpBlurMethod = null;
        Field wpContextField = null;
        try {
            Class<?> wpClass = loader.loadClass("com.flyme.systemui.wallpaper.LockscreenWallpaperManager");
            wpBlurMethod = wpClass.getDeclaredMethod("setWallpaperBlurBgRadius", int.class);
            wpBlurMethod.setAccessible(true);
            wpContextField = wpClass.getDeclaredField("context");
            wpContextField.setAccessible(true);
        } catch (ReflectiveOperationException ignored) {}
        wallpaperBlurRadiusMethod = wpBlurMethod;
        wallpaperContextField = wpContextField;
    }
    private static Method optionalGetter(Class<?> type, String name) {
        try { return type.getMethod(name); }
        catch (NoSuchMethodException unavailable) { return null; }
    }
    private static Field optionalField(Class<?> type, String name) {
        return NotificationStackState.field(type, name);
    }
    private boolean enabled(View view) { return fill.get().enabled(night(view)); }
    private int color(View view, boolean blur, boolean popup) {
        return fill.get().color(night(view), blur, popup);
    }
    float radius(View view) {
        float side=tileCorners.cellSide(view);
        return side*Math.max(ModuleSettings.TILE_CORNER_PERCENT_MIN,Math.min(ModuleSettings.TILE_CORNER_PERCENT_MAX,percent.getAsInt()))/100f;
    }
    private static Object value(Field field, View row) throws IllegalAccessException {
        return field == null ? null : field.get(row);
    }
    private static View surface(View row, Field field) throws IllegalAccessException {
        return value(field, row) instanceof View child && HeadsUpBackdrop.visible(row, child) ? child : null;
    }
    private boolean hasPopupSurface(View row) throws IllegalAccessException {
        if (surface(row, dedicatedBackground) != null) return true;
        Object push = value(pushBackground, row);
        if (push instanceof View child) return HeadsUpBackdrop.visible(row, child);
        return push instanceof Drawable drawable && row.getBackground() == drawable && drawable.isVisible();
    }
    private View parentRow(View view) {
        for (View current = view; current != null; current = current.getParent() instanceof View p ? p : null) {
            if (rowClass.isInstance(current)) return current;
            if (stackClass.isInstance(current)) break;
        }
        return null;
    }
    private boolean target(View view) throws ReflectiveOperationException {
        if (backgroundClass.isInstance(view) || mediaClass.isInstance(view) || landscapeClass.isInstance(view)) return true;
        if (view == null || !fill.get().glass) return false;
        // Some Flyme builds install the cross-window blur directly on the
        // heads-up row or a plain push view. Never tint content or action views.
        View row = parentRow(view);
        return row != null && (view == row || value(pushBackground, row) == view
                || value(dedicatedBackground, row) == view) && floating(row);
    }
    private boolean floating(View view) throws ReflectiveOperationException {
        if (landscapeClass.isInstance(view)) return true;
        View row = parentRow(view);
        if (row == null) return false;
        boolean glass = fill.get().glass;
        for (View parent = row.getParent() instanceof View p ? p : null; parent != null;
                parent = parent.getParent() instanceof View p ? p : null) {
            if (glass && rowClass.isInstance(parent)) return false;
            if (!stackClass.isInstance(parent)) continue;
            boolean expanded = stackExpanded.getBoolean(parent);
            if (!glass) return !expanded && signals.pinnedOrLeaving(row);
            int bar = barState == null ? -1 : barState.getInt(parent);
            boolean separate = !expanded && bar == 0 && hasPopupSurface(row);
            return signals.floating(row, expanded, bar, separate);
        }
        if (!glass || !row.isAttachedToWindow()) return signals.pinnedOrLeaving(row);
        return signals.standalone(row, hasPopupSurface(row));
    }
    private boolean keepNativePopup(View view) {
        View host = landscapeClass.isInstance(view) ? view : parentRow(view);
        WeakReference<State> reference = states.get(host);
        State state = reference == null ? null : reference.get();
        return state == null || state.popup == null || !state.popup.rendering;
    }
    private boolean night(View view) {
        return (view.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }
    private int backgroundColor(View view,int nativeColor,boolean blur) throws ReflectiveOperationException {
        NotificationFill current = fill.get();
        boolean night = night(view);
        // With the switch off, preserve the exact native tint, including live notifications.
        if (!current.enabled(night)) return nativeColor;
        boolean popup = (current.glass || night) && floating(view);
        if (popup && current.glass && keepNativePopup(view)) return nativeColor;
        // The opaque heads-up fallback belongs to the original dark theme only.
        if (!current.glass && night && popup) return blur ? DARK_BLUR_COLOR : DARK_SOLID_COLOR;
        return current.color(night, blur, popup);
    }
    void setMaterials(ColorOsMaterialHooks materials) { this.materials = materials; }

    private void drawPopup(View row, Canvas canvas, HeadsUpBackdrop popup) {
        popup.drawFill(canvas);
        if (materials != null) materials.drawHeadsUpContour(row, canvas, popup);
    }

    private void installPopupDrawing(HookInstaller installer) {
        // Flyme can pin an already inflated row without calling any of the
        // background setters. Only hook SystemUI overrides, never ViewGroup.
        Method dispatch = NotificationStackState.method(rowClass, "dispatchDraw", Canvas.class);
        if (dispatch == null || !dispatch.getDeclaringClass().getName().startsWith("com.android.systemui.")) return;
        Method draw = NotificationStackState.method(rowClass, "drawChild", Canvas.class, View.class, long.class);
        boolean hasChildHook = draw != null && draw.getDeclaringClass().getName().startsWith("com.android.systemui.");
        installer.hook(dispatch.getDeclaringClass().getName(), "dispatchDraw", chain -> {
            if (!fill.get().glass || !rowClass.isInstance(chain.getThisObject())) return chain.proceed();
            View row = (View) chain.getThisObject();
            State state = observe(row);
            if (state.failed) return chain.proceed();
            if (state.popup == null && !state.popupFailed) {
                try {
                    if (floating(row)) state.updatePopup(row, true);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    state.popupFailed = true;
                    log.accept("Cannot detect heads-up presentation", error);
                }
            }
            HeadsUpBackdrop popup = state.popup;
            if (popup == null || !popup.rendering || popup.bounds.isEmpty()) return chain.proceed();
            // A standalone push drawable can be drawn inside dispatchDraw,
            // after View.drawBackground. Cover it just before the first child.
            popup.awaitingChild = popup.inlineBackground && hasChildHook && !popup.missingChildHook;
            if (!popup.awaitingChild) drawPopup(row, (Canvas) chain.getArg(0), popup);
            State previous = drawingPopup;
            drawingPopup = state;
            try { return chain.proceed(); }
            finally {
                drawingPopup = previous;
                if (popup.awaitingChild) {
                    // If the ROM inlined drawChild, retry on the next frame.
                    // Never cover foreground content which has already drawn.
                    popup.missingChildHook = true;
                    row.postInvalidateOnAnimation();
                }
            }
        }, Canvas.class);

        if (!hasChildHook) return;
        installer.hook(draw.getDeclaringClass().getName(), draw.getName(), chain -> {
            State state = drawingPopup;
            if (state != null && state.owner.get() == chain.getThisObject() && state.popup != null) {
                if (state.popup.awaitingChild) {
                    state.popup.awaitingChild = false;
                    drawPopup((View) chain.getThisObject(), (Canvas) chain.getArg(0), state.popup);
                }
                View child = (View) chain.getArg(1);
                if (backgroundClass.isInstance(child) || state.popup.isBackgroundOnly(child)) return false;
            }
            return chain.proceed();
        }, draw.getParameterTypes());
    }
    void install(HookInstaller installer, Consumer<Method> deoptimize) {
        installPopupDrawing(installer);
        installer.hook("com.android.systemui.statusbar.notification.row.ExpandableOutlineView", "getRoundedRectPath", chain -> {
            View view=(View)chain.getThisObject();
            if (!rowClass.isInstance(view)) return chain.proceed();
            settings.accept(view.getContext());
            if (!corners.getAsBoolean()) return chain.proceed();
            NotificationCornerPath shape=clipPaths.computeIfAbsent(view, ignored -> new NotificationCornerPath());
            ((Path)chain.getArg(6)).set(shape.update((Integer)chain.getArg(0), (Integer)chain.getArg(1),
                    (Integer)chain.getArg(2), (Integer)chain.getArg(3), (Float)chain.getArg(4), (Float)chain.getArg(5)));
            return null;
        },int.class,int.class,int.class,int.class,float.class,float.class,Path.class);
        installer.hook(backgroundClass.getName(), "setCustomBackground", chain -> {
            Object result=chain.proceed();
            View view=(View)chain.getThisObject();
            settings.accept(view.getContext());
            updateBackgroundCorners(view);
            return result;
        },Drawable.class);
        installer.hook(backgroundClass.getName(), "onDraw", chain -> {
            // Also cover a nested background and ROMs with no row-specific drawChild.
            if (drawingPopup != null && parentRow((View)chain.getThisObject()) == drawingPopup.owner.get())
                return null;
            if (!corners.getAsBoolean() && backgroundCorners.isEmpty()) return chain.proceed();
            View view=(View)chain.getThisObject();
            settings.accept(view.getContext());
            BackgroundCorners state=updateBackgroundCorners(view);
            if (state==null) return chain.proceed();
            Canvas canvas=(Canvas)chain.getArg(0);
            int saved=canvas.save();
            try { canvas.clipPath(state.shape.path); return chain.proceed(); }
            finally { canvas.restoreToCount(saved); }
        },Canvas.class);
        installer.hook("android.widget.ImageView", "onDraw", chain -> {
            if (!dismissBackground.getAsBoolean() && dismissOriginals.isEmpty()) return chain.proceed();
            ImageView icon=(ImageView)chain.getThisObject();
            if (icon.getId() == View.NO_ID) return chain.proceed();
            boolean dismiss = isDismissIcon(icon);
            if (dismiss) settings.accept(icon.getContext());
            if(dismiss && !night(icon) && dismissBackground.getAsBoolean()) {
                if(icon.getColorFilter()!=dismissFilter) {
                    dismissOriginals.put(icon,icon.getColorFilter());
                    icon.setColorFilter(dismissFilter);
                }
            } else if(!dismissOriginals.isEmpty() && dismissOriginals.containsKey(icon)) {
                ColorFilter original=dismissOriginals.remove(icon);
                if(icon.getColorFilter()==dismissFilter)icon.setColorFilter(original);
            }
            return chain.proceed();
        },Canvas.class);
        // Reused notification views can become heads-up without replacing their background.
        for (Method method : rowClass.getDeclaredMethods()) {
            String name = method.getName();
            if (!name.equals("setHeadsUp") && !name.equals("setPinnedStatus")
                    && !name.equals("setHeadsUpAnimatingAway") && !name.equals("setPinned")
                    && !name.equals("onAttachedToWindow")) continue;
            installer.hook(rowClass.getName(), name, chain -> {
                Object result = chain.proceed();
                observe((View)chain.getThisObject());
                return result;
            }, method.getParameterTypes());
        }
        installer.hook("com.android.systemui.statusbar.notification.row.ActivatableNotificationView", "setBackground", chain -> {
            View view=(View)chain.getThisObject();
            if (!rowClass.isInstance(view)) return chain.proceed();
            settings.accept(view.getContext()); State state=observe(view); state.prepare();
            Object result=chain.proceed(); state.finish(); return result;
        });
        installer.hook(backgroundClass.getName(), "setBlurBackground", chain -> {
            View view=(View)chain.getThisObject(); settings.accept(view.getContext());
            Object[] args=chain.getArgs().toArray();
            args[1]=backgroundColor(view,(Integer)args[1],true);
            if (corners.getAsBoolean()) args[2]=Math.round(radius(view));
            return chain.proceed(args);
        },boolean.class,int.class,int.class);
        installer.hook(backgroundClass.getName(), "setTintForNoBlur", chain -> {
            View view=(View)chain.getThisObject(); settings.accept(view.getContext());
            return chain.proceed(new Object[]{backgroundColor(view,(Integer)chain.getArg(0),false)});
        },int.class);
        installer.hook(landscapeClass.getName(), "setBackground", chain -> {
            View view=(View)chain.getThisObject(); settings.accept(view.getContext());
            State state=observe(view);
            state.restoreLandscapeTint();
            state.prepare();
            Object result=chain.proceed(); state.finish(); return result;
        });
        installer.hook(mediaClass.getName(), "setBackground", chain -> {
            View view=(View)chain.getThisObject(); settings.accept(view.getContext());
            State state=observe(view); state.prepare(); Object result=chain.proceed(); state.finish(); return result;
        });
        // Both blur implementations already own their alpha/fade; change the foreground tint only.
        installer.hook("com.flyme.systemui.utils.MzBlurUtils", "setBackgroundBlurDrawable", chain -> {
            View view=(View)chain.getArg(0);
            if (!target(view)) return chain.proceed();
            settings.accept(view.getContext()); Object[] args=chain.getArgs().toArray();
            args[4]=backgroundColor(view,(Integer)args[4],true);
            if (corners.getAsBoolean() && !landscapeClass.isInstance(view)) args[3]=radius(view);
            return chain.proceed(args);
        },View.class,int.class,float.class,float.class,int.class,boolean.class,int.class);
        try {
            Class<?> mzBlurClass = backgroundClass.getClassLoader().loadClass("com.flyme.systemui.utils.MzBlurUtils");
            for (Method method : mzBlurClass.getDeclaredMethods()) {
                if (!method.getName().equals("setBackgroundBlurDrawable") || method.getParameterCount() != 10) continue;
                Class<?>[] types = method.getParameterTypes();
                if (!View.class.isAssignableFrom(types[0]) || types[1] != int.class) continue;
                // Some Flyme versions call the extended overload directly.
                boolean hasTint = types[2] == float.class && types[3] == float.class && types[4] == int.class
                        && types[5] == boolean.class && types[6] == int.class;
                installer.hook("com.flyme.systemui.utils.MzBlurUtils", "setBackgroundBlurDrawable", chain -> {
                    View view=(View)chain.getArg(0);
                    if (!target(view)) return chain.proceed();
                    settings.accept(view.getContext());
                    NotificationFill current = fill.get();
                    boolean shrunk = shadeBackdropShrunk.getAsBoolean();
                    boolean popup = (current.glass || shrunk) && floating(view);
                    if (popup && current.glass && keepNativePopup(view)) return chain.proceed();
                    boolean suppress = shrunk && !popup;
                    boolean night = night(view);
                    boolean tint = hasTint && (current.glass || (!night && current.lightEnabled));
                    if (!suppress && !blurEnabled.getAsBoolean() && !tint) return chain.proceed();
                    Object[] args=chain.getArgs().toArray();
                    if (suppress) args[1] = 0;
                    else if (blurEnabled.getAsBoolean()) args[1] = Math.max(0, blurRadius.getAsInt()) * ModuleSettings.BLUR_SCALE;
                    if (tint) args[4] = current.color(night, true, popup);
                    return chain.proceed(args);
                }, types);
            }
        } catch (ReflectiveOperationException error) {
            log.accept("Cannot hook MzBlurUtils full setBackgroundBlurDrawable", error);
        }
        if (wallpaperBlurRadiusMethod != null) {
            installer.hook("com.flyme.systemui.wallpaper.LockscreenWallpaperManager", "setWallpaperBlurBgRadius", chain -> {
                Object owner = chain.getThisObject();
                wallpaperManagerRef = new WeakReference<>(owner);
                int nativeRadius = (Integer) chain.getArg(0);
                if (!applyingWallpaperBlur) lastWallpaperNativeRadius = nativeRadius;
                if (wallpaperContextField != null) {
                    try {
                        Context ctx = (Context) wallpaperContextField.get(owner);
                        if (ctx != null) settings.accept(ctx);
                    } catch (IllegalAccessException ignored) {}
                }
                if (!blurEnabled.getAsBoolean() || nativeRadius <= 0) return chain.proceed();
                float ratio = Math.max(0f, Math.min(1f, nativeRadius / 80f));
                int custom = Math.round(ratio * Math.max(0, blurRadius.getAsInt()) * ModuleSettings.BLUR_SCALE);
                return chain.proceed(new Object[]{custom});
            }, int.class);
            try {
                Class<?> collector = backgroundClass.getClassLoader().loadClass(
                        "com.flyme.systemui.wallpaper.LockscreenWallpaperManager$setNotificationShadeWindowView$9$2");
                for (Method m : collector.getDeclaredMethods()) deoptimize.accept(m);
            } catch (ClassNotFoundException ignored) {}
        }
        installer.hook("com.flyme.systemui.wallpaper.WallpaperBlurDrawableManager", "addBlurDrawableTo", chain -> {
            View view=(View)chain.getArg(0);
            if (!target(view)) return chain.proceed();
            settings.accept(view.getContext()); Object[] args=chain.getArgs().toArray();
            args[1]=backgroundColor(view,(Integer)args[1],true);
            if (corners.getAsBoolean() && !landscapeClass.isInstance(view)) args[2]=radius(view);
            return chain.proceed(args);
        },View.class,int.class,float.class);
        installer.hook("com.flyme.systemui.wallpaper.WallpaperBlurDrawableManager", "setAllForegroundColor", chain -> {
            View view=(View)chain.getArg(0);
            if (!target(view)) return chain.proceed();
            settings.accept(view.getContext());
            return chain.proceed(new Object[]{view,backgroundColor(view,(Integer)chain.getArg(1),true)});
        },View.class,int.class);
    }

    private BackgroundCorners updateBackgroundCorners(View view) throws ReflectiveOperationException {
        BackgroundCorners state=backgroundCorners.get(view);
        if (!corners.getAsBoolean()) {
            if (state!=null) { state.restore(view); backgroundCorners.remove(view); }
            return null;
        }
        if (state==null) {
            state=new BackgroundCorners();
            backgroundCorners.put(view,state);
        }
        state.update(view);
        return state;
    }

    private final class BackgroundCorners {
        final NotificationCornerPath shape=new NotificationCornerPath();
        ViewOutlineProvider original;
        boolean clip;
        final ViewOutlineProvider outline=new ViewOutlineProvider() {
            @Override public void getOutline(View view,Outline result) { result.setPath(shape.path); }
        };
        void update(View view) throws ReflectiveOperationException {
            Rect bounds=(Rect)backgroundBounds.invoke(view);
            float rt,rb;
            if (nativeBackground.get(view) instanceof android.graphics.drawable.LayerDrawable) {
                float[] radii=(float[])backgroundRadii.get(view);
                rt=radii[0]; rb=radii[4];
            } else rt=rb=((Number)backgroundRadius.get(view)).floatValue();
            int generation=shape.path.getGenerationId();
            shape.update(bounds.left,bounds.top,bounds.right,bounds.bottom,rt,rb);
            if (view.getOutlineProvider()!=outline) {
                original=view.getOutlineProvider(); clip=view.getClipToOutline();
                view.setOutlineProvider(outline); view.setClipToOutline(true);
            } else if (generation!=shape.path.getGenerationId()) view.invalidateOutline();
        }
        void restore(View view) {
            if (view.getOutlineProvider()==outline) {
                view.setOutlineProvider(original); view.setClipToOutline(clip); view.invalidateOutline();
            }
        }
    }

    private boolean isDismissIcon(ImageView icon) {
        int id=icon.getId();
        if(id==View.NO_ID || id==0)return false;
        Resources resources=icon.getResources();
        SparseBooleanArray ids=dismissIds.get(resources);
        if(ids==null) { ids=new SparseBooleanArray(); dismissIds.put(resources,ids); }
        int index=ids.indexOfKey(id);
        if(index>=0)return ids.valueAt(index);
        boolean dismiss=false;
        try {
            String name=resources.getResourceEntryName(id);
            dismiss=name.equals("dismiss_view") || name.equals("filter_dismiss_view");
        } catch(Resources.NotFoundException ignored) { }
        ids.put(id,dismiss);
        return dismiss;
    }
    private State observe(View view) {
        WeakReference<State> reference=states.get(view); State state=reference==null?null:reference.get();
        if (state==null) {
            state=new State(view); states.put(view,new WeakReference<>(state));
            view.addOnAttachStateChangeListener(state);
            if(view.isAttachedToWindow()) state.onViewAttachedToWindow(view);
        }
        return state;
    }
    void configureHeader(Object wrapper, View content) throws ReflectiveOperationException {
        if (headerRoundableState == null) headerRoundableState = wrapper.getClass().getField("mRoundableState");
        Object state=headerRoundableState.get(wrapper);
        if(state==null)return;
        if (setMaxRadiusMethod == null) setMaxRadiusMethod = state.getClass().getMethod("setMaxRadius", float.class);
        if(corners.getAsBoolean()) {
            headerRadii.putIfAbsent(wrapper,maxRadius.getFloat(state));
            setMaxRadiusMethod.invoke(state,radius(content));
        } else {
            Float original=headerRadii.remove(wrapper);
            if(original!=null)setMaxRadiusMethod.invoke(state,original);
        }
    }
    float imageRadius(View view,float nativeRadius) {
        if(corners.getAsBoolean()) { imageRadii.put(view,nativeRadius); return radius(view); }
        imageRadii.remove(view); return nativeRadius;
    }
    void configureMediaMask(View view) {
        if(view.getBackground() instanceof GradientDrawable gradient) {
            if(corners.getAsBoolean()) {
                maskRadii.putIfAbsent(view,gradient.getCornerRadius());
                gradient.mutate(); gradient.setCornerRadius(radius(view));
            } else {
                Float original=maskRadii.remove(view); if(original!=null)gradient.setCornerRadius(original);
            }
        }
    }
    void refresh() {
        for (View view:new ArrayList<>(backgroundCorners.keySet())) {
            try { updateBackgroundCorners(view); view.invalidate(); }
            catch (ReflectiveOperationException error) { log.accept("Cannot refresh natural notification corners",error); }
        }
        try {
            for(Object wrapper:new ArrayList<>(headerRadii.keySet()))
                configureHeader(wrapper,(View)wrapper.getClass().getField("mView").get(wrapper));
            for(View view:new ArrayList<>(maskRadii.keySet())) configureMediaMask(view);
            for(View view:new ArrayList<>(imageRadii.keySet())) {
                float target=corners.getAsBoolean()?radius(view):imageRadii.remove(view);
                // Calling the public setter passes through our hook; preserve its native input.
                float original=imageRadii.getOrDefault(view,target);
                view.getClass().getMethod("setRound",float.class).invoke(view,original);
            }
        } catch(ReflectiveOperationException | RuntimeException error) {
            log.accept("Cannot refresh notification header or media mask corners",error);
        }
        for (WeakReference<State> reference:new ArrayList<>(states.values())) {
            State state=reference.get(); if(state!=null) state.update();
        }
        Object wpManager = wallpaperManagerRef.get();
        if (wpManager != null && wallpaperBlurRadiusMethod != null && lastWallpaperNativeRadius > 0) {
            applyingWallpaperBlur = true;
            try { wallpaperBlurRadiusMethod.invoke(wpManager, lastWallpaperNativeRadius); }
            catch (ReflectiveOperationException | RuntimeException ignored) {}
            finally { applyingWallpaperBlur = false; }
        }
    }
    private final class State implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        final WeakReference<View> owner;
        final boolean media, landscape;
        boolean saved, running, failed, applied;
        float originalRadius, originalMax;
        int lastColor=Integer.MIN_VALUE;
        float lastRadius=-1;
        boolean lastLight, lastCorners, lastFloating, lastBlurEnabled, lastSuppressCardBlur, lastRendering;
        HeadsUpBackdrop popup;
        boolean popupFailed;
        int lastBlurRadius=-1;
        Drawable tintedLandscape;
        ColorFilter originalLandscapeFilter;
        ViewTreeObserver observer;
        ViewOutlineProvider originalOutline;
        boolean originalClip;
        final ViewOutlineProvider outline=new ViewOutlineProvider() {
            final NotificationCornerPath shape=new NotificationCornerPath();
            @Override public void getOutline(View view,Outline result) {
                result.setPath(shape.update(0,0,view.getWidth(),view.getHeight(),radius(view),radius(view)));
            }
        };
        State(View view) {
            owner=new WeakReference<>(view); media=mediaClass.isInstance(view);
            landscape=landscapeClass.isInstance(view);
        }
        @Override public void onViewAttachedToWindow(View view) {
            if(observer==view.getViewTreeObserver() && observer.isAlive())return;
            observer=view.getViewTreeObserver(); observer.addOnPreDrawListener(this);
        }
        @Override public void onViewDetachedFromWindow(View view) {
            if(observer!=null && observer.isAlive()) observer.removeOnPreDrawListener(this);
            clearPopup(view);
            observer=null; failed=false; popupFailed=false;
        }
        @Override public boolean onPreDraw() {
            View view = owner.get();
            if (view == null) return true;
            if (!view.isShown()) {
                clearPopup(view);
                return true;
            }
            update();
            return true;
        }
        void prepare() throws ReflectiveOperationException {
            View view=owner.get(); if(view==null)return;
            if(corners.getAsBoolean()) {
                float targetRadius=radius(view);
                if(!saved) {
                    originalRadius=landscape?0:media?mediaRadius.getFloat(view):clipRadius.getInt(view);
                    if(!media && !landscape && roundable.get(view)!=null) originalMax=maxRadius.getFloat(roundable.get(view));
                    originalOutline=view.getOutlineProvider(); originalClip=view.getClipToOutline(); saved=true;
                }
                if(media || landscape) {
                    if(media) mediaRadius.setFloat(view,targetRadius);
                    view.setOutlineProvider(outline); view.setClipToOutline(true);
                } else {
                    clipRadius.setInt(view,Math.round(targetRadius));
                    Object state=roundable.get(view); if(state!=null)maxRadius.setFloat(state,targetRadius);
                }
            } else if(saved) {
                if(media || landscape) {
                    if(media) mediaRadius.setFloat(view,originalRadius);
                    if(view.getOutlineProvider()==outline) { view.setOutlineProvider(originalOutline); view.setClipToOutline(originalClip); }
                } else {
                    clipRadius.setInt(view,Math.round(originalRadius));
                    Object state=roundable.get(view); if(state!=null)maxRadius.setFloat(state,originalMax);
                }
                saved=false;
            }
        }
        boolean lastNight;
        private void clearPopup(View view) {
            if (popup == null) return;
            popup = null;
            popupBackdrop.accept(view, null);
        }
        private void updatePopup(View view, boolean floating) {
            if (!floating || !fill.get().glass || popupFailed || !view.isAttachedToWindow()) {
                clearPopup(view);
                return;
            }
            try {
                int height = view.getHeight(), top = 0, bottom = 0, alpha = 255;
                float corner = corners.getAsBoolean() ? radius(view) : 0;
                View child = null;
                Rect nativeBounds = null;
                Drawable push = null;
                boolean independent = false;
                int route = landscape ? HeadsUpStatus.LANDSCAPE : HeadsUpStatus.ROW;
                if (!landscape) {
                    if (actualHeight != null) height = (Integer)actualHeight.invoke(view);
                    if (clipTop != null) top = (Integer)clipTop.invoke(view);
                    if (clipBottom != null) bottom = (Integer)clipBottom.invoke(view);
                    if (corner <= 0) corner = clipRadius.getInt(view);
                    // The list background often remains VISIBLE (even at zero
                    // drawable alpha) while a completely different surface is used.
                    child = surface(view, dedicatedBackground);
                    if (child != null) route = HeadsUpStatus.DEDICATED;
                    Object target = value(pushBackground, view);
                    if (child == null && target instanceof View candidate && HeadsUpBackdrop.visible(view, candidate)) {
                        child = candidate;
                        route = HeadsUpStatus.PUSH_VIEW;
                    }
                    if (child == null && target instanceof Drawable drawable) {
                        push = drawable;
                        route = HeadsUpStatus.PUSH_DRAWABLE;
                    }
                    independent = child != null || push != null && !push.getBounds().isEmpty();
                    if (!independent) {
                        child = surface(view, flymeBackground);
                        if (child == null || backgroundClass.isInstance(child) && drawableAlpha != null
                                && drawableAlpha.getInt(child) == 0) {
                            View normal = surface(view, normalBackground);
                            if (normal != null) child = normal;
                        }
                        if (child != null && push == null) route = HeadsUpStatus.CARD;
                    }
                    if (backgroundClass.isInstance(child)) {
                        nativeBounds = (Rect)backgroundBounds.invoke(child);
                        if (corner <= 0) corner = backgroundRadius.getInt(child);
                        if (drawableAlpha != null) alpha = drawableAlpha.getInt(child);
                    }
                    // On newer Flyme builds the template can already show the
                    // banner while only the list's hidden background is exposed.
                    // Use its measured height, never the row's full expanded height.
                    if (!independent && (alpha == 0 || height <= 0 || top + bottom >= height)
                            && signals.showingHeadsUp(view) instanceof View layout
                            && HeadsUpBackdrop.visible(view, layout)) {
                        int shownHeight = signals.contentHeight(layout);
                        if (shownHeight > 0) {
                            route = HeadsUpStatus.ROW;
                            height = shownHeight;
                            child = null;
                            alpha = 255;
                            if (top + bottom >= height) top = bottom = 0;
                        }
                    }
                }
                boolean attach = popup == null;
                if (attach) popup = new HeadsUpBackdrop();
                popup.inlineBackground = push != null;
                popup.measure(view, height, top, bottom, corner, child, nativeBounds, alpha, push, independent);
                popup.status.measure(route, !popup.bounds.isEmpty());
                popup.updateFill(view, color(view, true, true));
                if (attach) popupBackdrop.accept(view, popup);
            } catch (ReflectiveOperationException | RuntimeException error) {
                popupFailed = true;
                clearPopup(view);
                log.accept("Cannot measure heads-up glass, retaining native card", error);
            }
        }
        void restoreLandscapeTint() {
            if (tintedLandscape != null) {
                tintedLandscape.setColorFilter(originalLandscapeFilter);
                tintedLandscape = null;
                originalLandscapeFilter = null;
            }
        }
        void finish() throws ReflectiveOperationException {
            View view=owner.get(); if(view==null)return;
            if(!landscape && (corners.getAsBoolean() || lastCorners)) {
                if(media) view.invalidateOutline();
                else if(flymeBackground.get(view)!=null)applyRoundness.invoke(view);
            }
            boolean isFloating=floating(view);
            updatePopup(view, isFloating);
            lastRendering = popup != null && popup.rendering;
            if(enabled(view) && (!isFloating || !fill.get().glass || lastRendering)) {
                if(media || landscape) {
                    Drawable drawable=view.getBackground();
                    if(drawable!=null && !drawable.getClass().getName().endsWith("BackgroundBlurDrawable")
                            && !drawable.getClass().getName().endsWith("WallpaperBlurDrawable")) {
                        int tint=backgroundColor(view,color(view,false,isFloating),false);
                        if(landscape) {
                            tintedLandscape=drawable.mutate();
                            originalLandscapeFilter=tintedLandscape.getColorFilter();
                            tintedLandscape.setColorFilter(new PorterDuffColorFilter(tint,PorterDuff.Mode.SRC_IN));
                        } else drawable.mutate().setTint(tint);
                    }
                } else if(isFloating || value(pushBackground,view)==null) {
                    Object background = popup != null && backgroundClass.isInstance(popup.surface)
                            ? popup.surface : flymeBackground.get(view);
                    if(backgroundClass.isInstance(background) && nativeBackground.get(background) instanceof Drawable drawable
                            && !drawable.getClass().getName().endsWith("BackgroundBlurDrawable")
                            && !drawable.getClass().getName().endsWith("WallpaperBlurDrawable"))
                        tintNoBlur.invoke(background,backgroundColor(view,color(view,false,isFloating),false));
                }
            }
            lastColor=color(view,true,isFloating); lastLight=enabled(view); lastCorners=corners.getAsBoolean();
            lastFloating=isFloating; lastNight=night(view);
            lastRadius=lastCorners?radius(view):-1f;
            lastBlurEnabled=blurEnabled.getAsBoolean();
            lastBlurRadius=lastBlurEnabled?blurRadius.getAsInt():-1;
            lastSuppressCardBlur=shadeBackdropShrunk.getAsBoolean() && !isFloating;
            applied = true;
        }
        void update() {
            View view=owner.get(); if(view==null || running || failed || !view.isAttachedToWindow())return;
            boolean currentCorners=corners.getAsBoolean(), currentLight=enabled(view);
            boolean currentBlurEnabled=blurEnabled.getAsBoolean();
            int currentBlurRadius=currentBlurEnabled?blurRadius.getAsInt():-1;
            boolean currentFloating;
            try { currentFloating=floating(view); }
            catch(ReflectiveOperationException error) {
                failed=true; clearPopup(view); log.accept("Cannot resolve floating notification state",error); return;
            }
            boolean currentSuppressCardBlur=shadeBackdropShrunk.getAsBoolean() && !currentFloating;
            boolean layout = currentCorners != lastCorners || (currentCorners && radius(view) != lastRadius);
            boolean changed=layout || night(view)!=lastNight || currentFloating!=lastFloating || currentLight!=lastLight
                    || lastRendering != (popup != null && popup.rendering)
                    || currentBlurEnabled!=lastBlurEnabled || currentBlurRadius!=lastBlurRadius
                    || currentSuppressCardBlur!=lastSuppressCardBlur
                    || (currentLight && color(view,true,currentFloating)!=lastColor);
            if (!changed) {
                if (currentFloating || popup != null) updatePopup(view, currentFloating);
                return;
            }
            running=true;
            applied=false;
            try {
                if(media)mediaBackground.invoke(view);
                else if(landscape)landscapeBackground.invoke(view);
                else rowBackground.invoke(view);
                // An OEM override or inlined setter can bypass our after-hook.
                // Record the new state here as well so this never loops on pre-draw.
                if (!applied) {
                    if (landscape) restoreLandscapeTint();
                    prepare();
                    finish();
                }
                if (layout) view.requestLayout();
                else view.invalidate();
            }
            catch(ReflectiveOperationException | RuntimeException error) {
                failed=true; clearPopup(view); log.accept("Cannot update notification appearance",error);
            } finally { running=false; }
        }
    }
}
