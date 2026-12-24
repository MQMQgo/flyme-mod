package dev.rikumi.flymemod;

import static dev.rikumi.flymemod.NotificationStackState.field;
import static dev.rikumi.flymemod.NotificationStackState.method;
import static dev.rikumi.flymemod.NotificationStackState.required;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.OverScroller;
import android.widget.Scroller;
import dev.rikumi.flymemod.NotificationStackState.Card;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class NotificationStackHooks {
    private static final String BASE = "com.android.systemui.statusbar.notification.";
    private static final String STACK = BASE + "stack.";
    private static final Comparator<Card> BY_Y = Comparator.comparingDouble(card -> card.top);
    private final Consumer<Context> settings;
    private final BooleanSupplier centerOpen;
    private final BiConsumer<String, Throwable> log;
    private final Class<?> hostType, rowType, algorithm, ambient;
    private final Field host, expanded, ownScroll, scroller, status, maxLayoutHeight, dismissView;
    private final Method stackY, innerHeight, maxHeight, scrollY, scrollRange, maxScroll,
            ownY, setOwnY, animateScroll, updateChildren, onKeyguard, filter, shelf, tracked,
            dozing, hideAmount, qsExpansion, viewState, collapsed, pinned, animatingAway,
            pulsing, groupExpanded, userLocked, guts, intrinsic, contentHeight;
    private final NotificationStackState states;
    private final WeakHashMap<ViewGroup, Frame> frames = new WeakHashMap<>();
    private boolean enabled, failed, sinkAll;
    private int anchorDp = NotificationStackLayout.DEFAULT_DP;

    NotificationStackHooks(ClassLoader loader, Consumer<Context> settings, BooleanSupplier centerOpen,
                           BiConsumer<String, Throwable> log) throws ReflectiveOperationException {
        this.settings = settings;
        this.centerOpen = centerOpen;
        this.log = log;
        algorithm = loader.loadClass(STACK + "StackScrollAlgorithm");
        ambient = loader.loadClass(STACK + "AmbientState");
        rowType = loader.loadClass(BASE + "row.ExpandableNotificationRow");
        hostType = loader.loadClass(STACK + "NotificationStackScrollLayout");
        host = required(algorithm, "mHostView");
        expanded = field(hostType, "mIsExpanded");
        status = field(hostType, "mStatusBarState");
        onKeyguard = method(hostType, "onKeyguard");
        filter = method(hostType, "isFilterStackLayout");
        ownScroll = field(hostType, "mOwnScrollY");
        ownY = method(hostType, "getOwnScrollY");
        scroller = field(hostType, "mScroller");
        animateScroll = method(hostType, "animateScroll");
        setOwnY = method(hostType, "setOwnScrollY", int.class);
        updateChildren = method(hostType, "requestChildrenUpdate");
        scrollRange = method(hostType, "getScrollRange");
        maxScroll = method(hostType, "getMaxScrollAmount");
        contentHeight = method(hostType, "getContentHeight");
        maxLayoutHeight = field(hostType, "mMaxLayoutHeight");
        dismissView = field(hostType, "mDismissView");
        Method top = method(ambient, "getStackY");
        stackY = top != null ? top : method(ambient, "getStackTop");
        innerHeight = method(ambient, "getInnerHeight");
        maxHeight = method(ambient, "getLayoutMaxHeight");
        scrollY = method(ambient, "getScrollY");
        shelf = method(ambient, "getShelf");
        tracked = method(ambient, "getTrackedHeadsUpRow");
        dozing = method(ambient, "isDozing");
        hideAmount = method(ambient, "getHideAmount");
        qsExpansion = method(ambient, "getQsExpansionFraction");
        viewState = loader.loadClass(BASE + "row.ExpandableView").getMethod("getViewState");
        states = new NotificationStackState(loader.loadClass(STACK + "ExpandableViewState"));
        collapsed = method(rowType, "getCollapsedHeight");
        intrinsic = method(rowType, "getIntrinsicHeight");
        pinned = rowType.getMethod("isPinned");
        animatingAway = rowType.getMethod("isHeadsUpAnimatingAway");
        pulsing = method(rowType, "showingPulsing");
        groupExpanded = method(rowType, "areChildrenExpanded");
        userLocked = method(rowType, "isUserLocked");
        guts = method(rowType, "areGutsExposed");
    }

    void install(HookInstaller installer, Consumer<Method> deoptimize) throws NoSuchMethodException {
        // Use the final native result, including Flyme's grouping, privacy and scroll decisions.
        Method reset = method(algorithm, "resetViewStates", ambient, int.class, boolean.class);
        if (reset == null) reset = method(algorithm, "resetViewStates", ambient, int.class);
        if (reset == null) reset = method(algorithm, "resetViewStates", ambient);
        if (reset == null) throw new NoSuchMethodException("StackScrollAlgorithm.resetViewStates");
        installer.hook(reset.getDeclaringClass().getName(), reset.getName(), chain -> {
            ViewGroup stack = null;
            Frame frame = null;
            try {
                if (host.get(chain.getThisObject()) instanceof ViewGroup view && hostType.isInstance(view)) {
                    stack = view;
                    settings.accept(view.getContext());
                    frame = frames.computeIfAbsent(view, Frame::new);
                    frame.restore();
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                disable(error);
            }
            Object result = chain.proceed();
            if (frame == null) return result;
            try {
                // Run even during expansion, interruptions and disable. The native reset
                // just sampled the last frame's scale from the actual notification Views.
                frame.scales.afterReset();
                if (active()) frame.layout(stack, chain.getArg(0));
                frame.contents.finishFrame(frame.layout.first >= 0);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                try {
                    frame.restore();
                    frame.contents.finishFrame(false);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
                disable(error);
            } finally {
                if (frame.layout.first < 0) frame.foldedOut.clear();
            }
            return result;
        }, reset.getParameterTypes());
        deoptimize.accept(reset);
        Method dismiss = method(hostType, "setDismissView", ImageView.class);
        if (dismiss != null) {
            installer.hook(dismiss.getDeclaringClass().getName(), dismiss.getName(), chain -> {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof ViewGroup stack) {
                    Frame frame = frames.computeIfAbsent(stack, Frame::new);
                    if (frame.bindButton((View) chain.getArg(0)) && active()) requestUpdate(stack);
                }
                return result;
            }, ImageView.class);
            deoptimize.accept(dismiss);
        }
        if (scrollRange != null && scrollRange.getReturnType() == int.class) {
            installer.hook(scrollRange.getDeclaringClass().getName(), scrollRange.getName(), chain -> {
                int nativeRange = (Integer) chain.proceed();
                Frame frame = frames.get(chain.getThisObject());
                return frame != null && frame.buttonRange > nativeRange && active() ? frame.buttonRange : nativeRange;
            });
            deoptimize.accept(scrollRange);
            if (animateScroll != null) deoptimize.accept(animateScroll);
            Method clamp = method(hostType, "clampScrollPosition");
            if (clamp != null) deoptimize.accept(clamp);
        }
        installer.hook(BASE + "NotificationClicker", "onClick", chain -> {
            if (active() && chain.getArg(0) instanceof View row && row.getParent() instanceof ViewGroup stack) {
                Frame frame = frames.get(stack);
                if (frame != null && frame.isPreview(stack, row) && frame.expand(stack)) return null;
            }
            return chain.proceed();
        }, View.class);
        installer.hook(hostType.getName(), "onTouchEvent", chain -> {
            // Observe taps on exposed strips without claiming the gesture or consuming UP.
            Object result = chain.proceed();
            if (active() && chain.getThisObject() instanceof ViewGroup stack) {
                Frame frame = frames.get(stack);
                if (frame != null) frame.touch(stack, (MotionEvent) chain.getArg(0));
            }
            return result;
        }, MotionEvent.class);
    }

    private boolean active() { return enabled && !failed && !centerOpen.getAsBoolean(); }

    void configure(SettingsSnapshot snapshot) {
        boolean next = snapshot.enabled(ModuleSettings.NOTIFICATION_STACK);
        boolean all = snapshot.enabled(ModuleSettings.NOTIFICATION_STACK_ALL);
        int dp = snapshot.bounded(ModuleSettings.NOTIFICATION_STACK_ANCHOR, NotificationStackLayout.DEFAULT_DP,
                NotificationStackLayout.MIN_DP, NotificationStackLayout.MAX_DP);
        if (next == enabled && dp == anchorDp && all == sinkAll) return;
        enabled = next;
        sinkAll = all;
        anchorDp = dp;
        failed = false;
        refresh();
    }

    void centerChanged() { if (enabled && !failed) refresh(); }

    private void refresh() {
        for (ViewGroup stack : new ArrayList<>(frames.keySet())) {
            if (stack == null) continue;
            Frame frame = frames.get(stack);
            if (frame != null) frame.tapping = false;
            requestUpdate(stack);
        }
    }

    private void requestUpdate(ViewGroup stack) {
        if (stack == null || !stack.isAttachedToWindow()) return;
        try {
            if (updateChildren != null) updateChildren.invoke(stack);
            else stack.requestLayout();
        } catch (ReflectiveOperationException | RuntimeException ignored) { stack.requestLayout(); }
    }

    private void disable(Throwable error) {
        if (!failed) log.accept("Notification stack unavailable, keeping the system layout", error);
        failed = true;
    }

    private static boolean flag(Method method, Object owner) throws ReflectiveOperationException {
        return method != null && Boolean.TRUE.equals(method.invoke(owner));
    }

    private static float number(Method method, Object owner, float fallback) throws ReflectiveOperationException {
        if (method == null) return fallback;
        Object result = method.invoke(owner);
        return result instanceof Number value ? value.floatValue() : fallback;
    }

    private final class Frame implements View.OnLayoutChangeListener {
        final NotificationStackLayout layout = new NotificationStackLayout();
        final NotificationStackState.PreviewScales scales = states.new PreviewScales();
        final NotificationStackContent contents = new NotificationStackContent();
        final Set<View> foldedOut = Collections.newSetFromMap(new WeakHashMap<>());
        final ArrayList<Card> rows = new ArrayList<>();
        final Card shelfCard = new Card();
        final Card media = new Card();
        final int[] location = new int[2];
        final WeakReference<ViewGroup> owner;
        WeakReference<View> button;
        boolean tapping;
        float downX, downY;
        int slop, lastScroll, buttonRange;

        Frame(ViewGroup stack) { owner = new WeakReference<>(stack); }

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
            // The floating button can be positioned after the list's first layout.
            if (active() && (top != oldTop || bottom != oldBottom)) requestUpdate(owner.get());
        }

        void restore() throws ReflectiveOperationException {
            // Restore the previous model before every native computation, including disable,
            // rotation and center transitions. Never mutate a window, parent alpha or focus.
            buttonRange = 0;
            layout.clear();
            states.restore(shelfCard);
            states.restore(media);
            for (int i = 0; i < rows.size(); i++) states.restore(rows.get(i));
        }

        float buttonLimit(ViewGroup stack, float top, float density) throws IllegalAccessException {
            View clear = button == null ? null : button.get();
            if (clear == null && dismissView != null && dismissView.get(stack) instanceof View view) {
                clear = view;
                bindButton(view);
            }
            if (clear == null || clear.getHeight() <= 0 || !clear.isShown()
                    || clear.getRootView() != stack.getRootView()) return Float.POSITIVE_INFINITY;
            clear.getLocationInWindow(location);
            int clearTop = location[1];
            stack.getLocationInWindow(location);
            float limit = clearTop - location[1] - 10 * density;
            return limit > top + 80 * density && limit < stack.getHeight() ? limit : Float.POSITIVE_INFINITY;
        }

        void layout(ViewGroup stack, Object state) throws ReflectiveOperationException {
            if (state == null || stack.getHeight() <= 0 || flag(filter, stack) || flag(dozing, state)
                    || number(hideAmount, state, 0) > .001f || number(qsExpansion, state, 0) > .01f
                    || (tracked != null && tracked.invoke(state) != null)) return;
            boolean locked = flag(onKeyguard, stack) || (status != null && status.getInt(stack) != 0)
                    || (onKeyguard == null && status == null);
            if (!locked && expanded != null && !expanded.getBoolean(stack)) return;
            boolean wholeGroup = sinkAll && !locked;
            int range = (int) number(scrollRange != null ? scrollRange : maxScroll, stack, 0);
            if (range <= 2 && scrollRange == null && maxScroll == null) {
                int available = maxLayoutHeight == null ? stack.getHeight() : maxLayoutHeight.getInt(stack);
                if (available > 0) range = (int) number(contentHeight, stack, 0) - available;
            }
            lastScroll = (int) number(scrollY, state, -1);
            if (lastScroll < 0) lastScroll = currentScroll(stack, 0);
            float density = stack.getResources().getDisplayMetrics().density;
            if (lastScroll < 0) return;
            float top = number(stackY, state, stack.getPaddingTop());
            float limit = buttonLimit(stack, top, density);
            if (!Float.isFinite(limit) && (range <= 2
                    || lastScroll >= NotificationStackLayout.expandDistance(range, density))) return;
            float height = number(innerHeight, state, 0);
            if (height <= 0) height = number(maxHeight, state, stack.getHeight() - top);
            float bottom = Math.min(limit, Math.min(top + height, stack.getHeight() - stack.getPaddingBottom()));
            int count = 0;
            boolean followMedia = false;
            for (int i = 0; i < stack.getChildCount(); i++) {
                View row = stack.getChildAt(i);
                if (row.getVisibility() == View.GONE) continue;
                if (!rowType.isInstance(row)) {
                    if (wholeGroup && row.getClass().getName().equals(STACK + "MediaContainerView")
                            && viewState.getDeclaringClass().isInstance(row))
                        followMedia = states.read(media, viewState.invoke(row), true);
                    continue;
                }
                // SystemUI turns zero-alpha rows INVISIBLE. Keep our own folded tail in
                // the calculation, still rejecting native hidden/shelf states in read().
                if (locked && row.getVisibility() != View.VISIBLE && !foldedOut.contains(row)) continue;
                if (flag(pinned, row) || flag(animatingAway, row) || flag(pulsing, row)
                        || flag(groupExpanded, row) || flag(userLocked, row) || flag(guts, row)) return;
                if (count == rows.size()) rows.add(new Card());
                Card card = rows.get(count);
                if (!states.read(card, viewState.invoke(row), locked)) continue;
                int small = (int) number(collapsed, row, card.height);
                if (card.height <= 0) card.height = (int) number(intrinsic, row, small);
                if (card.height <= 0) continue;
                card.collapsed = small > 0 ? Math.min(card.height, small) : card.height;
                card.pivotY = row.getHeight() > 0 ? row.getPivotY() : Float.NaN;
                card.childIndex = i;
                count++;
            }
            while (rows.size() > count) rows.remove(rows.size() - 1);
            if (count == 0) return;
            rows.sort(BY_Y);
            // Flyme's floating clear button is outside the list and can overlap the
            // last row even when SystemUI reports zero scrollable pixels.
            Card last = rows.get(count - 1);
            if (Float.isFinite(limit) && !last.shelf && scrollRange != null && scrollRange.getReturnType() == int.class) {
                int overflow = (int) Math.ceil(last.top + lastScroll + last.height - limit);
                buttonRange = Math.max(0, Math.min(overflow, range + (int) Math.ceil(stack.getHeight() - limit)));
                range = Math.max(range, buttonRange);
            }
            // Without a usable scroll range, clipping would leave content unreachable.
            if (range <= 2) return;
            boolean stacked = layout.arrange(rows, density, anchorDp, wholeGroup, top, bottom, lastScroll, range);
            if (!stacked && !Float.isFinite(limit)) return;
            foldedOut.clear();
            for (int i = 0; i < count; i++) {
                Card card = rows.get(i);
                if (stacked && i >= layout.first && (card.opacity > .001f || card.alpha > 0f)) {
                    states.apply(card, layout.progress);
                    scales.remember(card);
                    if (card.opacity > .001f && card.contentAlpha < 1f)
                        contents.fade(stack.getChildAt(card.childIndex), card.contentAlpha);
                    if (locked && card.opacity <= .001f && card.alpha > 0)
                        foldedOut.add(stack.getChildAt(card.childIndex));
                }
                if (Float.isFinite(limit)) states.clipAtButton(card, limit);
            }
            if (!stacked) return;
            if (followMedia) {
                media.y = rows.get(0).y - media.height - 6 * density;
                if (media.y > media.top) {
                    media.opacity = media.alpha;
                    media.displayHeight = media.height;
                    media.scale = 1f;
                    states.apply(media, 1f);
                }
            }
            if (!locked && shelf != null) {
                Object footer = shelf.invoke(state);
                if (footer != null && viewState.getDeclaringClass().isInstance(footer)
                        && states.read(shelfCard, viewState.invoke(footer), false)) {
                    shelfCard.opacity = 0f;
                    states.apply(shelfCard, 0);
                }
            }
        }

        boolean isPreview(ViewGroup stack, View row) {
            if (!layout.canExpand() || !rowType.isInstance(row)) return false;
            for (int i = layout.first; i < rows.size() && i <= layout.first + NotificationStackLayout.PREVIEWS; i++) {
                Card card = rows.get(i);
                if (card.opacity > .01f && stack.getChildAt(card.childIndex) == row) {
                    try { return card.matches(viewState.invoke(row)) && !flag(pinned, row) && !flag(animatingAway, row); }
                    catch (ReflectiveOperationException | RuntimeException ignored) { return false; }
                }
            }
            return false;
        }

        void touch(ViewGroup stack, MotionEvent event) {
            if (!layout.canExpand() || event.getPointerCount() != 1) { tapping = false; return; }
            int action = event.getActionMasked();
            float x = event.getX(), y = event.getY();
            if (action == MotionEvent.ACTION_DOWN) {
                View first = stack.getChildAt(rows.get(layout.first).childIndex);
                tapping = first != null && x >= first.getLeft() && x < first.getRight()
                        && y >= layout.hitTop && y < layout.hitBottom;
                downX = x;
                downY = y;
                slop = ViewConfiguration.get(stack.getContext()).getScaledTouchSlop();
            } else if (action == MotionEvent.ACTION_CANCEL || Math.abs(x - downX) > slop || Math.abs(y - downY) > slop) {
                tapping = false;
            } else if (action == MotionEvent.ACTION_UP && tapping) {
                tapping = false;
                if (event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()
                        && y >= layout.hitTop && y < layout.hitBottom) expand(stack);
            }
        }

        int currentScroll(ViewGroup stack, int fallback) throws ReflectiveOperationException {
            if (ownY != null) return (int) number(ownY, stack, fallback);
            return ownScroll != null ? ownScroll.getInt(stack) : fallback;
        }

        boolean expand(ViewGroup stack) {
            if (!layout.canExpand() || !stack.isAttachedToWindow() || !stack.isShown()) return false;
            try {
                int y = currentScroll(stack, lastScroll);
                int delta = layout.target - y;
                if (delta <= 1 || y < 0) return false;
                Object driver = scroller == null ? null : scroller.get(stack);
                if (animateScroll != null && (driver instanceof OverScroller || driver instanceof Scroller)) {
                    if (driver instanceof OverScroller over) over.startScroll(stack.getScrollX(), y, 0, delta, 250);
                    else ((Scroller) driver).startScroll(stack.getScrollX(), y, 0, delta, 250);
                    animateScroll.invoke(stack);
                } else if (setOwnY != null) {
                    setOwnY.invoke(stack, layout.target);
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
