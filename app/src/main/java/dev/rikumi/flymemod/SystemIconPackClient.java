package dev.rikumi.flymemod;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ColorFilter;
import android.graphics.PorterDuff;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;

final class SystemIconPackClient {
    private static final ThreadLocal<int[]> nativeDepth = new ThreadLocal<>();
    private static final NativeScope SCOPE = new NativeScope();
    static boolean isNative() {
        int[] depth = nativeDepth.get();
        return depth != null && depth[0] > 0;
    }
    static NativeScope nativeScope() {
        int[] depth = nativeDepth.get();
        if (depth == null) nativeDepth.set(new int[]{1});
        else depth[0]++;
        return SCOPE;
    }
    static final class NativeScope implements AutoCloseable {
        @Override public void close() {
            int[] depth = nativeDepth.get();
            if (depth == null) return;
            if (--depth[0] <= 0) nativeDepth.remove();
        }
    }
    private static final LruCache<String,Bitmap> images=new LruCache<>(16*1024*1024) {
        @Override protected int sizeOf(String key,Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
    private record Request(String pkg,String component,int user) {}
    private static final ExecutorService worker=Executors.newSingleThreadExecutor(task -> {
        Thread thread=new Thread(()-> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            task.run();
        },"FlymeIconPack");
        thread.setDaemon(true); return thread;
    });
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final CopyOnWriteArrayList<Runnable> listeners=new CopyOnWriteArrayList<>();
    private static final Set<LiveIcon> live=Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile SharedPreferences settings;
    private static final SharedPreferences.OnSharedPreferenceChangeListener changes=(preferences,key)-> {
        if(ModuleSettings.SYSTEM_ICON_PACK.equals(key)) invalidate();
    };
    private static final AtomicBoolean refreshQueued = new AtomicBoolean();
    private static final Runnable dispatch=()-> {
        refreshQueued.set(false);
        ArrayList<LiveIcon> icons;
        synchronized(live) { icons=new ArrayList<>(live); }
        for(LiveIcon icon:icons) icon.refresh();
        for(Runnable listener:listeners) listener.run();
    };
    private static volatile Context application;
    // Accessed only by the worker. Observer registration itself must not make the UI do IPC.
    private static boolean observing;
    private static final ContentObserver observer=new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) { invalidate(); }
    };
    private static final SystemIconPackCache<Request,Bitmap> cache=new SystemIconPackCache<>(
            worker,SystemClock::uptimeMillis,SystemIconPackClient::read,SystemIconPackClient::changed,16*1024*1024);
    static void addListener(Runnable listener) { listeners.addIfAbsent(listener); }
    static void configure(SharedPreferences preferences) {
        if(settings==preferences) return;
        if(settings!=null) settings.unregisterOnSharedPreferenceChangeListener(changes);
        settings=preferences;
        settings.registerOnSharedPreferenceChangeListener(changes);
    }
    static void invalidate() { cache.invalidate(); }
    private static void changed() {
        // A long list of apps may exceed the image cache. Deliver batches as they become
        // ready instead of repeatedly postponing the first redraw until the last decode.
        if (refreshQueued.compareAndSet(false, true)) main.postDelayed(dispatch,32);
    }
    static Drawable decorate(Context context,String pkg,String component,int user,int density,Drawable original) {
        return decorate(context,pkg,component,user,density,original,UnaryOperator.identity());
    }
    static Drawable decorateApi(Context context,String pkg,String component,int user,int density,Drawable original) {
        return decorateApi(context,pkg,component,user,density,original,UnaryOperator.identity());
    }
    static Drawable decorateApi(Context context,String pkg,String component,int user,int density,Drawable original,
                                UnaryOperator<Drawable> badge) {
        if (original == null || (original.getClass() != BitmapDrawable.class
                && original.getClass() != android.graphics.drawable.AdaptiveIconDrawable.class))
            return original;
        Drawable live = decorate(context,pkg,component,user,density,original,badge);
        return live == original ? original : SystemIconPackApiDrawable.wrap(context.getResources(),original,live);
    }
    static Drawable decorate(Context context,String pkg,String component,int user,int density,Drawable original,
                             UnaryOperator<Drawable> badge) {
        if(original==null || context.getApplicationContext()==null) return original;
        Drawable.ConstantState state=original.getConstantState();
        // Do not take over the callback of a native cached drawable without a clonable state.
        if(state==null) {
            Drawable icon=lookup(context,pkg,component,user,density);
            return icon==null?original:badge.apply(icon);
        }
        LiveIcon result=new LiveIcon(context.getApplicationContext(),pkg,component,user,density,
                state.newDrawable(context.getResources()).mutate(),badge);
        synchronized(live) { live.add(result); }
        result.refresh();
        return result;
    }

    private static final class LiveIcon extends DrawableWrapper {
        private final Context context;
        private final String pkg,component;
        private final int user,density;
        private final Drawable original;
        private final UnaryOperator<Drawable> badge;
        private Bitmap shown;
        private long shownGeneration = -1;
        private int alpha=255;
        private ColorFilter filter;
        private ColorStateList tint;
        private PorterDuff.Mode mode;
        private boolean filterSet,tintSet;
        LiveIcon(Context context,String pkg,String component,int user,int density,Drawable original,UnaryOperator<Drawable> badge) {
            super(original); this.context=context; this.pkg=pkg; this.component=component;
            this.user=user; this.density=density; this.original=original; this.badge=badge;
        }
        void refresh() {
            boolean enabled=settings!=null && settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK, false);
            long generation = cache.generation();
            // A live drawable owns its pixels even after LRU eviction. Re-request them
            // only when the selection, package list or configuration actually changes.
            if (enabled && shown != null && shownGeneration == generation) return;
            Bitmap pixels=enabled?lookupBitmap(context,pkg,component,user):null;
            shownGeneration = generation;
            if(pixels==shown) return;
            shown=pixels;
            Drawable next=null;
            if(pixels!=null) {
                BitmapDrawable drawable=new BitmapDrawable(context.getResources(),pixels);
                if(density>0) drawable.setTargetDensity(density);
                next=drawable.mutate();
            }
            setDrawable(next==null?original:badge.apply(next));
            super.setAlpha(alpha);
            if(tintSet) super.setTintList(tint);
            if(mode!=null) super.setTintMode(mode);
            if(filterSet) super.setColorFilter(filter);
            invalidateSelf();
        }
        @Override public void setAlpha(int alpha) { this.alpha=alpha; super.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { this.filter=filter; filterSet=true; super.setColorFilter(filter); }
        @Override public void setTint(int color) { setTintList(ColorStateList.valueOf(color)); }
        @Override public void setTintList(ColorStateList tint) { this.tint=tint; tintSet=true; super.setTintList(tint); }
        @Override public void setTintMode(PorterDuff.Mode mode) { this.mode=mode; super.setTintMode(mode); }
    }
    private static Bitmap lookupBitmap(Context context,String pkg,String component,int user) {
        if(context==null || pkg==null || isNative()) return null;
        if(application==null) {
            Context app=context.getApplicationContext();
            if(app==null) return null;
            application=app;
        }
        return cache.get(new Request(pkg,component,user));
    }
    static Drawable lookup(Context context,String pkg,String component,int user,int density) {
        Bitmap bitmap=lookupBitmap(context,pkg,component,user);
        if(bitmap==null) return null;
        BitmapDrawable drawable=new BitmapDrawable(context.getResources(),bitmap);
        if(density>0) drawable.setTargetDensity(density);
        return drawable.mutate();
    }
    private static SystemIconPackCache.Result<Bitmap> read(Request request) {
        Context context=application;
        try {
            if(!observing) {
                context.getContentResolver().registerContentObserver(SystemIconPackStore.URI,false,observer);
                observing=true;
            }
            Bundle args=new Bundle(); args.putString("component",request.component); args.putInt("user",request.user);
            Bundle result=context.getContentResolver().call(SystemIconPackStore.URI,"lookup",request.pkg,args);
            if(result==null) return new SystemIconPackCache.Result<>(null,1,1000);
            String file=result.getString("file");
            int density = result.getInt("density");
            Bitmap bitmap;
            if (file != null) {
                bitmap = image(context, file, density);
            } else if (result.containsKey("mask")) {
                // The worker may itself run inside Launcher or Settings. Do not feed our
                // replacement back into the package manager hooks while loading its source.
                try (NativeScope ignored = nativeScope()) {
                    Drawable source = IconPackMask.original(context.getPackageManager(), request.pkg, request.component);
                    bitmap = IconPackMask.compose(source, image(context, result.getString("mask"), density),
                            image(context, result.getString("back"), density),
                            image(context, result.getString("front"), density),
                            result.getFloat("scale"), result.getInt("inset"), density);
                }
            } else {
                return new SystemIconPackCache.Result<>(null,1,result.containsKey("generation")?600000:1000);
            }
            if (bitmap == null) return new SystemIconPackCache.Result<>(null,1,600000);
            return new SystemIconPackCache.Result<>(bitmap,bitmap.getAllocationByteCount(),600000);
        } catch(Exception | LinkageError unavailable) { return new SystemIconPackCache.Result<>(null,1,1000); }
    }
    private static Bitmap image(Context context, String file, int density) throws java.io.IOException {
        if (file == null) return null;
        Bitmap bitmap = images.get(file);
        if (bitmap == null) {
            try (InputStream input = context.getContentResolver().openInputStream(
                    SystemIconPackStore.URI.buildUpon().appendEncodedPath(file).build())) {
                bitmap = BitmapFactory.decodeStream(input);
            }
            if (bitmap == null) throw new java.io.IOException("Unreadable icon cache file");
            bitmap.setDensity(density);
            images.put(file, bitmap);
        }
        return bitmap;
    }
    static Drawable applicationIcon(Context context,ApplicationInfo app) {
        configure(ModuleSettings.preferences(context));
        Drawable original=context.getPackageManager().getApplicationIcon(app);
        if(!settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK, false)) return original;
        return decorate(context,app.packageName,null,app.uid/100000,0,original,
                icon->context.getPackageManager().getUserBadgedIcon(icon,android.os.UserHandle.getUserHandleForUid(app.uid)));
    }
}
