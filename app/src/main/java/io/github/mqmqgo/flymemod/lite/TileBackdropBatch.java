package io.github.mqmqgo.flymemod.lite;

import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.SyncFence;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import android.view.SurfaceControl;
import android.view.View;
import android.view.WindowManager;
import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class TileBackdropBatch {
    // Fixed compact capacity: larger tile counts reuse this exact precompiled shader across 2+ regions
    // instead of recompiling a giant 48-tile shader with 876 uniforms on SurfaceFlinger RenderEngine.
    static final int MAX_TILES = 12;
    private static final int PREALLOC_BATCHES = 3;
    static final String SHADER = shader(MAX_TILES);
    private static final int GROUP_COUNT = (MAX_TILES + 3) / 4;
    private static final int FLAG_SMOOTH = 1;
    private static final int FLAG_HOLE = 2;
    private static final int FLAG_NOTIF = 4;

    private final Field id, rect, alpha, uniforms, drawableRect, scalarMap, vectorMap;
    private final Constructor<?> regionConstructor;
    private final Method createEffect, createDrawable, writeUniforms;
    private final Class<?> regionClass;
    private final Set<Long> tileIds;
    private final Map<Object, Tile> tiles = new WeakHashMap<>();
    private final Map<Object, Tile> drawableTiles = java.util.Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Object, Tile> regionTiles = java.util.Collections.synchronizedMap(new WeakHashMap<>());
    private boolean[] ownedFlagsBuf = new boolean[32];
    private int[] ownedIndicesBuf = new int[32];
    private Tile[] activeTiles = new Tile[32];
    private Object[] emittedRegionsBuf = new Object[4];
    private final Consumer<String> trace;
    private final BiConsumer<String, Throwable> log;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService compiler = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "FlymeMod-shader-warmup");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<Object, Warmup> warmups = new WeakHashMap<>();
    private final ShaderWarmupCache<CompiledProgram> programs = new ShaderWarmupCache<>();
    private BooleanSupplier requested = () -> false;
    private volatile Object lastReadyRoot;
    private volatile Batch lastReadyBatch;
    private boolean compilationInFlight;

    private final Method surfaceControl, setRegions, completed, presentFence, latchTime, applyOnDraw;
    private Runnable refresh = () -> {};
    private long quietUntil;
    private boolean touching;
    private WeakReference<Object> panelOwner = new WeakReference<>(null);
    private final Field expandedFraction;
    private final Method barState;
    private float centerFraction;

    void bindTile(Object drawable, Tile tile) {
        if (drawable != null && tile != null) drawableTiles.put(drawable, tile);
    }

    void bindRegion(Object drawable, Object region) {
        if (drawable == null || region == null) return;
        Tile tile = drawableTiles.get(drawable);
        if (tile != null) regionTiles.put(region, tile);
    }

    void setRequested(BooleanSupplier requested) { this.requested = requested; }
    void setRefresh(Runnable refresh) { this.refresh = refresh; }

    void install(HookInstaller installer) {
        installer.hook("android.view.ViewRootImpl", "setView", chain -> {
            Object result = chain.proceed();
            WindowManager.LayoutParams params = (WindowManager.LayoutParams) chain.getArg(1);
            if (params.type == WindowManager.LayoutParams.TYPE_STATUS_BAR
                    || "StatusBar".contentEquals(params.getTitle())
                    || chain.getArg(0).getClass().getSimpleName().equals("StatusBarWindowView")) {
                Object root = chain.getThisObject();
                observe(root, (View) chain.getArg(0));
                synchronized (TileBackdropBatch.this) {
                    Warmup host = warmups.get(root);
                    if (host != null) host.prewarmHost = true;
                    trace.accept("Backdrop idle warmup host discovered: " + params.getTitle());
                }
            }
            return result;
        }, View.class, WindowManager.LayoutParams.class, View.class, int.class);
        installer.hook("com.android.systemui.shade.NotificationPanelViewController", "onFinishInflate", chain -> {
            Object result = chain.proceed();
            panelOwner = new WeakReference<>(chain.getThisObject());
            return result;
        });
        installer.hook("com.flyme.systemui.controlcenter.phone.CenterController", "setExpandedFraction", chain -> {
            centerFraction = (Float) chain.getArg(0);
            return chain.proceed();
        }, float.class);
        installer.hook("com.android.systemui.shade.NotificationShadeWindowView", "dispatchTouchEvent", chain -> {
            int action = ((android.view.MotionEvent) chain.getArg(0)).getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) touching = true;
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL) touching = false;
            quietUntil = android.os.SystemClock.uptimeMillis() + 1000;
            return chain.proceed();
        }, android.view.MotionEvent.class);
    }

    synchronized void observe(Object root, View view) {
        Warmup warmup = warmups.get(root);
        if (warmup == null) {
            warmup = new Warmup(root, view);
            warmups.put(root, warmup);
            Warmup observed = warmup;
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) {}
                @Override public void onViewDetachedFromWindow(View view) {
                    synchronized (TileBackdropBatch.this) {
                        Object owner = observed.root.get();
                        if (owner != null) {
                            warmups.remove(owner);
                            if (lastReadyRoot == owner) {
                                lastReadyRoot = null;
                                lastReadyBatch = null;
                            }
                        }
                        observed.gate.invalidate();
                        observed.phase = Phase.FAILED;
                        clearPatch(observed);
                        observed.prepared = null;
                        observed.batch = null;
                        observed.batches.clear();
                        for (Popup popup : observed.popups) popup.withdraw();
                        observed.popups.clear();
                        observed.composed = null;
                        updateAwaitingDispatch();
                    }
                    view.removeOnAttachStateChangeListener(this);
                }
            });
        }
        adopt(root, warmup);
        schedule(warmup);
        for (Warmup host : warmups.values()) if (host.prewarmHost) schedule(host);
    }

    synchronized void refreshWarmups() {
        for (Map.Entry<Object, Warmup> entry : warmups.entrySet()) {
            adopt(entry.getKey(), entry.getValue());
            schedule(entry.getValue());
        }
    }

    private void adopt(Object root, Warmup warmup) {
        if (warmup.phase == Phase.READY || warmup.phase == Phase.PREPARING || warmup.phase == Phase.PRESENTING) return;
        CompiledProgram program = programs.find(MAX_TILES);
        if (program == null) return;
        warmup.ticket = warmup.gate.begin();
        try {
            Batch batch = new Batch(createDrawable.invoke(root, program.shaderId), program.capacity);
            warmup.prepared = null;
            warmup.baseId = program.baseId;
            warmup.mediaId = program.mediaId;
            warmup.shaderId = program.shaderId;
            warmup.batch = batch;
            warmup.batches.clear();
            warmup.batches.add(batch);
            for (int extra = 1; extra < PREALLOC_BATCHES; extra++) {
                warmup.batches.add(new Batch(createDrawable.invoke(root, program.shaderId), program.capacity));
            }
            warmup.gate.presented(warmup.ticket);
            warmup.phase = Phase.READY;
            trace.accept("Backdrop window reused idle-compiled GPU shader: capacity=" + program.capacity);
        } catch (ReflectiveOperationException | RuntimeException error) {
            fail(warmup, error);
        }
    }

    private static final class CompiledProgram {
        final int capacity;
        final long shaderId, baseId, mediaId;
        CompiledProgram(Batch batch, Warmup warmup) {
            capacity = batch.capacity;
            shaderId = batch.shaderId;
            baseId = warmup.baseId;
            mediaId = warmup.mediaId;
        }
    }

    private boolean windowIdle() {
        Object panel = panelOwner.get();
        if (panel == null) return false;
        try {
            return ShaderWarmupGate.windowIdle((Integer) barState.invoke(panel), expandedFraction.getFloat(panel), centerFraction);
        } catch (ReflectiveOperationException error) {
            return false;
        }
    }

    private static boolean usable(View view) {
        return view.isAttachedToWindow() && view.isShown() && view.getWindowVisibility() == View.VISIBLE
                && view.isHardwareAccelerated() && view.getWidth() > 4 && view.getHeight() > 16 && view.getAlpha() > 0f;
    }

    private void schedule(Warmup warmup) {
        if (!requested.getAsBoolean() || warmup.prepared != null || warmup.scheduled
                || warmup.phase == Phase.PREPARING || warmup.phase == Phase.PRESENTING
                || warmup.phase == Phase.READY || warmup.phase == Phase.FAILED) return;
        if (programs.find(MAX_TILES) != null) {
            Object root = warmup.root.get();
            if (root != null) adopt(root, warmup);
            return;
        }
        warmup.scheduled = true;
        main.postDelayed(() -> Looper.myQueue().addIdleHandler(() -> {
            warmup.scheduled = false;
            View view = warmup.view.get();
            Object root = warmup.root.get();
            if (!requested.getAsBoolean() || warmup.phase != Phase.WAITING_IDLE
                    || view == null || root == null || !view.isAttachedToWindow()) return false;
            synchronized (TileBackdropBatch.this) {
                if (programs.find(MAX_TILES) != null) {
                    adopt(root, warmup);
                    return false;
                }
                if (compilationInFlight) {
                    schedule(warmup);
                    return false;
                }
            }
            if (!ShaderWarmupGate.canCompile(usable(view) && windowIdle(), touching, android.os.SystemClock.uptimeMillis(), quietUntil)) {
                String reason = "visible=" + usable(view) + ", windowIdle=" + windowIdle() + ", touching=" + touching;
                if (!reason.equals(warmup.waitingReason)) {
                    warmup.waitingReason = reason;
                    trace.accept("Backdrop warmup waiting: " + reason);
                }
                schedule(warmup);
                return false;
            }
            warmup.waitingReason = null;
            warmup.ticket = warmup.gate.begin();
            long ticket = warmup.ticket, revision = programs.generation();
            synchronized (TileBackdropBatch.this) {
                if (compilationInFlight) {
                    schedule(warmup);
                    return false;
                }
                compilationInFlight = true;
                warmup.phase = Phase.PREPARING;
            }
            trace.accept("Backdrop idle shader preparation started: capacity=" + MAX_TILES);
            compiler.execute(() -> {
                try {
                    new RuntimeShader(SHADER);
                    if (warmup.baseId == 0) {
                        warmup.baseId = (Long) createEffect.invoke(root, TileBackdropHooks.SHADER);
                        warmup.mediaId = (Long) createEffect.invoke(root, TileBackdropHooks.MEDIA_SHADER);
                        tileIds.add(warmup.baseId);
                        tileIds.add(warmup.mediaId);
                    }
                    long shaderId = (Long) createEffect.invoke(root, SHADER);
                    if (shaderId == 0 || warmup.baseId == 0 || warmup.mediaId == 0)
                        throw new IllegalStateException("Flyme rejected idle backdrop shader");
                    warmup.shaderId = shaderId;
                    Batch batch = new Batch(createDrawable.invoke(root, shaderId), MAX_TILES);
                    main.post(() -> submit(warmup, batch, ticket, revision));
                } catch (ReflectiveOperationException | RuntimeException error) {
                    synchronized (TileBackdropBatch.this) { compilationInFlight = false; }
                    fail(warmup, error, ticket);
                }
            });
            return false;
        }), 1000);
    }

    private void submit(Warmup warmup, Batch batch, long ticket, long revision) {
        View view = warmup.view.get();
        Object root = warmup.root.get();
        if (!warmup.gate.current(ticket) || !programs.current(revision)
                || warmup.phase == Phase.FAILED || view == null || root == null) {
            synchronized (TileBackdropBatch.this) { compilationInFlight = false; }
            return;
        }
        if (!ShaderWarmupGate.canCompile(usable(view) && windowIdle(), touching, android.os.SystemClock.uptimeMillis(), quietUntil)) {
            warmup.prepared = batch;
            warmup.phase = Phase.WAITING_IDLE;
            main.postDelayed(() -> Looper.myQueue().addIdleHandler(() -> {
                if (warmup.prepared == batch) submit(warmup, batch, ticket, revision);
                return false;
            }), 1000);
            return;
        }
        try {
            warmup.prepared = null;
            int x = Math.max(1, view.getWidth() / 4), y = Math.min(8, Math.max(0, view.getHeight() - 1));
            batch.bounds.set(x, y, x + 1, y + 1);
            batch.setVec(batch.tileBox[0], x, y, x + 1, y + 1);
            batch.setVec(batch.tileClip[0], x, y, x + 1, y + 1);
            batch.setVec(batch.tileParam[0], 0f, 0f, 0.001f, 0f);
            batch.setVec(batch.groupBounds[0], x, y, x + 1, y + 1);
            batch.setVec(batch.meta, 1f, 0.5f, 0.5f, 0.1f);
            batch.setVec(batch.mediaMeta, -1f, 0f, 0f, 0f);
            Parcel packet = (Parcel) uniforms.get(batch.region);
            packet.setDataSize(0);
            packet.setDataPosition(0);
            writeUniforms.invoke(batch.region, batch.drawable);
            batch.dirty = true;
            warmup.batch = batch;
            warmup.batches.clear();
            warmup.batches.add(batch);
            warmup.phase = Phase.PRESENTING;
            trace.accept("Backdrop idle GPU warmup queued for actual draw: capacity=" + batch.capacity);
            SurfaceControl surface = (SurfaceControl) surfaceControl.invoke(root);
            if (surface == null || !surface.isValid()) {
                synchronized (TileBackdropBatch.this) { compilationInFlight = false; }
                warmup.phase = Phase.WAITING_IDLE;
                schedule(warmup);
                return;
            }
            Object[] regions = append(warmup.nativeRegions, batch.region);
            ColorDrawable patch = new ColorDrawable(0x01000000);
            patch.setBounds(x, y, x + 1, y + 1);
            warmup.patch = patch;
            view.getOverlay().add(patch);
            try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
                setRegions.invoke(transaction, surface, regions);
                completed.invoke(transaction, compiler, (Consumer<Object>) stats -> {
                    try (SyncFence fence = (SyncFence) presentFence.invoke(stats)) {
                        long latched = ((Number) latchTime.invoke(stats)).longValue();
                        boolean hasFence = fence != null && fence.isValid();
                        boolean signaled = hasFence && fence.await(Duration.ofSeconds(8));
                        if (!ShaderWarmupGate.frameCompleted(hasFence, signaled))
                            throw new IllegalStateException("Backdrop warmup draw was not presented: latch="
                                    + latched + ", fence=" + hasFence + ", signaled=" + signaled);
                        main.post(() -> {
                            synchronized (TileBackdropBatch.this) { compilationInFlight = false; }
                            if (!warmup.gate.current(ticket) || !programs.current(revision)
                                    || warmup.phase != Phase.PRESENTING || warmup.batch != batch) return;
                            View current = warmup.view.get();
                            if (current == null || !usable(current) || !surface.isValid()) {
                                restoreNative(warmup);
                                warmup.phase = Phase.WAITING_IDLE;
                                schedule(warmup);
                                return;
                            }
                            restoreNative(warmup);
                            if (!warmup.gate.presented(ticket)) return;
                            warmup.phase = Phase.READY;
                            try {
                                Object hostRoot = warmup.root.get();
                                if (hostRoot != null) {
                                    while (warmup.batches.size() < PREALLOC_BATCHES) {
                                        warmup.batches.add(new Batch(createDrawable.invoke(hostRoot, batch.shaderId), batch.capacity));
                                    }
                                }
                            } catch (ReflectiveOperationException | RuntimeException ignored) {}
                            programs.publish(batch.capacity, new CompiledProgram(batch, warmup), warmup.gate, revision);
                            synchronized (TileBackdropBatch.this) {
                                for (Map.Entry<Object, Warmup> entry : warmups.entrySet()) {
                                    if (entry.getValue() != warmup) adopt(entry.getKey(), entry.getValue());
                                }
                            }
                            trace.accept("Backdrop GPU shader precompiled while idle: capacity=" + batch.capacity
                                    + ", latch=" + latched + ", presentFence=" + hasFence);
                            refresh.run();
                            current.invalidate();
                        });
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        synchronized (TileBackdropBatch.this) { compilationInFlight = false; }
                        fail(warmup, error, ticket);
                    }
                });
                if (!Boolean.TRUE.equals(applyOnDraw.invoke(root, transaction)))
                    throw new IllegalStateException("Cannot attach backdrop warmup to a draw");
            }
            view.invalidate();
            main.postDelayed(() -> {
                if (warmup.gate.current(ticket) && warmup.phase == Phase.PRESENTING && warmup.batch == batch) {
                    synchronized (TileBackdropBatch.this) { compilationInFlight = false; }
                    fail(warmup, new IllegalStateException("Backdrop presentation timed out"), ticket);
                }
            }, 10000);
        } catch (ReflectiveOperationException | RuntimeException error) {
            synchronized (TileBackdropBatch.this) { compilationInFlight = false; }
            fail(warmup, error, ticket);
        }
    }

    private void fail(Warmup warmup, Throwable error) { fail(warmup, error, warmup.ticket); }

    private void fail(Warmup warmup, Throwable error, long ticket) {
        main.post(() -> {
            if (!warmup.gate.current(ticket) || warmup.phase == Phase.FAILED) return;
            restoreNative(warmup);
            warmup.gate.invalidate();
            warmup.phase = Phase.FAILED;
            log.accept("Cannot precompile backdrop GPU shader; retaining native backgrounds", error);
            View view = warmup.view.get();
            if (view != null) view.invalidate();
        });
    }

    private void restoreNative(Warmup warmup) {
        clearPatch(warmup);
        Object root = warmup.root.get();
        if (root == null) return;
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            SurfaceControl surface = (SurfaceControl) surfaceControl.invoke(root);
            if (surface != null && surface.isValid()) {
                Object[] nativeRegions = warmup.nativeRegions == null
                        ? (Object[]) Array.newInstance(regionClass, 0) : warmup.nativeRegions;
                setRegions.invoke(transaction, surface, nativeRegions);
                applyOnDraw.invoke(root, transaction);
                View view = warmup.view.get();
                if (view != null) view.invalidate();
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            log.accept("Cannot restore native regions after shader warmup", error);
        }
    }

    private static void clearPatch(Warmup warmup) {
        View view = warmup.view.get();
        if (view != null && warmup.patch != null) view.getOverlay().remove(warmup.patch);
        warmup.patch = null;
    }

    synchronized long sourceId(Object root, boolean media) {
        Warmup warmup = warmups.get(root);
        return warmup != null && warmup.phase == Phase.READY && warmup.gate.ready()
                ? (media ? warmup.mediaId : warmup.baseId) : 0;
    }

    private enum Phase { WAITING_IDLE, PREPARING, PRESENTING, READY, FAILED }

    private static final class Warmup {
        final WeakReference<Object> root;
        final WeakReference<View> view;
        final ShaderWarmupGate gate = new ShaderWarmupGate();
        final List<Batch> batches = new ArrayList<>(4);
        final List<Popup> popups = new ArrayList<>(1);
        Object[] composed;
        volatile Phase phase = Phase.WAITING_IDLE;
        long ticket;
        boolean scheduled, prewarmHost;
        long baseId, mediaId, shaderId;
        Batch batch, prepared;
        Drawable patch;
        String waitingReason;
        volatile Object[] nativeRegions;
        Warmup(Object root, View view) {
            this.root = new WeakReference<>(root);
            this.view = new WeakReference<>(view);
        }
    }

    TileBackdropBatch(ClassLoader loader, Set<Long> tileIds, Consumer<String> trace,
                      BiConsumer<String, Throwable> log) throws ReflectiveOperationException {
        this.tileIds = tileIds;
        this.trace = trace;
        this.log = log;
        Class<?> root = loader.loadClass("android.view.ViewRootImpl");
        Class<?> panel = loader.loadClass("com.android.systemui.shade.NotificationPanelViewController");
        expandedFraction = panel.getDeclaredField("mExpandedFraction");
        expandedFraction.setAccessible(true);
        barState = panel.getMethod("getBarState");
        surfaceControl = root.getMethod("getSurfaceControl");
        setRegions = SurfaceControl.Transaction.class.getMethod("setFlymeEffectRegions", SurfaceControl.class,
                Array.newInstance(loader.loadClass("com.android.internal.graphics.drawable.FlymeEffectDrawable$FlymeEffectRegion"), 0).getClass());
        completed = SurfaceControl.Transaction.class.getMethod("addTransactionCompletedListener", java.util.concurrent.Executor.class, Consumer.class);
        presentFence = loader.loadClass("android.view.SurfaceControl$TransactionStats").getMethod("getPresentFence");
        latchTime = loader.loadClass("android.view.SurfaceControl$TransactionStats").getMethod("getLatchTimeNanos");
        applyOnDraw = root.getMethod("applyTransactionOnDraw", SurfaceControl.Transaction.class);
        Class<?> drawable = loader.loadClass("com.android.internal.graphics.drawable.FlymeEffectDrawable");
        regionClass = loader.loadClass(drawable.getName() + "$FlymeEffectRegion");
        createEffect = root.getMethod("createFlymeEffect", String.class);
        createDrawable = root.getMethod("createFlymeEffectDrawable", long.class);
        id = regionClass.getField("flymeEffectId");
        rect = regionClass.getField("rect");
        alpha = regionClass.getField("alpha");
        uniforms = regionClass.getField("mUniforms");
        regionConstructor = regionClass.getDeclaredConstructor(drawable);
        regionConstructor.setAccessible(true);
        writeUniforms = regionClass.getDeclaredMethod("writeUniforms", drawable);
        writeUniforms.setAccessible(true);
        drawableRect = drawable.getDeclaredField("mRect");
        drawableRect.setAccessible(true);
        scalarMap = drawable.getDeclaredField("mFloatUniforms");
        scalarMap.setAccessible(true);
        vectorMap = drawable.getDeclaredField("mFloat4Uniforms");
        vectorMap.setAccessible(true);
    }

    Batch prepare(Object root) {
        if (root != null && root == lastReadyRoot) {
            Batch cached = lastReadyBatch;
            if (cached != null) return cached;
        }
        synchronized (this) {
            Warmup warmup = warmups.get(root);
            if (warmup != null && warmup.phase == Phase.READY && warmup.gate.ready()) {
                lastReadyRoot = root;
                lastReadyBatch = warmup.batch;
                return warmup.batch;
            }
            return null;
        }
    }

    synchronized Object[] withoutOwned(Object root, Object[] regions) throws IllegalAccessException {
        return includePopups(root, regions == null ? null : nativeOnly(regions));
    }

    private Object[] nativeOnly(Object[] regions) throws IllegalAccessException {
        if (tileIds.isEmpty()) return regions;
        int count = 0;
        for (Object region : regions) if (!tileIds.contains(id.getLong(region))) count++;
        if (count == regions.length) return regions;
        Object[] result = (Object[]) Array.newInstance(regionClass, count);
        int i = 0;
        for (Object region : regions) if (!tileIds.contains(id.getLong(region))) result[i++] = region;
        return result;
    }

    private Object[] append(Object[] original, Object extra) {
        int count = original == null ? 0 : original.length;
        Object[] result = (Object[]) Array.newInstance(regionClass, count + 1);
        if (count != 0) System.arraycopy(original, 0, result, 0, count);
        result[count] = extra;
        return result;
    }

    private Batch batchAt(Object root, Warmup warmup, int batchIndex) throws ReflectiveOperationException {
        while (warmup.batches.size() <= batchIndex) {
            long sid = warmup.shaderId != 0 ? warmup.shaderId : warmup.batch.shaderId;
            warmup.batches.add(new Batch(createDrawable.invoke(root, sid), MAX_TILES));
        }
        return warmup.batches.get(batchIndex);
    }

    // A heads-up row can draw while Flyme's collapsed shade reports zero
    // drawable regions. Keep its glass independent of the row's ViewOverlay.
    static final class Popup {
        final HeadsUpStatus status;
        final Rect bounds = new Rect();
        final RectF clip = new RectF();
        float radius;
        private Batch current, spare;

        Popup(HeadsUpStatus status) { this.status = status; }

        private void withdraw() {
            status.withdrawn();
            // Do not reuse the identity of a region from a previous appearance.
            current = spare = null;
        }
    }

    private volatile boolean awaitingDispatch;

    private boolean submitOnDraw(Object root, Runnable committed, boolean clearing)
            throws ReflectiveOperationException {
        SurfaceControl surface = (SurfaceControl) surfaceControl.invoke(root);
        if (surface == null || !surface.isValid()) return false;
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            // Normal batch packets can be rewritten on RenderThread. Serialize
            // them under the same lock, then release it before scheduling a draw.
            View view;
            synchronized (this) {
                Warmup warmup = warmups.get(root);
                if (warmup == null) return false;
                view = warmup.view.get();
                // Pick up the latest native list even if RenderThread dispatched
                // another frame while the UI thread was preparing this transaction.
                setRegions.invoke(tx, surface, withPopups(warmup));
            }
            if (committed != null) tx.addTransactionCommittedListener(main::post, committed::run);
            boolean queued = Boolean.TRUE.equals(applyOnDraw.invoke(root, tx));
            if (queued && view != null) view.postInvalidateOnAnimation();
            if (!queued && clearing && surface.isValid()) tx.apply();
            return queued;
        }
    }

    private Object[] withPopups(Warmup warmup) {
        Object[] base = warmup.composed != null ? warmup.composed : warmup.nativeRegions;
        int n = base == null ? 0 : base.length;
        if (warmup.popups.isEmpty() && base != null) return base;
        Object[] result = (Object[]) Array.newInstance(regionClass, n + warmup.popups.size());
        if (n > 0) System.arraycopy(base, 0, result, 0, n);
        for (int i = 0; i < warmup.popups.size(); i++)
            result[n + i] = warmup.popups.get(i).current.region;
        return result;
    }

    // UI thread only. Reuse the already presented shader, with a single
    // notification slot and no list clip, media mask or control-center hole.
    boolean showPopup(Object root, Popup popup, int flags, float opacity, float density,
                      float saturation, float boost, boolean moving) throws ReflectiveOperationException {
        Batch old = popup.current;
        float mode = moving ? 1f : 0f;
        int shape = flags | FLAG_NOTIF;
        Rect box = popup.bounds;
        RectF clip = popup.clip;
        if (old != null && old.bounds.equals(box)
                && matches(old.tileClip[0], clip.left, clip.top, clip.right, clip.bottom)
                && matches(old.tileParam[0], popup.radius, popup.radius, opacity, shape)
                && matches(old.mediaMeta, -1f, mode, density, boost)
                && old.meta[2] == saturation) return popup.status.accepted();

        long ticket;
        synchronized (this) {
            Warmup warmup = warmups.get(root);
            if (warmup == null || warmup.phase != Phase.READY || !warmup.gate.ready()) return false;
            Batch batch = popup.spare;
            if (batch == null)
                batch = new Batch(createDrawable.invoke(root, warmup.batch.shaderId), MAX_TILES);
            batch.bounds.set(box);
            // Some ROMs copy mRect instead of retaining the drawable's Rect.
            ((Rect) rect.get(batch.region)).set(box);
            batch.setVec(batch.tileBox[0], box.left, box.top, box.right, box.bottom);
            batch.setVec(batch.groupBounds[0], box.left, box.top, box.right, box.bottom);
            batch.setVec(batch.tileClip[0], clip.left, clip.top, clip.right, clip.bottom);
            batch.setVec(batch.tileParam[0], popup.radius, popup.radius, opacity, shape);
            batch.setVec(batch.meta, 1f, saturation, saturation, 0f);
            batch.setVec(batch.mediaMeta, -1f, mode, density, boost);
            serialize(batch);
            popup.spare = old;
            popup.current = batch;
            if (old == null) warmup.popups.add(popup);
            ticket = popup.status.beginSubmission();
        }
        boolean queued = false;
        try {
            // The first accepted transaction is enough to hand off the native
            // background. Keep its ticket across motion, not one per frame.
            Runnable committed = ticket == 0 ? null : () -> windowCommitted(root, popup, ticket);
            queued = submitOnDraw(root, committed, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            if (old == null) log.accept("Cannot queue heads-up window glass", error);
        }
        if (!queued) {
            synchronized (this) {
                // A normal Flyme dispatch can still pick up this prepared slot.
                popup.status.declined();
                awaitingDispatch = true;
            }
        }
        return popup.status.accepted();
    }

    private synchronized void windowCommitted(Object root, Popup popup, long ticket) {
        Warmup warmup = warmups.get(root);
        if (warmup == null || !warmup.popups.contains(popup) || !popup.status.committed(ticket)) return;
        View view = warmup.view.get();
        if (view != null) view.postInvalidateOnAnimation();
        updateAwaitingDispatch();
    }

    private static boolean matches(float[] values, float a, float b, float c, float d) {
        return values[0] == a && values[1] == b && values[2] == c && values[3] == d;
    }

    void hidePopup(Object root, Popup popup) {
        if (popup.current == null) return;
        synchronized (this) {
            Warmup warmup = root == null ? null : warmups.get(root);
            popup.withdraw();
            if (warmup == null || !warmup.popups.remove(popup)) return;
            updateAwaitingDispatch();
        }
        try {
            submitOnDraw(root, null, true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log.accept("Cannot restore window after heads-up dismissal", error);
        }
    }

    // Called only after the original ViewRoot dispatch returned successfully.
    void dispatched(Object root, Object[] regions) {
        if (!awaitingDispatch) return;
        synchronized (this) {
            Warmup warmup = warmups.get(root);
            if (warmup == null) return;
            for (Popup popup : warmup.popups) {
                if (!popup.status.needsDispatch()) continue;
                for (Object region : regions) {
                    if (popup.current.region != region) continue;
                    popup.status.inBatch();
                    View view = warmup.view.get();
                    if (view != null) view.postInvalidateOnAnimation();
                    break;
                }
            }
            updateAwaitingDispatch();
        }
    }

    private void updateAwaitingDispatch() {
        if (!awaitingDispatch) return;
        for (Warmup warmup : warmups.values())
            for (Popup popup : warmup.popups)
                if (popup.status.needsDispatch()) return;
        awaitingDispatch = false;
    }

    synchronized Object[] compose(Object root, Object[] regions) throws ReflectiveOperationException {
        if (regions == null) {
            Warmup warmup = warmups.get(root);
            if (warmup != null) {
                warmup.nativeRegions = null;
                if (warmup.phase == Phase.PRESENTING) return append(null, warmup.batch.region);
            }
        }
        return includePopups(root, regions == null ? null : composeTiles(root, regions));
    }

    private Object[] includePopups(Object root, Object[] base) {
        Warmup warmup = warmups.get(root);
        if (warmup == null || warmup.phase != Phase.READY) return base;
        // Always start with the freshly composed list. Native dispatch replaces
        // the entire window's regions, including an on-draw popup transaction.
        warmup.composed = base;
        return warmup.popups.isEmpty() ? base : withPopups(warmup);
    }

    private Object[] composeTiles(Object root, Object[] regions) throws ReflectiveOperationException {
        Warmup warmup = warmups.get(root);
        int len = regions.length;
        if (ownedFlagsBuf.length < len) ownedFlagsBuf = new boolean[len];
        boolean[] ownedFlags = ownedFlagsBuf;
        int first = -1, ownedCount = 0;
        if (!tileIds.isEmpty()) {
            for (int i = 0; i < len; i++) {
                boolean owned = tileIds.contains(id.getLong(regions[i]));
                ownedFlags[i] = owned;
                if (owned) {
                    if (first < 0) first = i;
                    ownedCount++;
                }
            }
        }
        if (ownedCount == 0) {
            if (warmup != null) {
                warmup.nativeRegions = regions;
                if (warmup.phase == Phase.PRESENTING) return append(regions, warmup.batch.region);
            }
            return regions;
        }
        Object[] nativeRegions = (Object[]) Array.newInstance(regionClass, len - ownedCount);
        int ni = 0;
        for (int i = 0; i < len; i++) if (!ownedFlags[i]) nativeRegions[ni++] = regions[i];
        if (warmup == null) return nativeRegions;
        warmup.nativeRegions = nativeRegions;
        if (warmup.phase == Phase.PRESENTING) return append(nativeRegions, warmup.batch.region);
        if (warmup.phase != Phase.READY || !warmup.gate.ready()) return nativeRegions;

        // Collect valid owned indices (skip empty or imperceptible low-alpha tiles to keep batches minimal).
        if (ownedIndicesBuf.length < ownedCount) {
            ownedIndicesBuf = new int[ownedCount];
            activeTiles = new Tile[ownedCount];
        }
        int[] ownedIndices = ownedIndicesBuf;
        int activeCount = 0;
        for (int i = 0; i < len; i++) {
            if (!ownedFlags[i]) continue;
            Object region = regions[i];
            Rect bounds = (Rect) rect.get(region);
            float a = alpha.getFloat(region);
            if (bounds == null || bounds.isEmpty() || a < 0.02f) continue;
            Tile tile = regionTiles.get(region);
            // A retained Flyme region can outlive a row skipped by dispatchDraw.
            // Exclude it before computing the batch bounds and the number of shader slots.
            if (tile != null) {
                NotificationStackLayers.Layer layer = tile.stackLayer;
                // Snapshot once. Visibility and slot alpha belong to this same composition.
                tile.stackAlpha = layer == null ? 1f : layer.opacity();
                if (tile.stackAlpha <= 0f) continue;
            }
            activeTiles[activeCount] = tile;
            ownedIndices[activeCount++] = i;
        }
        if (activeCount == 0) return nativeRegions;

        int batchCount = (activeCount + MAX_TILES - 1) / MAX_TILES;
        if (emittedRegionsBuf.length < batchCount) emittedRegionsBuf = new Object[batchCount];
        Object[] emittedRegions = emittedRegionsBuf;
        for (int bIdx = 0; bIdx < batchCount; bIdx++) {
            int start = bIdx * MAX_TILES;
            int end = Math.min(activeCount, start + MAX_TILES);
            int slotCount = end - start;
            Batch batch = batchAt(root, warmup, bIdx);
            populateBatch(batch, regions, ownedIndices, start, slotCount);
            emittedRegions[bIdx] = batch.region;
            if (bIdx == 0 && !batch.reported) {
                batch.reported = true;
                final int merged = activeCount;
                final int bc = batchCount;
                main.post(() -> trace.accept("Live tile backdrop batched: " + merged
                        + " tile effects -> " + bc + " compact compositor effect(s)"));
            }
        }

        Object[] result = (Object[]) Array.newInstance(regionClass, nativeRegions.length + batchCount);
        int output = 0;
        boolean inserted = false;
        for (int i = 0; i < len; i++) {
            if (!inserted && i == first) {
                for (int bIdx = 0; bIdx < batchCount; bIdx++) result[output++] = emittedRegions[bIdx];
                inserted = true;
            }
            if (!ownedFlags[i]) result[output++] = regions[i];
        }
        if (!inserted) {
            for (int bIdx = 0; bIdx < batchCount; bIdx++) result[output++] = emittedRegions[bIdx];
        }
        return result;
    }

    private void populateBatch(Batch batch, Object[] regions, int[] ownedIndices, int start, int slotCount)
            throws ReflectiveOperationException {
        int prevLeft = batch.bounds.left, prevTop = batch.bounds.top,
                prevRight = batch.bounds.right, prevBottom = batch.bounds.bottom;
        batch.bounds.setEmpty();
        boolean dirty = batch.dirty;
        boolean geometryChanged = batch.dirty || batch.meta[0] != slotCount;
        boolean movingGlass = false;
        float tileSat = 0f, notifSat = 0f, tileBoost = 0f, notifBoost = 0f;
        float density = 3f;
        boolean hasTileSat = false, hasNotifSat = false, hasDensity = false;
        boolean hasCurve = false;
        boolean hasHole = false;
        float holeL = 0f, holeT = 0f, holeR = 0f, holeB = 0f, holeRx = 0f, holeRy = 0f;
        int mediaSlot = -1;

        for (int s = 0; s < slotCount; s++) {
            Object region = regions[ownedIndices[start + s]];
            Tile tile = activeTiles[start + s];
            activeTiles[start + s] = null;
            if (tile == null) {
                tile = tiles.get(region);
                if (tile == null) {
                    tile = new Tile((Parcel) uniforms.get(region));
                    tiles.put(region, tile);
                }
            }
            Rect bounds = (Rect) rect.get(region);
            float tileAlpha = alpha.getFloat(region) * tile.stackAlpha;
            batch.bounds.union(bounds);

            synchronized (tile) {
                float tileWidth = tile.width > 0f ? tile.width : Math.max(1f, bounds.width());
                float tileHeight = tile.height > 0f ? tile.height : Math.max(1f, bounds.height());
                float bw = Math.max(1f, bounds.width());
                float bh = Math.max(1f, bounds.height());
                float sx = bw / tileWidth;
                float sy = bh / tileHeight;
                float scale = Math.min(sx, sy);

                float clipL = bounds.left + tile.clip[0] * sx;
                float clipT = bounds.top + tile.clip[1] * sy;
                float clipR = bounds.left + tile.clip[2] * sx;
                float clipB = bounds.top + tile.clip[3] * sy;

                boolean isNotif = tile.notification > 0.5f;
                boolean isSmooth = tile.smooth > 0.5f && tile.radius > 0f;
                float rTop, rBot;
                if (isNotif && !isSmooth) {
                    rTop = tile.notificationCorners[0] * scale;
                    rBot = tile.notificationCorners[2] * scale;
                } else {
                    rTop = tile.radius * scale;
                    rBot = rTop;
                }

                if (isSmooth && !hasCurve) {
                    hasCurve = true;
                    float invR = 1f / tile.radius;
                    for (int j = 0; j < 4; j++) {
                        float[] src = tile.corners[j];
                        dirty |= batch.setVec(batch.curve[j],
                                src[0] * invR, src[1] * invR, src[2] * invR, src[3] * invR);
                    }
                }

                int flags = tile.glassFlags;
                if (isSmooth) flags |= FLAG_SMOOTH;
                movingGlass |= tile.movingGlass;
                if (!hasDensity && tile.density > 0f) { density = tile.density; hasDensity = true; }
                if (isNotif) {
                    flags |= FLAG_NOTIF;
                    if (!hasNotifSat) { notifSat = tile.saturation; hasNotifSat = true; }
                    if (tile.brightnessBoost > notifBoost) notifBoost = tile.brightnessBoost;
                } else {
                    if (!hasTileSat) { tileSat = tile.saturation; hasTileSat = true; }
                    if (tile.brightnessBoost > tileBoost) tileBoost = tile.brightnessBoost;
                }

                if (tile.hole[2] > tile.hole[0] && tile.hole[3] > tile.hole[1]) {
                    flags |= FLAG_HOLE;
                    if (!hasHole) {
                        hasHole = true;
                        holeL = bounds.left + tile.hole[0] * sx;
                        holeT = bounds.top + tile.hole[1] * sy;
                        holeR = bounds.left + tile.hole[2] * sx;
                        holeB = bounds.top + tile.hole[3] * sy;
                        holeRx = tile.holeRadii[0] * sx;
                        holeRy = tile.holeRadii[1] * sy;
                    }
                }

                if (tile.hasMediaClips && mediaSlot < 0) {
                    mediaSlot = s;
                    for (int mc = 0; mc < 4; mc++) {
                        float[] mcBox = tile.mediaClips[mc];
                        float[] mcRad = tile.mediaRadii[mc];
                        if (mcBox[2] > mcBox[0] && mcBox[3] > mcBox[1]) {
                            dirty |= batch.setVec(batch.mediaClip[mc],
                                    bounds.left + mcBox[0] * sx, bounds.top + mcBox[1] * sy,
                                    bounds.left + mcBox[2] * sx, bounds.top + mcBox[3] * sy);
                            dirty |= batch.setVec(batch.mediaRad[mc],
                                    mcRad[0] * sx, mcRad[1] * sy, mcRad[2] * sx, mcRad[3] * sy);
                        } else {
                            dirty |= batch.setVec(batch.mediaClip[mc], 0f, 0f, 0f, 0f);
                            dirty |= batch.setVec(batch.mediaRad[mc], 0f, 0f, 0f, 0f);
                        }
                    }
                }

                geometryChanged |= batch.setVec(batch.tileBox[s], bounds.left, bounds.top, bounds.right, bounds.bottom);
                dirty |= batch.setVec(batch.tileClip[s], clipL, clipT, clipR, clipB);
                dirty |= batch.setVec(batch.tileParam[s], rTop, rBot, tileAlpha, (float) flags);
            }
        }

        // Compare final tile rectangles, not the intermediate unions as each group grows.
        // The serialized group bounds are entirely determined by these rectangles and count.
        if (geometryChanged) {
            batch.overlaps = TileBatchGeometry.update(batch.tileBox, slotCount, batch.groupBounds);
            dirty = true;
        }
        if (!hasTileSat) tileSat = notifSat;
        if (!hasNotifSat) notifSat = tileSat;

        dirty |= batch.setVec(batch.holeBox, holeL, holeT, holeR, holeB);
        dirty |= batch.setVec(batch.holeRad, holeRx, holeRy, 0f, 0f);
        dirty |= batch.setVec(batch.meta, (float) slotCount, tileSat, notifSat, tileBoost);
        // Keep a single prewarmed shader. uMediaMeta.y bit 0 is motion, bit 1 is overlap.
        int mode = (movingGlass ? 1 : 0) | (batch.overlaps ? 2 : 0);
        dirty |= batch.setVec(batch.mediaMeta, (float) mediaSlot, mode, density, notifBoost);
        if (batch.bounds.left != prevLeft || batch.bounds.top != prevTop
                || batch.bounds.right != prevRight || batch.bounds.bottom != prevBottom) {
            dirty = true;
        }

        if (dirty) serialize(batch);
    }

    private void serialize(Batch batch) throws ReflectiveOperationException {
        Parcel packet = (Parcel) uniforms.get(batch.region);
        packet.setDataSize(0);
        packet.setDataPosition(0);
        writeUniforms.invoke(batch.region, batch.drawable);
        batch.dirty = false;
    }

    final class Batch {
        final Object drawable, region;
        final Rect bounds;
        final int capacity;
        final long shaderId;
        final float[][] tileBox;
        final float[][] tileClip;
        final float[][] tileParam;
        final float[][] groupBounds;
        final float[][] curve = new float[4][4];
        final float[][] mediaClip = new float[4][4];
        final float[][] mediaRad = new float[4][4];
        final float[] holeBox = new float[4];
        final float[] holeRad = new float[4];
        final float[] meta = new float[4];
        final float[] mediaMeta = {-1f, 0f, 0f, 0f};
        boolean dirty = true;
        boolean overlaps;
        boolean reported;

        @SuppressWarnings("unchecked")
        Batch(Object drawable, int capacity) throws ReflectiveOperationException {
            this.capacity = capacity;
            this.drawable = drawable;
            tileBox = new float[capacity][4];
            tileClip = new float[capacity][4];
            tileParam = new float[capacity][4];
            groupBounds = new float[(capacity + 3) / 4][4];
            bounds = (Rect) drawableRect.get(drawable);
            Map<String, float[]> vectors = (Map<String, float[]>) vectorMap.get(drawable);
            vectors.put("uMeta", meta);
            vectors.put("uMediaMeta", mediaMeta);
            vectors.put("uHoleBox", holeBox);
            vectors.put("uHoleRad", holeRad);
            for (int i = 0; i < 4; i++) vectors.put("uCurve" + i, curve[i]);
            for (int i = 0; i < 4; i++) {
                vectors.put("uMC" + i, mediaClip[i]);
                vectors.put("uMR" + i, mediaRad[i]);
            }
            for (int i = 0; i < groupBounds.length; i++) vectors.put("g" + i, groupBounds[i]);
            for (int i = 0; i < capacity; i++) {
                vectors.put("b" + i, tileBox[i]);
                vectors.put("c" + i, tileClip[i]);
                vectors.put("p" + i, tileParam[i]);
            }
            region = regionConstructor.newInstance(drawable);
            shaderId = id.getLong(region);
        }

        boolean setVec(float[] dst, float x, float y, float z, float w) {
            if (dst[0] == x && dst[1] == y && dst[2] == z && dst[3] == w) return false;
            dst[0] = x; dst[1] = y; dst[2] = z; dst[3] = w;
            return true;
        }

    }

    static final class Tile {
        volatile NotificationStackLayers.Layer stackLayer;
        private float stackAlpha = 1f; // Only accessed by the synchronized compositor.

        boolean movingGlass;
        int glassFlags = LiquidGlass.OFF;
        float radius, smooth, saturation = 1f, width, height, notification, brightnessBoost, density = 3f;
        boolean hasMediaClips;
        final float[][] corners = new float[4][4], mediaClips = new float[4][4], mediaRadii = new float[4][4];
        final float[] clip = new float[4];
        final float[] hole = new float[4], holeRadii = new float[4], notificationCorners = new float[4];

        Tile() {}

        Tile(Parcel packet) {
            boolean hasClip = false;
            int cursor = packet.dataPosition();
            try {
                packet.setDataPosition(0);
                for (int size = 1; size <= 4; size++) {
                    int count = packet.readInt();
                    for (int i = 0; i < count; i++) {
                        String name = packet.readString();
                        float v0 = 0, v1 = 0, v2 = 0, v3 = 0;
                        if (size >= 1) v0 = packet.readFloat();
                        if (size >= 2) v1 = packet.readFloat();
                        if (size >= 3) v2 = packet.readFloat();
                        if (size >= 4) v3 = packet.readFloat();
                        if (name == null) continue;
                        switch (name) {
                            case "cornerRadius" -> radius = v0;
                            case "smoothCorner" -> smooth = v0;
                            case "saturationAmount" -> saturation = v0;
                            case "brightnessBoost" -> brightnessBoost = v0;
                            case "shapeSize" -> { width = v0; height = v1; }
                            case "shapeClip" -> { clip[0] = v0; clip[1] = v1; clip[2] = v2; clip[3] = v3; hasClip = true; }
                            case "clipHole" -> { hole[0] = v0; hole[1] = v1; hole[2] = v2; hole[3] = v3; }
                            case "clipHoleRadii" -> { holeRadii[0] = v0; holeRadii[1] = v1; holeRadii[2] = v2; holeRadii[3] = v3; }
                            case "notificationShape" -> notification = v0;
                            case "notificationCorners" -> { notificationCorners[0] = v0; notificationCorners[1] = v1; notificationCorners[2] = v2; notificationCorners[3] = v3; }
                            default -> {
                                if (size == 4 && name.startsWith("mediaClip") && name.length() == 10) {
                                    int n = name.charAt(9) - '0';
                                    if (n >= 0 && n < 4) {
                                        mediaClips[n][0] = v0; mediaClips[n][1] = v1; mediaClips[n][2] = v2; mediaClips[n][3] = v3;
                                        if (v2 > v0 && v3 > v1) hasMediaClips = true;
                                    }
                                } else if (size == 4 && name.startsWith("mediaRadius") && name.length() == 12) {
                                    int n = name.charAt(11) - '0';
                                    if (n >= 0 && n < 4) {
                                        mediaRadii[n][0] = v0; mediaRadii[n][1] = v1; mediaRadii[n][2] = v2; mediaRadii[n][3] = v3;
                                    }
                                } else if (name.startsWith("corner") && name.length() == 7 && size == 4) {
                                    int n = name.charAt(6) - '0';
                                    if (n >= 0 && n < 4) {
                                        corners[n][0] = v0; corners[n][1] = v1; corners[n][2] = v2; corners[n][3] = v3;
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                packet.setDataPosition(cursor);
            }
            if (width <= 0 || height <= 0) throw new IllegalArgumentException("Missing live tile shape size");
            if (!hasClip) { clip[2] = width; clip[3] = height; }
        }
    }

    private static String shader(int capacity) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("uniform shader sksl_layer; uniform shader sksl_background;\n")
          .append("uniform float sksl_left, sksl_top, sksl_right, sksl_bottom, sksl_alpha;\n")
          .append("uniform float4 uMeta, uMediaMeta, uHoleBox, uHoleRad;\n")
          .append("uniform float4 uCurve0, uCurve1, uCurve2, uCurve3;\n")
          .append("uniform float4 uMC0, uMC1, uMC2, uMC3, uMR0, uMR1, uMR2, uMR3;\n");
        for (int g = 0; g < GROUP_COUNT; g++) sb.append("uniform float4 g").append(g).append(";\n");
        for (int i = 0; i < capacity; i++) {
            sb.append("uniform float4 b").append(i).append(",c").append(i).append(",p").append(i).append(";\n");
        }
        sb.append("""
                bool inside(float2 p, float4 b) {
                    return p.x >= b.x - 1.0 && p.y >= b.y - 1.0 && p.x <= b.z + 1.0 && p.y <= b.w + 1.0;
                }
                float2 cubic(float2 a, float2 b, float2 c, float2 d, float t) {
                    float s = 1.0 - t;
                    return s*s*s*a + 3.0*s*s*t*b + 3.0*s*t*t*c + t*t*t*d;
                }
                float mClip(float2 p, float4 box, float4 rad) {
                    if (box.z <= box.x || box.w <= box.y) return 1.0;
                    if (p.x < box.x || p.y < box.y || p.x >= box.z || p.y >= box.w) return 0.0;
                    float2 r = min(p.y < (box.y + box.w) * 0.5 ? rad.xy : rad.zw, (box.zw - box.xy) * 0.5);
                    if (r.x <= 0.0 || r.y <= 0.0) return 1.0;
                    float2 q = min(p - box.xy, box.zw - p);
                    return 1.0 - smoothstep(0.99, 1.01, length(max(r - q, float2(0.0)) / r));
                }
                float tileMask(float2 p, float4 box, float4 clip, float4 param) {
                    if (p.x < clip.x || p.y < clip.y || p.x >= clip.z || p.y >= clip.w) return 0.0;
                    float flags = param.w;
                    float hasHole = mod(floor(flags * 0.5), 2.0);
                    if (hasHole > 0.5 && p.x >= uHoleBox.x && p.x < uHoleBox.z && p.y >= uHoleBox.y && p.y < uHoleBox.w) {
                        float2 hr = min(uHoleRad.xy, (uHoleBox.zw - uHoleBox.xy) * 0.5);
                        if (hr.x <= 0.0 || hr.y <= 0.0 || p.y >= uHoleBox.y + hr.y
                                || (p.x >= uHoleBox.x + hr.x && p.x <= uHoleBox.z - hr.x)) return 0.0;
                        float2 hc = float2(p.x < (uHoleBox.x + uHoleBox.z) * 0.5 ? uHoleBox.x + hr.x : uHoleBox.z - hr.x, uHoleBox.y + hr.y);
                        if (length((p - hc) / hr) <= 1.0) return 0.0;
                    }
                    float2 q = min(p - box.xy, box.zw - p);
                    if (q.x < -0.5 || q.y < -0.5) return 0.0;
                    float r = p.y < (box.y + box.w) * 0.5 ? param.x : param.y;
                    r = min(r, min(box.z - box.x, box.w - box.y) * 0.5);
                    float isSmooth = mod(flags, 2.0);
                    if (isSmooth < 0.5 || r <= 0.0) {
                        float dist = r > 0.0 ? r - length(max(float2(r) - q, float2(0.0))) : min(q.x, q.y);
                        return smoothstep(-0.5, 0.5, dist) * param.z;
                    }
                    float2 qn = q / r;
                    if (qn.x >= uCurve3.x || qn.y >= uCurve0.y) return smoothstep(-0.5, 0.5, min(q.x, q.y)) * param.z;
                    if (qn.x <= 0.0 || qn.y <= 0.0) return 0.0;
                    float2 a = uCurve0.xy, b = uCurve0.zw, c = uCurve1.xy, d = uCurve1.zw;
                    if (qn.x > d.x) { a = d; b = uCurve2.xy; c = uCurve2.zw; d = uCurve3.xy; }
                    float x3 = -a.x + 3.0*b.x - 3.0*c.x + d.x;
                    float x2 = 3.0*a.x - 6.0*b.x + 3.0*c.x;
                    float x1 = 3.0*(b.x - a.x);
                    float ratio = clamp((qn.x - a.x) / max(d.x - a.x, 0.0001), 0.0, 1.0);
                    float t = x1 == 0.0 ? sqrt(ratio) : ratio;
                    for (int k = 0; k < 2; k++) {
                        float err = ((x3*t + x2)*t + x1)*t + a.x - qn.x;
                        float der = (3.0*x3*t + 2.0*x2)*t + x1;
                        t = clamp(t - err / max(der, 0.0001), 0.0, 1.0);
                    }
                    float s = 1.0 - t;
                    float2 tan = 3.0*s*s*(b - a) + 6.0*s*t*(c - b) + 3.0*t*t*(d - c);
                    float dist = (qn.y - cubic(a, b, c, d, t).y) * r * tan.x / max(length(tan), 0.0001);
                    return smoothstep(-0.5, 0.5, dist) * smoothstep(-0.5, 0.5, min(q.x, q.y)) * param.z;
                }
                float circleMap(float x) {
                    return 1.0 - sqrt(max(0.0, 1.0 - x * x));
                }
                half4 backdropPair(float2 at, float2 d) {
                    return sksl_background.eval(at + d) + sksl_background.eval(at - d);
                }
                half4 glassBlur(float2 p, float2 at, float radius, bool moving, bool notification, bool frosted) {
                    // Interleave directions across screen pixels to avoid repeated edges.
                    // The parabolic half-turn is anchored to the screen, with no per-frame
                    // random seed or trigonometry. 0.968 normalizes the average length.
                    float t = fract(dot(floor(p), float2(0.244140625, 0.43359375))) * 2.0 - 1.0;
                    float2 u = float2(t * (2.0 - abs(t)), 1.0 - t * t) * (0.968 * radius);
                    float2 v = float2(-u.y, u.x);
                    // Opposite pairs keep the centroid at the refracted point. Each
                    // group of four taps has the same radial second moment (sum of
                    // squared pair offsets = 0.64), so changing quality preserves blur.
                    half4 sum = backdropPair(at, 0.20457 * u + 0.31588 * v)
                              + backdropPair(at, 0.54621 * u - 0.44725 * v);
                    if (moving && !notification) return sum * 0.25;
                    sum += backdropPair(at, -0.13898 * u + 0.16456 * v)
                         + backdropPair(at,  0.61634 * u + 0.46230 * v);
                    if (moving || !notification) return sum * 0.125;
                    sum += backdropPair(at, 0.48713 * u)
                         + backdropPair(at, -0.04720 * u + 0.63284 * v);
                    if (!frosted) return sum * (1.0 / 12.0);
                    // Fill gaps in the wider disk over fine text, only on stationary frosted cards.
                    sum += backdropPair(at, -0.47508 * u - 0.22684 * v)
                         + backdropPair(at,  0.29697 * u - 0.52407 * v);
                    return sum * 0.0625;
                }
                half4 main(float2 p) {
                    half4 layer = sksl_layer.eval(p);
                    if (layer.a >= 1.0) return layer;
                    float count = uMeta.x;
                    float cov = 0.0;
                    float hitFlags = 0.0;
                    float4 hitBox = float4(0.0);
                    float hitRad = 0.0;
                    float mSlot = uMediaMeta.x;
                    float mediaMask = 1.0;
                    if (mSlot >= 0.0) {
                        mediaMask = mClip(p,uMC0,uMR0) * mClip(p,uMC1,uMR1)
                                  * mClip(p,uMC2,uMR2) * mClip(p,uMC3,uMR3);
                    }
                    if (uMediaMeta.y < 2.0) {
                        float4 hitClip = float4(0.0);
                        float4 hitParam = float4(0.0);
                        float slot = -1.0;
                """);
        // In a grid at most one tile can cover this pixel. Select uniforms first, so the
        // expensive smooth corner, cutout and clip logic only runs once for all slots.
        for (int i = 0; i < capacity; i++) {
            if ((i & 3) == 0) {
                sb.append("if (slot < 0.0 && count > ").append(i).append(".0 && inside(p, g").append(i >> 2).append(")) {\n");
            } else sb.append("else ");
            sb.append("if (count > ").append(i).append(".0 && inside(p, b").append(i).append(")) {")
              .append(" hitBox = b").append(i).append("; hitClip = c").append(i).append("; hitParam = p")
              .append(i).append("; slot = ").append(i).append(".0; }\n");
            if ((i & 3) == 3 || i == capacity - 1) sb.append("}\n");
        }
        sb.append("""
                        if (slot < 0.0) return layer;
                        cov = tileMask(p, hitBox, hitClip, hitParam);
                        if (mSlot == slot) cov *= mediaMask;
                        hitFlags = hitParam.w;
                        hitRad = p.y < (hitBox.y + hitBox.w) * 0.5 ? hitParam.x : hitParam.y;
                    } else {
                """);
        for (int i = 0; i < capacity; i++) {
            if ((i & 3) == 0) {
                sb.append("if (count > ").append(i).append(".0 && inside(p, g").append(i >> 2).append(")) {\n");
            }
            sb.append("if (cov < p").append(i).append(".z && count > ").append(i).append(".0 && inside(p, b").append(i).append(")) {")
              .append(" float cv = tileMask(p, b").append(i).append(", c").append(i).append(", p").append(i).append(");")
              .append(" if (mSlot == ").append(i).append(".0) cv *= mediaMask;")
              .append(" if (cv > cov) { cov = cv; hitFlags = p").append(i).append(".w; hitBox = b").append(i)
              .append("; hitRad = p.y < (b").append(i).append(".y + b").append(i).append(".w) * 0.5 ? p").append(i)
              .append(".x : p").append(i).append(".y; } }\n");
            if ((i & 3) == 3 || i == capacity - 1) {
                sb.append("}\n");
            }
        }
        sb.append("""
                    }
                    if (cov <= 0.0) return layer;
                    float isNotif = mod(floor(hitFlags * 0.25), 2.0);
                    float sat = isNotif > 0.5 ? uMeta.z : uMeta.y;
                    float boost = isNotif > 0.5 ? uMediaMeta.w : uMeta.w;
                    float2 samplePos = p;
                    float2 offset = float2(0.0);
                    bool moving = mod(uMediaMeta.y, 2.0) > 0.5;
                    bool frosted = hitFlags >= 32768.0;
                    float blurRadius = 0.0;
                    float softness = 0.0;
                    if (hitFlags >= 8.0) {
                        float2 halfSize = max((hitBox.zw - hitBox.xy) * 0.5, float2(1.0));
                        float2 center = (hitBox.xy + hitBox.zw) * 0.5;
                        float2 local = p - center;
                        float rad = min(hitRad, min(halfSize.x, halfSize.y));
                        float2 q = abs(local) - halfSize + float2(rad);
                        float outer = length(max(q, float2(0.0)));
                        float sd = min(max(q.x, q.y), 0.0) + outer - rad;
                        float dens = max(uMediaMeta.z, 1.0);
                        float minHalf = min(halfSize.x, halfSize.y);
                        // The rim bends toward the nearest edge normal. The shallow
                        // lens underneath bends toward the center of the whole card.
                        float lensH = min(16.0 * dens, minHalf * 0.48);
                        float refractAmt = min(18.0 * dens, minHalf * 0.35);
                        const float blurStart = 0.36;
                        float depth = -sd / max(lensH, 1.0);
                        float bend = 0.0;
                        if (sd < 1.0 && -sd < lensH) {
                            float t = clamp(1.0 - depth, 0.0, 1.0);
                            bend = circleMap(t);
                            float2 s = float2(local.x < 0.0 ? -1.0 : 1.0, local.y < 0.0 ? -1.0 : 1.0);
                            float2 n = q.x > 0.0 && q.y > 0.0 ? s * (q / max(outer, 0.0001))
                                    : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));
                            float2 disp = -n * (refractAmt * bend);
                            samplePos += disp;
                            // Feather the existing dispersion to zero inside the refracted band.
                            if (depth < blurStart && !moving)
                                offset = disp * (0.14 * bend * (1.0 - smoothstep(0.16, blurStart, depth)));
                        }
                        float strength = mod(floor(hitFlags / 256.0), 128.0) * 0.01;
                        if (strength > 0.0) {
                            // A bounded radial gradient stays continuous across both axes.
                            // Use the complementary rim weight so peak displacement is
                            // unchanged, even at 100% or with a zero blur radius.
                            float2 inward = -local * inversesqrt(dot(local, local) + minHalf * minHalf);
                            samplePos += inward * (0.60 * refractAmt * strength * (1.0 - bend));
                        }
                        float radiusDp = mod(floor(hitFlags / 16.0), 16.0);
                        if (depth > blurStart && radiusDp > 0.0) {
                            // Feather sample spread and weight together. Keep the
                            // original 0..3 dp profile, extending the taper up to
                            // 45% farther inwards at 10 dp. Respect the small-tile cap.
                            float target = min(radiusDp * dens, 0.30 * minHalf);
                            float span = 1.0 + max(0.0, target / dens - 3.0) * (0.45 / 7.0);
                            softness = smoothstep(blurStart, span, depth);
                            blurRadius = target * (0.5 + 0.5 * softness);
                        }
                        if (frosted) {
                            // Blur around the bent sample even at the outermost pixel.
                            // Narrow the disk at the rim so the curve stays visible, then
                            // match the original spread inside. Coverage and text stay sharp.
                            float frost = floor(hitFlags / 32768.0) * 0.01;
                            // Let the rim grow more slowly at high settings (up to 35% of
                            // lensH) to avoid grain while swiping with the smaller kernel.
                            float rimScale = 0.70 / (1.0 + frost);
                            float radius = frost * lensH * mix(rimScale, 1.0, smoothstep(0.0, 1.12, depth));
                            float weight = smoothstep(0.0, 1.5, radius);
                            // Combine both blurs in a single filter, including subpixel strengths.
                            float variance = softness * blurRadius * blurRadius + weight * radius * radius;
                            softness += (1.0 - softness) * weight;
                            blurRadius = sqrt(variance / max(softness, 0.0001));
                        }
                    }
                    half4 bg = half4(0.0);
                    if (softness < 1.0) {
                        bg = sksl_background.eval(samplePos);
                        if (any(notEqual(offset, float2(0.0)))) {
                            bg.r = sksl_background.eval(samplePos + offset).r;
                            bg.b = sksl_background.eval(samplePos - offset).b;
                        }
                    }
                    if (softness > 0.0) {
                        half4 blurred = glassBlur(p, samplePos, blurRadius, moving, isNotif > 0.5, frosted);
                        bg = mix(bg, blurred, softness);
                    }
                    half3 rgb = min(bg.rgb, half3(bg.a));
                    if (sat != 0.0 || boost != 0.0) {
                        half lum = dot(bg.rgb, half3(0.2126, 0.7152, 0.0722));
                        rgb = min(clamp(half3(lum) + (bg.rgb - half3(lum)) * (1.0 + sat), 0.0, bg.a) * (1.0 + boost), half3(bg.a));
                    }
                    return layer + half4(rgb, bg.a) * (1.0 - layer.a) * cov;
                }
                """);
        return sb.toString();
    }
}
