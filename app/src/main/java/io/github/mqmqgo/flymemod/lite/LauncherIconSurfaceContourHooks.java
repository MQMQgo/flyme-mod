package io.github.mqmqgo.flymemod.lite;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import java.util.function.*;

final class LauncherIconSurfaceContourHooks {
    private static final String OWNER="com.meizu.flyme.launcher.floatingsurface.drawable.IconDrawable";
    private final Class<?> type;
    private final Field context, size;
    private final Consumer<Context> settings;
    private final BooleanSupplier enabled;
    private final BiConsumer<String,Throwable> log;
    private final Map<Object,Drawable> sources=Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Object,Integer> renderedStyles=Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<Object,Frame> frames=Collections.synchronizedMap(new WeakHashMap<>());
    private final Set<Object> errors=Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    LauncherIconSurfaceContourHooks(ClassLoader loader,Consumer<Context> settings,BooleanSupplier enabled,
                                   BiConsumer<String,Throwable> log) throws ReflectiveOperationException {
        this.settings=settings; this.enabled=enabled; this.log=log;
        type=loader.loadClass(OWNER);
        context=field("appContext"); size=field("iconSize");
        type.getDeclaredMethod("recordOriginalBtv",Drawable.class);
        type.getDeclaredMethod("setIcon",Drawable.class,loader.loadClass("com.android.launcher3.model.data.ItemInfo"),String.class);
        type.getDeclaredMethod("onDrawForeground",Canvas.class);
    }

    private Field field(String name) throws NoSuchFieldException {
        Field result=type.getDeclaredField(name); result.setAccessible(true); return result;
    }

    private int currentStyle() {
        if (!enabled.getAsBoolean()) return -1;
        return ContourInnerLight.softForScene(ContourInnerLight.SCENE_LAUNCHER_ICON)
                ? ModuleSettings.CONTOUR_SOFT : ModuleSettings.CONTOUR_CLASSIC;
    }

