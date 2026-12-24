package dev.rikumi.flymemod;

import static dev.rikumi.flymemod.NotificationStackState.field;
import static dev.rikumi.flymemod.NotificationStackState.method;
import static dev.rikumi.flymemod.NotificationStackState.required;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.OverScroller;
import android.widget.Scroller;
import dev.rikumi.flymemod.NotificationStackState.Card;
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
    private static final Comparator<Card> BY_Y = Comparator.comparingDouble(card -> card.top);
    private final Consumer<Context> settings;
    private final BooleanSupplier centerOpen;
    private final BiConsumer<String, Throwable> log;
    private final Class<?> hostType, rowType, algorithm, ambient;
    private final Field host, expanded, ownScroll, scroller, status, maxLayoutHeight;
    private final Method stackY, innerHeight, maxHeight, scrollY, scrollRange, maxScroll,
            ownY, setOwnY, animateScroll, updateChildren, onKeyguard, filter, shelf, tracked,
            dozing, hideAmount, qsExpansion, viewState, collapsed, pinned, animatingAway,
            pulsing, groupExpanded, userLocked, guts, intrinsic, contentHeight;
    private final NotificationStackState states;
    private final WeakHashMap<ViewGroup, Frame> frames = new WeakHashMap<>();
    private boolean enabled, failed, sinkAll = true;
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
                    frame = frames.computeIfAbsent(view, ignored -> new Frame());
                    frame.restore();
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                disable(error);
            }
            Object result = chain.proceed();
            if (frame == null || !active()) return result;
            try {
                frame.layout(stack, chain.getArg(0));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                try { frame.restore(); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {}
                disable(error);
            }
            return result;
        }, reset.getParameterTypes());
        deoptimize.accept(reset);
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
        boolean all = snapshot.enabled(ModuleSettings.NOTIFICATION_STACK_ALL, true);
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
            if (stack == null || !stack.isAttachedToWindow()) continue;
            Frame frame = frames.get(stack);
            if (frame != null) frame.tapping = false;
            try {
                if (updateChildren != null) updateChildren.invoke(stack);
                else stack.requestLayout();
            } catch (ReflectiveOperationException | RuntimeException ignored) { stack.requestLayout(); }
        }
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

    private final class Frame {
        final NotificationStackLayout layout = new NotificationStackLayout();
        final ArrayList<Card> rows = new ArrayList<>();
        final Card shelfCard = new Card();
        final Card media = new Card();
        boolean tapping;
        float downX, downY;
        int slop, lastScroll;

        void restore() throws ReflectiveOperationException {
            // Restore the previous model before every native computation, including disable,
            // rotation and center transitions. Never mutate a window, parent alpha or focus.
            if (layout.first < 0) return;
            int start = layout.first;
            layout.clear();
            states.restore(shelfCard);
            states.restore(media);
            for (int i = start; i < rows.size(); i++) states.restore(rows.get(i));
        }

        void layout(ViewGroup stack, Object state) throws ReflectiveOperationException {
            if (state == null || stack.getHeight() <= 0 || flag(filter, stack) || flag(dozing, state)
                    || number(hideAmount, state, 0) > .001f || number(qsExpansion, state, 0) > .01f
                    || (tracked != null && tracked.invoke(state) != null)) return;
            boolean locked = flag(onKeyguard, stack) || (status != null && status.getInt(stack) != 0)
                    || (onKeyguard == null && status == null);
            if (!locked && expanded != null && !expanded.getBoolean(stack)) return;
            int range = (int) number(scrollRange, stack, 0);
            if (range <= 2) range = (int) number(maxScroll, stack, 0);
            if (range <= 2 && scrollRange == null && maxScroll == null) {
                int available = maxLayoutHeight == null ? stack.getHeight() : maxLayoutHeight.getInt(stack);
                if (available > 0) range = (int) number(contentHeight, stack, 0) - available;
            }
            if (range <= 2) return;
            lastScroll = (int) number(scrollY, state, -1);
            if (lastScroll < 0) lastScroll = currentScroll(stack, 0);
            float density = stack.getResources().getDisplayMetrics().density;
            if (lastScroll < 0 || lastScroll >= NotificationStackLayout.expandDistance(range, density)) return;
            float top = number(stackY, state, stack.getPaddingTop());
            float height = number(innerHeight, state, 0);
            if (height <= 0) height = number(maxHeight, state, stack.getHeight() - top);
            float bottom = Math.min(top + height, stack.getHeight() - stack.getPaddingBottom());
            int count = 0;
            boolean followMedia = false;
            for (int i = 0; i < stack.getChildCount(); i++) {
                View row = stack.getChildAt(i);
                if (row.getVisibility() == View.GONE) continue;
                if (!rowType.isInstance(row)) {
                    if (sinkAll && !locked && row.getClass().getName().equals(STACK + "MediaContainerView")
                            && viewState.getDeclaringClass().isInstance(row))
                        followMedia = states.read(media, viewState.invoke(row), true);
                    continue;
                }
                if (locked && row.getVisibility() != View.VISIBLE) continue;
                if (flag(pinned, row) || flag(animatingAway, row) || flag(pulsing, row)
                        || flag(groupExpanded, row) || flag(userLocked, row) || flag(guts, row)) return;
                if (count == rows.size()) rows.add(new Card());
                Card card = rows.get(count);
                if (!states.read(card, viewState.invoke(row), locked)) continue;
                int small = (int) number(collapsed, row, card.height);
                if (card.height <= 0) card.height = (int) number(intrinsic, row, small);
                if (card.height <= 0) continue;
                card.collapsed = small > 0 ? Math.min(card.height, small) : card.height;
                card.childIndex = i;
                count++;
            }
            while (rows.size() > count) rows.remove(rows.size() - 1);
            rows.sort(BY_Y);
            if (!layout.arrange(rows, density, anchorDp, sinkAll, top, bottom, lastScroll, range)) return;
            for (int i = layout.first; i < rows.size(); i++) {
                Card card = rows.get(i);
                if (card.opacity > .001f || card.alpha > 0f) states.apply(card, layout.progress);
            }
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
            for (int i = layout.first; i < rows.size() && i < layout.first + 3; i++) {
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
