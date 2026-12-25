package dev.rikumi.flymemod;

import static dev.rikumi.flymemod.NotificationStackState.field;
import static dev.rikumi.flymemod.NotificationStackState.method;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.ImageView;
import android.widget.OverScroller;
import android.widget.Scroller;
import dev.rikumi.flymemod.NotificationStackLayout.Row;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class NotificationStackHooks {
    private static final String BASE = "com.android.systemui.statusbar.notification.";
    private static final String STACK = BASE + "stack.";
    private static final Comparator<Row> BY_Y = Comparator.comparingDouble(row -> row.top);
    private final Consumer<Context> settings;
    private final BooleanSupplier centerOpen;
    private final BiConsumer<String, Throwable> log;
    private final Class<?> hostType, rowType, ambient;
    private final Field expanded, ownScroll, scroller, status, dismissView, ambientState, radius, clearing;
    private final Method innerHeight, stackY, scrollY, scrollRange, maxScroll, ownY, setOwnY, animateScroll,
            onKeyguard, filter, tracked, dozing, hideAmount, qsExpansion, shelf, viewState, pinned, animatingAway,
            pulsing, groupExpanded, userLocked, guts, actualHeight, dragging, clearAll;
    private final NotificationStackState states;
    private final WeakHashMap<ViewGroup, Frame> frames = new WeakHashMap<>();
    private boolean enabled, failed, sinkAll;
    private int anchorDp = NotificationStackLayout.DEFAULT_DP;
    private int dayColor, nightColor;

    NotificationStackHooks(ClassLoader loader, Consumer<Context> settings, BooleanSupplier centerOpen,
                           BiConsumer<String, Throwable> log) throws ReflectiveOperationException {
        this.settings = settings;
        this.centerOpen = centerOpen;
        this.log = log;
        ambient = loader.loadClass(STACK + "AmbientState");
        rowType = loader.loadClass(BASE + "row.ExpandableNotificationRow");
        hostType = loader.loadClass(STACK + "NotificationStackScrollLayout");
        expanded = field(hostType, "mIsExpanded");
        status = field(hostType, "mStatusBarState");
        onKeyguard = method(hostType, "onKeyguard");
        filter = method(hostType, "isFilterStackLayout");
        dragging = method(hostType, "isBeingDragged");
        clearAll = method(hostType, "isClearAllInProgress");
        clearing = field(hostType, "mClearAllInProgress");
        ownScroll = field(hostType, "mOwnScrollY");
        ownY = method(hostType, "getOwnScrollY");
        scroller = field(hostType, "mScroller");
        animateScroll = method(hostType, "animateScroll");
        setOwnY = method(hostType, "setOwnScrollY", int.class);
        scrollRange = method(hostType, "getScrollRange");
        maxScroll = method(hostType, "getMaxScrollAmount");
        dismissView = field(hostType, "mDismissView");
        ambientState = field(hostType, "mAmbientState");
        Method top = method(ambient, "getStackY");
        stackY = top != null ? top : method(ambient, "getStackTop");
        innerHeight = method(ambient, "getInnerHeight");
        scrollY = method(ambient, "getScrollY");
        tracked = method(ambient, "getTrackedHeadsUpRow");
        dozing = method(ambient, "isDozing");
        hideAmount = method(ambient, "getHideAmount");
        qsExpansion = method(ambient, "getQsExpansionFraction");
        shelf = method(ambient, "getShelf");
        viewState = loader.loadClass(BASE + "row.ExpandableView").getMethod("getViewState");
        states = new NotificationStackState(loader.loadClass(STACK + "ExpandableViewState"));
        actualHeight = method(rowType, "getActualHeight");
        radius = field(rowType, "mClipCornerRadius");
        pinned = method(rowType, "isPinned");
        animatingAway = method(rowType, "isHeadsUpAnimatingAway");
        pulsing = method(rowType, "showingPulsing");
        groupExpanded = method(rowType, "areChildrenExpanded");
        userLocked = method(rowType, "isUserLocked");
        guts = method(rowType, "areGutsExposed");
    }

    void install(HookInstaller installer, Consumer<Method> deoptimize) throws ReflectiveOperationException {
        // Observe resets solely to request a fresh display list. Do not put any preview
        // values in ExpandableViewState, including during an interrupted animation.
        Class<?> algorithm = hostType.getClassLoader().loadClass(STACK + "StackScrollAlgorithm");
        Field host = field(algorithm, "mHostView");
        Method reset = method(algorithm, "resetViewStates", ambient, int.class, boolean.class);
        if (reset == null) reset = method(algorithm, "resetViewStates", ambient, int.class);
        if (reset == null) reset = method(algorithm, "resetViewStates", ambient);
        if (host != null && reset != null) {
            installer.hook(reset.getDeclaringClass().getName(), reset.getName(), chain -> {
                Object result = chain.proceed();
                try {
                    if (host.get(chain.getThisObject()) instanceof ViewGroup stack && hostType.isInstance(stack)) {
                        settings.accept(stack.getContext());
                        if (active()) {
                            Frame frame = frames.computeIfAbsent(stack, Frame::new);
                            Object state = chain.getArg(0);
                            if (frame.lastAmbient == null || frame.lastAmbient.get() != state)
                                frame.lastAmbient = new WeakReference<>(state);
                            stack.invalidate();
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    disable(error);
                }
                return result;
            }, reset.getParameterTypes());
            deoptimize.accept(reset);
        }

        Method draw = method(hostType, "dispatchDraw", Canvas.class);
        if (draw == null) throw new NoSuchMethodException("NotificationStackScrollLayout.dispatchDraw");
        Method child = method(hostType, "drawChild", Canvas.class, View.class, long.class);
        // Do not hook every ViewGroup in SystemUI on a ROM without a stack-specific override.
        if (child != null && child.getDeclaringClass().getName().startsWith("com.android.systemui.")) {
            installer.hook(child.getDeclaringClass().getName(), child.getName(), chain -> {
                if (!enabled || failed) return chain.proceed();
                Frame frame = frames.get(chain.getThisObject());
                if (frame == null) return chain.proceed();
                View row = (View) chain.getArg(1);
                if (rowType.isInstance(row)) frame.sawRowDraw = true;
                if (!frame.drawing || !frame.layers.behind(row)) return chain.proceed();
                if (frame.motion.content <= 0) return false;
                Canvas canvas = (Canvas) chain.getArg(0);
                int save = canvas.save();
                try {
                    frame.beforeChild((ViewGroup) chain.getThisObject(), row, canvas);
                } catch (RuntimeException | LinkageError error) {
                    canvas.restoreToCount(save);
                    disable(error);
                    return chain.proceed();
                }
                try {
                    return chain.proceed();
                } finally {
                    canvas.restoreToCount(save);
                }
            }, child.getParameterTypes());
            deoptimize.accept(child);
        }
        installer.hook(draw.getDeclaringClass().getName(), draw.getName(), chain -> {
            if (!hostType.isInstance(chain.getThisObject())) return chain.proceed();
            ViewGroup stack = (ViewGroup) chain.getThisObject();
            Canvas canvas = (Canvas) chain.getArg(0);
            Frame frame = null;
            int save = -1;
            try {
                settings.accept(stack.getContext());
                if (active()) {
                    frame = frames.computeIfAbsent(stack, Frame::new);
                    if (frame.prepare(stack)) {
                        save = canvas.save();
                        frame.begin(stack, canvas);
                    } else {
                        frame.layers.reveal(1);
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                if (save >= 0) canvas.restoreToCount(save);
                disable(error);
                save = -1;
            }
            if (save < 0) return chain.proceed();

            // Restore SystemUI's own rounded clip before painting the exposed edges.
            // Never replay the list on an error or leave any transform on the parent.
            Object result;
            boolean complete = false;
            try {
                result = chain.proceed();
                if (frame.tailSave >= 0 && !frame.sawRowDraw) {
                    try {
                        canvas.restoreToCount(frame.tailSave);
                        frame.preview.fadeTail(canvas, frame.motion, stack.getWidth(), stack.getHeight());
                    } catch (RuntimeException | LinkageError error) {
                        disable(error);
                    }
                }
                complete = true;
            } finally {
                frame.drawing = false;
                if (!complete) frame.reset();
                canvas.restoreToCount(save);
            }
            try {
                frame.drawEdges(stack, canvas);
            } catch (RuntimeException | LinkageError error) {
                disable(error);
            }
            return result;
        }, Canvas.class);
        deoptimize.accept(draw);

        Method dismiss = method(hostType, "setDismissView", ImageView.class);
        if (dismiss != null) {
            installer.hook(dismiss.getDeclaringClass().getName(), dismiss.getName(), chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof ViewGroup stack) {
                    Frame frame = frames.computeIfAbsent(stack, Frame::new);
                    if (frame.bindButton((View) chain.getArg(0)) && active()) stack.invalidate();
                }
                return result;
            }, ImageView.class);
            deoptimize.accept(dismiss);
        }
        if (scrollRange != null && scrollRange.getReturnType() == int.class) {
            installer.hook(scrollRange.getDeclaringClass().getName(), scrollRange.getName(), chain -> {
                int range = (Integer) chain.proceed();
                Frame frame = frames.get(chain.getThisObject());
                return frame != null && active() ? Math.max(range, frame.buttonRange) : range;
            });
            deoptimize.accept(scrollRange);
            if (animateScroll != null) deoptimize.accept(animateScroll);
            Method clamp = method(hostType, "clampScrollPosition");
            if (clamp != null) deoptimize.accept(clamp);
        }
        installer.hook(BASE + "NotificationClicker", "onClick", chain -> {
            if (active() && chain.getArg(0) instanceof View row && row.getParent() instanceof ViewGroup stack) {
                Frame frame = frames.get(stack);
                if (frame != null && frame.inStack(stack, row) && frame.expand(stack)) return null;
            }
            return chain.proceed();
        }, View.class);
        Method intercept = method(hostType, "onInterceptTouchEvent", MotionEvent.class);
        if (intercept != null && intercept.getDeclaringClass() == hostType) {
            installer.hook(hostType.getName(), intercept.getName(), chain -> {
                Object result = chain.proceed();
                // Skipping a row does not change Android's hit testing. Route only a DOWN
                // over covered rows to the list, never to buttons in a hidden RemoteViews.
                if (!Boolean.TRUE.equals(result) && active() && chain.getArg(0) instanceof MotionEvent event
                        && event.getActionMasked() == MotionEvent.ACTION_DOWN
                        && chain.getThisObject() instanceof ViewGroup stack) {
                    Frame frame = frames.get(stack);
                    if (frame != null && frame.covered(stack, event)) return true;
                }
                return result;
            }, MotionEvent.class);
            deoptimize.accept(intercept);
        }
        installer.hook(hostType.getName(), "onTouchEvent", chain -> {
            // Native scrolling still receives the complete gesture, including UP and CANCEL.
            Object result = chain.proceed();
            if (active() && chain.getThisObject() instanceof ViewGroup stack) {
                Frame frame = frames.get(stack);
                if (frame != null) frame.touch(stack, (MotionEvent) chain.getArg(0));
            }
            return result;
        }, MotionEvent.class);
    }

    private boolean active() { return enabled && !failed && !centerOpen.getAsBoolean(); }

    NotificationStackLayers.Layer layerFor(ViewGroup stack, View row) {
        if (!active()) return null;
        Frame frame = frames.get(stack);
        if (frame == null) frame = frames.computeIfAbsent(stack, Frame::new);
        return frame.layers.layer(row);
    }

    void configure(SettingsSnapshot snapshot) {
        boolean next = snapshot.enabled(ModuleSettings.NOTIFICATION_STACK);
        boolean all = snapshot.enabled(ModuleSettings.NOTIFICATION_STACK_ALL);
        int dp = snapshot.bounded(ModuleSettings.NOTIFICATION_STACK_ANCHOR, NotificationStackLayout.DEFAULT_DP,
                NotificationStackLayout.MIN_DP, NotificationStackLayout.MAX_DP);
        int light = snapshot.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT,
                ModuleSettings.NOTIFICATION_LIGHT_OPACITY_LIGHT_DEFAULT);
        int dark = snapshot.get(ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK,
                ModuleSettings.NOTIFICATION_LIGHT_OPACITY_DARK_DEFAULT);
        boolean legacyTint = snapshot.enabled(ModuleSettings.NOTIFICATION_LIGHT);
        int day = snapshot.enabled(ModuleSettings.NOTIFICATION_LIGHT_MODE_ENABLED, legacyTint)
                ? NotificationBackgroundOpacity.color(light, dark, false, true) : 0xbce8ebef;
        int night = snapshot.enabled(ModuleSettings.NOTIFICATION_DARK_MODE_ENABLED, legacyTint)
                ? NotificationBackgroundOpacity.color(light, dark, true, true) : 0xc5323640;
        if (next == enabled && dp == anchorDp && all == sinkAll && day == dayColor && night == nightColor) return;
        enabled = next;
        sinkAll = all;
        anchorDp = dp;
        dayColor = day;
        nightColor = night;
        failed = false;
        refresh();
    }

    void centerChanged() { if (enabled && !failed) refresh(); }

    private void refresh() {
        for (ViewGroup stack : new ArrayList<>(frames.keySet())) {
            if (stack == null) continue;
            Frame frame = frames.get(stack);
            if (frame != null) frame.reset();
            stack.invalidate();
        }
    }

    private void disable(Throwable error) {
        if (!failed) log.accept("Notification preview unavailable, keeping the system layout", error);
        failed = true;
        refresh();
    }

    private static boolean flag(Method method, Object owner) throws ReflectiveOperationException {
        return owner != null && method != null && Boolean.TRUE.equals(method.invoke(owner));
    }

    private static float number(Method method, Object owner, float fallback) throws ReflectiveOperationException {
        if (owner == null || method == null) return fallback;
        Object result = method.invoke(owner);
        return result instanceof Number value ? value.floatValue() : fallback;
    }

    private boolean interacting(View row) throws ReflectiveOperationException {
        return flag(pinned, row) || flag(animatingAway, row) || flag(pulsing, row)
                || flag(groupExpanded, row) || flag(userLocked, row) || flag(guts, row);
    }

    private final class Frame implements View.OnLayoutChangeListener {
        final WeakReference<ViewGroup> owner;
        final NotificationStackLayout layout = new NotificationStackLayout();
        final NotificationStackMotion motion = new NotificationStackMotion();
        final NotificationStackPreview preview = new NotificationStackPreview();
        final NotificationStackLayers layers = new NotificationStackLayers();
        final NotificationStackLayers.Layer[] identities =
                new NotificationStackLayers.Layer[NotificationStackLayout.PREVIEWS + 1];
        final ArrayList<Row> rows = new ArrayList<>();
        final int[] location = new int[2];
        WeakReference<Object> lastAmbient;
        WeakReference<View> button, front;
        boolean tapping, swiping, tracking, drawing, sawRowDraw, showing;
        int slop, buttonRange, dismissId = -1, childCount, tailSave;
        float downX, downY, density;

        Frame(ViewGroup stack) { owner = new WeakReference<>(stack); }

        void reset() {
            layout.clear();
            motion.reset();
            layers.clear();
            drawing = showing = false;
            tracking = tapping = swiping = false;
            buttonRange = 0;
        }

        boolean bindButton(View clear) {
            View previous = button == null ? null : button.get();
            if (previous == clear) return false;
            if (previous != null) previous.removeOnLayoutChangeListener(this);
            button = clear == null ? null : new WeakReference<>(clear);
            if (clear != null) clear.addOnLayoutChangeListener(this);
            return true;
        }

        @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                              int oldLeft, int oldTop, int oldRight, int oldBottom) {
            ViewGroup stack = owner.get();
            if (stack != null && active() && (top != oldTop || bottom != oldBottom)) stack.invalidate();
        }

        float buttonLimit(ViewGroup stack) throws IllegalAccessException {
            View clear = button == null ? null : button.get();
            if (clear == null || clear.getRootView() != stack.getRootView()) {
                clear = dismissView != null && dismissView.get(stack) instanceof View view ? view : null;
                if (clear == null || clear.getRootView() != stack.getRootView()) {
                    if (dismissId < 0)
                        dismissId = stack.getResources().getIdentifier("dismiss_view", "id", "com.android.systemui");
                    clear = dismissId > 0 ? stack.getRootView().findViewById(dismissId) : null;
                }
                bindButton(clear);
            }
            if (clear == null || clear.getHeight() <= 0 || !clear.isShown()) return Float.POSITIVE_INFINITY;
            clear.getLocationInWindow(location);
            int clearTop = location[1];
            stack.getLocationInWindow(location);
            float limit = clearTop - location[1] - 10 * density;
            return limit > 80 * density && limit < stack.getHeight() ? limit : Float.POSITIVE_INFINITY;
        }

        boolean prepare(ViewGroup stack) throws ReflectiveOperationException {
            showing = false;
            buttonRange = 0;
            Object state = ambientState == null ? null : ambientState.get(stack);
            if (state == null && lastAmbient != null) state = lastAmbient.get();
            if (stack.getHeight() <= 0 || flag(filter, stack) || flag(dozing, state)
                    || flag(clearAll, stack) || (clearing != null && clearing.getBoolean(stack))
                    || number(hideAmount, state, 0) > .001f || number(qsExpansion, state, 0) > .01f
                    || (state != null && tracked != null && tracked.invoke(state) != null)) {
                reset();
                return false;
            }
            boolean locked = flag(onKeyguard, stack) || (status != null && status.getInt(stack) != 0)
                    || (onKeyguard == null && status == null);
            if (!locked && expanded != null && !expanded.getBoolean(stack)) {
                reset();
                return false;
            }
            int ambientY = (int) number(scrollY, state, 0);
            int scroll = currentScroll(stack, ambientY);
            density = stack.getResources().getDisplayMetrics().density;
            float limit = buttonLimit(stack);
            boolean held = tracking || flag(dragging, stack);
            boolean moving = swiping || scroll != 0 || ambientY != 0 || held;
            int range = (int) number(scrollRange != null ? scrollRange : maxScroll, stack, 0);
            if (range <= 2 && !Float.isFinite(limit)) return false;
            if (moving) {
                // Do not sort or query every row's state during a drag/fling. Only the
                // lowest visible row can require extra room above the floating button.
                if (Float.isFinite(limit)) range = movingRange(stack, scroll, range, limit);
                // The scroller and AmbientState can report the same movement a frame apart.
                int distance = scroll != 0 ? scroll : ambientY;
                return range > 2 && project(stack, distance, held);
            }
            layout.clear();
            int count = 0, shelfCount = 0;
            for (int i = 0; i < stack.getChildCount(); i++) {
                View row = stack.getChildAt(i);
                if (!rowType.isInstance(row) || row.getVisibility() == View.GONE) continue;
                Object model = viewState.invoke(row);
                if (model == null) continue;
                if (!locked && !states.gone(model) && states.shelf(model)) {
                    shelfCount++;
                    continue;
                }
                if (row.getVisibility() != View.VISIBLE || row.getAlpha() <= 0 || !states.visible(model)) continue;
                if (interacting(row)) return false;
                int height = height(row, model);
                if (height <= 0 || !Float.isFinite(row.getY())) continue;
                if (count == rows.size()) rows.add(new Row());
                Row card = rows.get(count++);
                card.childIndex = i;
                card.top = row.getY();
                card.height = height;
            }
            while (rows.size() > count) rows.remove(rows.size() - 1);
            if (count == 0) return false;
            rows.sort(BY_Y);
            Row last = rows.get(count - 1);
            if (Float.isFinite(limit)) range = reserveButton(stack, last.bottom(), scroll, range, limit);
            if (range <= 2) return false;

            float bottom = Math.min(limit, stack.getHeight() - stack.getPaddingBottom());
            float inner = number(innerHeight, state, 0);
            float top = number(stackY, state, stack.getPaddingTop());
            if (inner > 0 && top + inner > rows.get(0).top + 80 * density) bottom = Math.min(bottom, top + inner);
            if (!layout.arrange(rows, shelfCount, density, anchorDp, sinkAll && !locked, bottom, scroll, range))
                return false;
            View row = stack.getChildAt(rows.get(layout.first).childIndex);
            if (front == null || front.get() != row) front = new WeakReference<>(row);
            childCount = stack.getChildCount();
            for (int i = 0; i <= layout.peeks && layout.first + i < count; i++) {
                identities[i] = layers.layer(stack.getChildAt(rows.get(layout.first + i).childIndex));
            }
            for (int i = layout.first + 1; i < count; i++) {
                layers.fold(stack.getChildAt(rows.get(i).childIndex));
            }
            if (shelfCount > 0 && state != null && shelf != null && shelf.invoke(state) instanceof View icons
                    && icons.getParent() == stack) layers.fold(icons);
            layers.publish();
            return project(stack, 0, false);
        }

        boolean project(ViewGroup stack, int distance, boolean held) throws ReflectiveOperationException {
            if (!layout.folded() || !motion.update(layout, distance, held,
                    AnimationUtils.currentAnimationTimeMillis())) return false;
            if (stack.getChildCount() != childCount) {
                layout.clear();
                return false;
            }
            View lead = front == null ? null : front.get();
            if (lead == null || lead.getParent() != stack || lead.getWidth() <= 0) return false;
            for (int depth = 0; depth <= layout.peeks; depth++) {
                int index = layout.first + depth;
                if (index >= rows.size()) {
                    // The unlocked shelf can contribute backs, never notification content.
                    float y = motion.cards[depth - 1].nativeBottom + 8 * density;
                    motion.place(layout, depth, -1, y, layout.bottom - layout.top);
                    continue;
                }
                Row item = rows.get(index);
                View row = stack.getChildAt(item.childIndex);
                if (row == null || identities[depth] != layers.layer(row) || row.getVisibility() != View.VISIBLE
                        || row.getAlpha() <= 0 || !Float.isFinite(row.getY())
                        || Math.abs(row.getTranslationX()) > 1f || Math.abs(row.getScaleX() - 1f) > .001f
                        || Math.abs(row.getScaleY() - 1f) > .001f) return false;
                int h = item.height;
                if (distance != 0 || held) {
                    if (interacting(row)) return false;
                    int current = (int) number(actualHeight, row, h);
                    if (current > 0) h = current;
                    if (depth > 0 && row.getY() + h <= motion.cards[depth - 1].nativeBottom) return false;
                }
                motion.place(layout, depth, item.childIndex, row.getY(), h);
            }
            if (!sawRowDraw) motion.retractBacks(layout);
            float r = radius != null && radius.get(lead) instanceof Number value ? value.floatValue() : 24 * density;
            preview.prepare(motion, layout.peeks, lead.getX() + lead.getWidth() / 2f, lead.getWidth(), r, density);
            layers.reveal(motion.content);
            showing = true;
            if (motion.settling) stack.postInvalidateOnAnimation();
            return true;
        }

        int height(View row, Object model) throws ReflectiveOperationException {
            int actual = (int) number(actualHeight, row, 0);
            return actual > 0 ? actual : states.height(model);
        }

        int movingRange(ViewGroup stack, int scroll, int range, float limit) throws ReflectiveOperationException {
            View last = null;
            for (int i = 0; i < stack.getChildCount(); i++) {
                View row = stack.getChildAt(i);
                if (rowType.isInstance(row) && row.getVisibility() == View.VISIBLE && row.getAlpha() > 0
                        && (last == null || row.getY() > last.getY())) last = row;
            }
            if (last == null) return range;
            Object model = viewState.invoke(last);
            return states.visible(model) ? reserveButton(stack, last.getY() + height(last, model), scroll, range, limit) : range;
        }

        int reserveButton(ViewGroup stack, float end, int scroll, int range, float limit) {
            // Leave enough scroll range to bring the last card above the button.
            // Never turn this limit into a clip: Flyme composites glass outside this canvas.
            int overflow = (int) Math.ceil(end + scroll - limit);
            if (overflow > range && scrollRange != null && scrollRange.getReturnType() == int.class) {
                buttonRange = Math.min(overflow, range + (int) Math.ceil(stack.getHeight() - limit));
                range = Math.max(range, buttonRange);
            }
            return range;
        }

        void begin(ViewGroup stack, Canvas canvas) {
            drawing = true;
            tailSave = -1;
            if (motion.offset > 0) canvas.translate(0, motion.offset);
            if (!sawRowDraw && motion.content <= 0) {
                canvas.clipRect(0, -motion.offset, stack.getWidth(), (float) Math.ceil(motion.cards[0].bottom));
            } else if (!sawRowDraw && motion.content < 1) {
                canvas.saveLayer(null, null);
                tailSave = canvas.save();
            }
            sawRowDraw = false;
        }

        void beforeChild(ViewGroup stack, View row, Canvas canvas) {
            for (int depth = 1; depth <= layout.peeks; depth++) {
                int index = motion.cards[depth].child;
                if (index >= 0 && row == stack.getChildAt(index)) {
                    preview.transformChild(canvas, motion, depth);
                    return;
                }
            }
            // Further rows can be on screen in a list of very short notifications.
            float y = row.getY();
            if (motion.content < 1 && y + motion.offset < stack.getHeight()) {
                canvas.saveLayerAlpha(row.getX(), y, row.getX() + row.getWidth(), y + row.getHeight(),
                        Math.round(255 * motion.content));
            }
        }

        void drawEdges(ViewGroup stack, Canvas canvas) {
            View row = front.get();
            if (!showing || motion.content >= 1 || row == null || row.getParent() != stack) return;
            boolean night = (stack.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            int save = canvas.save();
            try {
                if (motion.offset > 0) canvas.translate(0, motion.offset);
                preview.draw(canvas, motion, layout.peeks, night ? nightColor : dayColor, night, row.getAlpha());
            } finally {
                canvas.restoreToCount(save);
            }
        }

        boolean covered(ViewGroup stack, MotionEvent event) {
            View first = front == null ? null : front.get();
            if (!showing || first == null || first.getParent() != stack) return false;
            float start = motion.offset > 0 ? first.getY() : motion.cards[0].bottom;
            return event.getY() >= start && event.getX() >= first.getLeft() && event.getX() < first.getRight();
        }

        boolean inStack(ViewGroup stack, View row) {
            View first = front == null ? null : front.get();
            if (!showing || !rowType.isInstance(row) || first == null
                    || first.getParent() != stack || row.getY() < first.getY()) return false;
            try { return !flag(pinned, row) && !flag(animatingAway, row); }
            catch (ReflectiveOperationException | RuntimeException ignored) { return false; }
        }

        void touch(ViewGroup stack, MotionEvent event) {
            int action = event.getActionMasked();
            float x = event.getX(), y = event.getY();
            tracking = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
            if (action == MotionEvent.ACTION_DOWN) {
                View first = front == null ? null : front.get();
                swiping = false;
                tapping = showing && motion.progress == 0 && first != null && first.getParent() == stack
                        && x >= first.getLeft() && x < first.getRight()
                        && y >= layout.top && y < layout.edge(layout.peeks);
                downX = x;
                downY = y;
                slop = ViewConfiguration.get(stack.getContext()).getScaledTouchSlop();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (action == MotionEvent.ACTION_UP && tapping && showing && motion.progress == 0
                        && Math.abs(x - downX) <= slop && Math.abs(y - downY) <= slop
                        && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()
                        && y >= layout.top && y < layout.edge(layout.peeks)) expand(stack);
                if (swiping || showing) stack.invalidate();
                tapping = swiping = false;
            } else if (event.getPointerCount() != 1 || Math.abs(x - downX) > slop || Math.abs(y - downY) > slop) {
                tapping = false;
                if (!swiping && downY - y > slop) {
                    swiping = true;
                    stack.invalidate();
                }
            }
        }

        int currentScroll(ViewGroup stack, int fallback) throws ReflectiveOperationException {
            if (ownY != null) return (int) number(ownY, stack, fallback);
            return ownScroll != null ? ownScroll.getInt(stack) : fallback;
        }

        boolean expand(ViewGroup stack) {
            if (!showing || motion.progress != 0 || swiping || !stack.isAttachedToWindow() || !stack.isShown()) return false;
            try {
                if (currentScroll(stack, 0) != 0 || flag(dragging, stack)) return false;
                int delta = layout.target;
                Object driver = scroller == null ? null : scroller.get(stack);
                if (animateScroll != null && (driver instanceof OverScroller || driver instanceof Scroller)) {
                    if (driver instanceof OverScroller over) over.startScroll(stack.getScrollX(), 0, 0, delta, 250);
                    else ((Scroller) driver).startScroll(stack.getScrollX(), 0, 0, delta, 250);
                    animateScroll.invoke(stack);
                } else if (setOwnY != null) {
                    setOwnY.invoke(stack, delta);
                } else return false;
                tapping = false;
                return true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                log.accept("Cannot expand notification stack", error);
                return false;
            }
        }
    }
}