    void install(HookInstaller installer,Consumer<Method> deoptimize) throws ReflectiveOperationException {
        installer.hook(OWNER,"recordOriginalBtv",chain -> {
            Object result;
            try(IconContourDrawScope ignored=IconContourDrawScope.enter()) {
                result=chain.proceed();
            }
            updateSource(chain.getThisObject(),(Drawable)chain.getArg(0));
            return result;
        },Drawable.class);
        installer.hook(OWNER,"setIcon",chain -> {
            Object result;
            try(IconContourDrawScope ignored=IconContourDrawScope.enter()) {
                result=chain.proceed();
            }
            if(Boolean.TRUE.equals(result))updateSource(chain.getThisObject(),(Drawable)chain.getArg(0));
            return result;
        },Drawable.class,type.getClassLoader().loadClass("com.android.launcher3.model.data.ItemInfo"),String.class);
        installer.hook(OWNER,"onDrawForeground",chain -> {
            Object result=chain.proceed(); Object owner=chain.getThisObject();
            try {
                Context ctx=(Context)context.get(owner); settings.accept(ctx);
                int style = currentStyle();
                if (style < 0) {
                    renderedStyles.put(owner, style);
                    return result;
                }
                Canvas canvas=(Canvas)chain.getArg(0);
                // Surface rendering is hardware-backed; keep native software fallback usable.
                if(!canvas.isHardwareAccelerated())return result;
                Frame frame=frames.get(owner);
                if(frame==null) {
                    Drawable source=sources.get(owner);
                    if(source==null)return result;
                    frame=createFrame(ctx,source,(Point)size.get(owner)); frames.put(owner,frame);
                }
                synchronized(frame) {
                    frame.renderer.drawIcon(ctx, canvas, frame.bounds, 1f, frame.layers);
                    renderedStyles.put(owner, style);
                }
            } catch(Exception | LinkageError error) {
                if(errors.add(owner))log.accept("Cannot render animated launcher icon contour",error);
            }
            return result;
        },Canvas.class);
        for(Method method:type.getDeclaredMethods()) {
            String mName=method.getName();
            if(mName.equals("recordOriginalBtv")||mName.equals("setIcon")||mName.equals("onDrawForeground")||mName.equals("draw"))
                deoptimize.accept(method);
        }
        Class<?> delegate=type.getClassLoader().loadClass("com.meizu.flyme.launcher.floatingsurface.FloatingSurfaceIconDelegate");
        Field delegateIcon=delegate.getDeclaredField("iconDrawable"),delegateSource=delegate.getDeclaredField("btvDrawable");
        delegateIcon.setAccessible(true);delegateSource.setAccessible(true);
        Method drawFrame=delegate.getMethod("drawFrame");
        installer.hook(delegate.getName(),"onAttach",chain -> {
            Object result=chain.proceed();Object owner=chain.getThisObject(),drawable=delegateIcon.get(owner);
            if(drawable!=null) {
                settings.accept((Context)context.get(drawable));
                Integer previous = renderedStyles.get(drawable);
                if (previous != null && previous != currentStyle()) drawFrame.invoke(owner);
            }
            return result;
        },type.getClassLoader().loadClass("com.meizu.flyme.launcher.view.FlymeFloatingIconView"));
        installer.hook(delegate.getName(),"onDrawForeground",chain -> {
            Object owner=chain.getThisObject(),drawable=delegateIcon.get(owner);
            // Initial content is posted inside onCreateLayer, before that method returns.
            if(drawable!=null && !sources.containsKey(drawable))updateSource(drawable,(Drawable)delegateSource.get(owner));
            return chain.proceed();
        },Canvas.class);
        installer.hook(delegate.getName(),"onCreateLayer",chain -> {
            Object result=chain.proceed();Object owner=chain.getThisObject();
            Object drawable=delegateIcon.get(owner);
            if(drawable!=null)updateSource(drawable,(Drawable)delegateSource.get(owner));
            return result;
        });
        for(Method method:delegate.getDeclaredMethods())if(method.getName().equals("onDrawForeground")
                ||method.getName().equals("onCreateLayer")||method.getName().equals("onAttach"))deoptimize.accept(method);
        for(Method method:type.getClassLoader().loadClass("com.meizu.flyme.launcher.floatingsurface.FloatingSurfaceManager").getDeclaredMethods())
            if(method.getName().contains("updateSurfaceContent"))deoptimize.accept(method);
        for(Method method:type.getClassLoader().loadClass("com.meizu.flyme.launcher.floatingsurface.FloatingSurfaceIconDelegate$UpdateSurfaceRunnable").getDeclaredMethods())
            if(method.getName().equals("run"))deoptimize.accept(method);
    }

    private void updateSource(Object owner,Drawable source) {
        if(source!=null)sources.put(owner,source);
        frames.remove(owner);
    }

    private Frame createFrame(Context context,Drawable source,Point size) throws Exception {
        int width=Math.max(1,size.x),height=Math.max(1,size.y);
        Drawable copy=source.getConstantState()==null?source:source.getConstantState().newDrawable(context.getResources());
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        Rect original=new Rect(copy.getBounds());
        synchronized(copy) {
            copy.setBounds(0,0,width,height);
            try(IconContourDrawScope ignored=IconContourDrawScope.enter()) { copy.draw(new Canvas(bitmap)); }
            finally { copy.setBounds(original); }
        }
        int[] pixels=new int[width*height];bitmap.getPixels(pixels,0,width,0,0,width,height);bitmap.recycle();
        float density=context.getResources().getDisplayMetrics().density;
        var layers = new LauncherContourRenderer.IconLayers(pixels, width, height, density, width);
        return new Frame(new LauncherContourRenderer(context), layers, new RectF(0, 0, width, height));
    }

    private record Frame(LauncherContourRenderer renderer, LauncherContourRenderer.IconLayers layers,
                         RectF bounds) {}
}
