package io.github.mqmqgo.flymemod.lite;

import android.content.*;
import android.database.ContentObserver;
import android.os.*;
import java.lang.reflect.*;
import java.util.function.*;

final class SystemIconPackLauncherHooks {
    private final SharedPreferences settings;
    private final BiConsumer<String,Throwable> log;
    private final Handler main=new Handler(Looper.getMainLooper());
    private String published;
    private String requested;
    private boolean publishing;
    private final java.util.concurrent.ExecutorService publisher=java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
        Thread thread=new Thread(task,"FlymeIconSelection"); thread.setDaemon(true); return thread;
    });
    SystemIconPackLauncherHooks(SharedPreferences settings,BiConsumer<String,Throwable> log) { this.settings=settings; this.log=log; }
    void install(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize) {
        // Drag, pack selection and Quickstep vary independently across Flyme releases.
        try {
            installSelection(loader, installer, deoptimize);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log.accept("Cannot observe Launcher icon pack selection", error);
        }
        try {
            new RecentTaskIconHooks(loader, settings, log).install(loader, installer, deoptimize);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log.accept("Cannot resolve recent task identity", error);
        }
        try {
            installDrag(loader, installer, deoptimize);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log.accept("Cannot preserve native Launcher drag icons", error);
        }
    }
    private void installDrag(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize)
            throws ReflectiveOperationException {
        Class<?> utilities=loader.loadClass("com.android.launcher3.Utilities");
        Class<?> itemInfo=loader.loadClass("com.android.launcher3.model.data.ItemInfo");
        Method fullDrawable=utilities.getDeclaredMethod("getFullDrawable",Context.class,itemInfo,
                int.class,int.class,boolean.class);
        installer.hook(utilities.getName(),fullDrawable.getName(),chain->{
            if(!settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK,false))return chain.proceed();

            try(SystemIconPackClient.NativeScope ignored=SystemIconPackClient.nativeScope()){
                return chain.proceed();
            }
        },Context.class,itemInfo,int.class,int.class,boolean.class);
        deoptimize.accept(fullDrawable);
        for(Method method:loader.loadClass("com.android.launcher3.dragndrop.DragView").getDeclaredMethods())
            if(method.getName().contains("setItemInfo"))deoptimize.accept(method);
    }
    private void installSelection(ClassLoader loader, HookInstaller installer, Consumer<Method> deoptimize)
            throws ReflectiveOperationException {
        Class<?> packs=loader.loadClass("com.meizu.flyme.launcher.iconpack.AppIconPackLoader");
        Method current=packs.getDeclaredMethod("getCurrentIconPack",Context.class);
        packs.getDeclaredMethod("setCurrentIconPack",Context.class,String.class);
        installer.hook(packs.getName(),"getCurrentIconPack",chain -> {
            Object result=chain.proceed(); publish((Context)chain.getArg(0),(String)result); return result;
        },Context.class);
        installer.hook(packs.getName(),"setCurrentIconPack",chain -> {
            Object result=chain.proceed(); publish((Context)chain.getArg(0),(String)chain.getArg(1)); return result;
        },Context.class,String.class);
        installer.hook("com.meizu.flyme.launcher.LauncherApplication","onCreate",chain -> {
            Object result=chain.proceed(); Context context=(Context)chain.getThisObject();
            publish(context,(String)current.invoke(null,context));
            // Re-read on option changes too, rather than relying on a historical module-side selection.
            context.getContentResolver().registerContentObserver(ModuleSettings.URI,false,new ContentObserver(main) {
                @Override public void onChange(boolean selfChange) {
                    try { publish(context,(String)current.invoke(null,context)); }
                    catch(ReflectiveOperationException error) { log.accept("Cannot read selected Launcher icon pack",error); }
                }
            });
            return result;
        });
        for (Method method : packs.getDeclaredMethods()) deoptimize.accept(method);
        Class<?> panel = loader.loadClass("com.meizu.flyme.launcher.view.MzLauncherIconPanelLayout");
        for (Method method : panel.getDeclaredMethods()) deoptimize.accept(method);
    }
    private void publish(Context context,String pack) {
        if(pack==null) return;
        synchronized(this) {
            if(pack.equals(requested) && publishing || pack.equals(published) && !publishing) return;
            requested=pack;
            SystemIconPackClient.invalidate();
            if(publishing) return;
            publishing=true;
        }
        Context app=context.getApplicationContext();
        publisher.execute(()-> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            while(true) {
                String target;
                synchronized(this) { target=requested; }
                boolean success=false;
                try {
                    // Provider restart and disk-backed selection publication may take seconds.
                    app.getContentResolver().call(SystemIconPackStore.URI,"selection",target,null);
                    success=true;
                } catch(RuntimeException error) { log.accept("Cannot publish selected Launcher icon pack",error); }
                synchronized(this) {
                    if(success) published=target;
                    if(target.equals(requested)) { publishing=false; return; }
                }
            }
        });
    }
}
