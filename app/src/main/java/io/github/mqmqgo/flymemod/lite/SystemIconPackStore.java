package io.github.mqmqgo.flymemod.lite;

import android.content.*;
import android.content.pm.*;
import android.content.res.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import android.util.Xml;
import java.io.*;
import java.util.*;
import java.util.concurrent.Executors;
import org.xmlpull.v1.XmlPullParser;

final class SystemIconPackStore {
    static final Uri URI=Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".icons");
    private static SystemIconPackStore instance;
    static synchronized SystemIconPackStore get(Context context) {
        if(instance==null) instance=new SystemIconPackStore(context.getApplicationContext());
        return instance;
    }
    private final Context context;
    private final SharedPreferences settings, selection;
    private final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor(task ->
            new Thread(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                task.run();
            }, "FlymeIconIndex"));
    private final SystemIconPackIndex.Generation<Snapshot> generations=new SystemIconPackIndex.Generation<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener changes=(p,key)-> {
        if(key == null || ModuleSettings.SYSTEM_ICON_PACK.equals(key)
                || ModuleSettings.SYSTEM_ICON_PACK_MASK.equals(key)) rebuild();
    };
    private record MaskFiles(String mask, String back, String front, float scale, int inset) {}
    private record Snapshot(String id,File directory,Map<String,SystemIconPackIndex.App> apps,
                            Map<String,String> files,int density, MaskFiles mask) {}
    private SystemIconPackStore(Context context) {
        this.context=context;
        settings=ModuleSettings.preferences(context);
        selection=context.createDeviceProtectedStorageContext().getSharedPreferences("system_icon_pack_selection",0);
        settings.registerOnSharedPreferenceChangeListener(changes);
        rebuild();
    }
    synchronized void select(String pack) {
        if(pack==null || !(pack.equals("SYSTEM_ICONS") || pack.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")))
            throw new IllegalArgumentException("Invalid icon pack");
        if(pack.equals(selection.getString("pack",""))) return;
        selection.edit().putString("pack",pack).commit();
        rebuild();
    }
    void rebuild() {
        boolean wasReady=generations.get()!=null;
        long ticket=generations.invalidate();
        boolean enabled=settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK, false);
        if(enabled || wasReady) context.getContentResolver().notifyChange(URI,null);
        if(!enabled) return;
        String pack=selection.getString("pack","");
        // Until Launcher has reported its actual selection, never guess a pack from installed themes.
        if(pack.isEmpty()) return;
        worker.execute(()->build(ticket,pack));
    }
    private void build(long ticket,String pack) {
        File directory=null;
        try {
            if(generations.ticket()!=ticket) return;
            PackageManager pm=context.getPackageManager();
            SystemIconPackIndex index=new SystemIconPackIndex();
            IconPackMask layers = new IconPackMask();
            Resources resources=null;
            if(!pack.equals("SYSTEM_ICONS")) {
                // A fresh version's Resources and a fresh generation prevent APK update reuse.
                try {
                    resources=pm.getResourcesForApplication(pm.getApplicationInfo(pack,0));
                    parse(resources,pack,index,layers);
                } catch(PackageManager.NameNotFoundException missing) { /* An uninstalled pack yields native misses. */ }
            }
            LinkedHashMap<String,List<String>> entrances=new LinkedHashMap<>();
            Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for(ResolveInfo resolved:pm.queryIntentActivities(query,0)) {
                ActivityInfo activity=resolved.activityInfo;
                if(activity==null) continue;
                String component=SystemIconPackIndex.component(activity.packageName+"/"+activity.name);
                // Keep alias names, not targetActivity: the alias is the entry Launcher actually resolves.
                entrances.computeIfAbsent(activity.packageName,k->new ArrayList<>()).add(component);
            }
            LinkedHashMap<String,SystemIconPackIndex.App> apps=new LinkedHashMap<>();
            LinkedHashSet<String> needed=new LinkedHashSet<>();
            // QUERY_ALL_PACKAGES is explicitly declared; includes system/non-launchable/disabled packages.
            for(ApplicationInfo app:pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)) {
                if(generations.ticket()!=ticket) return;
                if(!index.contains(app.packageName)) continue;
                ArrayList<String> entry=new ArrayList<>(entrances.getOrDefault(app.packageName,List.of()));
                Intent launch=entry.size() > 1 ? pm.getLaunchIntentForPackage(app.packageName) : null;
                String preferred=launch==null || launch.getComponent()==null?null:launch.getComponent().flattenToString();
                preferred=SystemIconPackIndex.component(preferred);
                if(preferred!=null && entry.remove(preferred)) entry.add(0,preferred);
                SystemIconPackIndex.App mapped=index.resolve(app.packageName,entry);
                apps.put(app.packageName,mapped);
                if(!mapped.defaultIcon().isEmpty()) needed.add(mapped.defaultIcon());
                for(String icon:mapped.entrances().values()) if(!icon.isEmpty()) needed.add(icon);
            }
            String id=UUID.randomUUID().toString();
            File parent=new File(context.getCacheDir(),"system-icon-pack");
            if(!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create icon cache");
            directory=new File(parent,id);
            if(!directory.mkdir()) throw new IOException("Cannot create icon generation");
            int density=Math.max(160,context.getResources().getDisplayMetrics().densityDpi)*2;
            int size=Math.max(48,Math.round(48*density/160f));
            LinkedHashMap<String,String> files=new LinkedHashMap<>();
            for(String name:needed) {
                if(generations.ticket()!=ticket) { delete(directory); return; }
                int resource=IconPackMask.resource(resources,pack,name);
                if(resource==0) continue;
                try {
                    Bitmap pixels = render(resources,resource,size,density);
                    if (pixels == null) continue;
                    try { save(directory,files,name,pixels); }
                    finally { pixels.recycle(); }
                } catch(RuntimeException error) {
                    // A malformed declared icon is a native fallback, never a synthetic mask.
                    Log.w("FlymeMod","Cannot cache declared icon "+pack+":"+name,error);
                }
            }
            MaskFiles mask = null;
            if (resources != null && settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK_MASK, true)
                    && generations.ticket() == ticket) {
                try {
                    mask = buildMask(resources, pack, layers, index, directory, files, size, density);
                } catch (IOException | RuntimeException error) {
                    Log.w("FlymeMod", "Cannot prepare optional icon pack mask", error);
                }
            }
            Snapshot next=new Snapshot(id,directory,Collections.unmodifiableMap(apps),
                    Collections.unmodifiableMap(files),density,mask);
            if(!generations.publish(ticket,next)) { delete(directory); return; }
            context.getContentResolver().notifyChange(URI,null);
            for(File old:Objects.requireNonNullElse(parent.listFiles(),new File[0])) if(!old.equals(directory)) delete(old);
        } catch(Exception error) {
            if(directory!=null) delete(directory);
            Log.e("FlymeMod","Cannot build system application icon pack cache",error);
        }
    }
    private static String save(File dir, Map<String,String> files, String name, Bitmap bitmap) throws IOException {
        if (bitmap == null) return null;
        String file = files.size() + ".png";
        try (OutputStream output = new FileOutputStream(new File(dir, file))) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("Icon compression failed");
        }
        files.put(name, file);
        return file;
    }

    private static Bitmap render(Resources res, int id, int size, int density) {
        if (id == 0) return null;
        try (IconContourDrawScope ignored = IconContourDrawScope.enter()) {
            return ColorOsIconPackCatalog.render(res.getDrawableForDensity(id, density, null), size);
        } catch (RuntimeException unsupported) { return null; }
    }

    private static MaskFiles buildMask(Resources res, String pack, IconPackMask layers, SystemIconPackIndex index,
                                       File dir, Map<String,String> files, int size, int density) throws IOException {
        Bitmap back = render(res, layers.back, size, density);
        Bitmap mask = render(res, layers.mask, size, density);
        Bitmap front = null;
        try {
            int[] pixels = new int[size * size];
            boolean valid = false;
            if (mask != null) {
                mask.getPixels(pixels, 0, size, 0, 0, size, size);
                valid = IconPackShape.normalize(pixels, size);
            }
            if (!valid && back != null) {
                back.getPixels(pixels, 0, size, 0, 0, size, size);
                valid = (pixels[(size / 2) * size + size / 2] >>> 24) >= 128
                        && IconPackShape.normalize(pixels, size);
            }
            if (!valid) {
                IconPackShape shape = new IconPackShape(size);
                for (String name : index.sampleNames(32)) {
                    Bitmap sample = render(res, IconPackMask.resource(res, pack, name), size, density);
                    if (sample == null) continue;
                    try {
                        sample.getPixels(pixels, 0, size, 0, 0, size, size);
                        shape.sample(pixels);
                    } finally { sample.recycle(); }
                    if (shape.full()) break;
                }
                pixels = shape.consensus();
                if (pixels == null) return null;
            }
            if (mask == null) mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            mask.setPixels(pixels, 0, size, 0, 0, size, size);
            int inset = size / 2;
            for (int i = 0; i < pixels.length && inset > 0; i++) {
                if (pixels[i] >>> 24 < 128) continue;
                int x = i % size, y = i / size;
                inset = Math.min(inset, Math.min(Math.min(x, y), size - 1 - Math.max(x, y)));
            }
            front = render(res, layers.front, size, density);
            return new MaskFiles(save(dir, files, ":mask", mask), save(dir, files, ":back", back),
                    save(dir, files, ":front", front), layers.scale, Math.max(0, inset - 1));
        } finally {
            if (mask != null) mask.recycle();
            if (back != null) back.recycle();
            if (front != null) front.recycle();
        }
    }

    private static void parse(Resources resources,String pack,SystemIconPackIndex index, IconPackMask layers)throws Exception {
        int xml=resources.getIdentifier("appfilter","xml",pack);
        if(xml!=0) {
            try(XmlResourceParser parser=resources.getXml(xml)) { parse(parser,resources,pack,index,layers); }
        } else {
            try(InputStream input=resources.getAssets().open("appfilter.xml")) {
                XmlPullParser parser=Xml.newPullParser(); parser.setInput(input,"UTF-8"); parse(parser,resources,pack,index,layers);
            } catch(FileNotFoundException missing) { /* No declarations means all packages miss. */ }
        }
    }
    private static void parse(XmlPullParser parser,Resources resources,String pack,SystemIconPackIndex index,
                              IconPackMask layers)throws Exception {
        for(int event=parser.getEventType();event!=XmlPullParser.END_DOCUMENT;event=parser.next()) {
            if (event != XmlPullParser.START_TAG) continue;
            if("item".equalsIgnoreCase(parser.getName())) {
                String drawable=parser.getAttributeValue(null,"drawable");
                if(drawable!=null) drawable=ColorOsIconPackCatalog.resourceName(drawable);
                if(drawable!=null && IconPackMask.resource(resources,pack,drawable)!=0)
                    index.add(parser.getAttributeValue(null,"component"),drawable);
            } else layers.read(parser, resources, pack);
        }
    }
    Bundle lookup(String pkg,String component,int user) {
        Bundle result=new Bundle();
        if(!settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK, false) || user!=android.os.Process.myUid()/100000) return result;
        synchronized(generations) {
            Snapshot snapshot=generations.get();
            if(snapshot==null) return result;
            SystemIconPackIndex.App app=snapshot.apps.get(pkg);
            String name=app==null?"":app.forComponent(component);
            String file=snapshot.files.get(name);
            if(file==null && app!=null) file=snapshot.files.get(app.fallback());
            result.putString("generation",snapshot.id);
            if(file!=null) result.putString("file",snapshot.id+"/"+file);
            else if (app == null && snapshot.mask != null) {
                MaskFiles layers = snapshot.mask;
                result.putString("mask", snapshot.id + "/" + layers.mask);
                if (layers.back != null) result.putString("back", snapshot.id + "/" + layers.back);
                if (layers.front != null) result.putString("front", snapshot.id + "/" + layers.front);
                result.putFloat("scale", layers.scale);
                result.putInt("inset", layers.inset);
            } else return result;
            result.putInt("density",snapshot.density);
            return result;
        }
    }
    ParcelFileDescriptor open(Uri uri)throws FileNotFoundException {
        synchronized(generations) {
            Snapshot snapshot=generations.get(); List<String> parts=uri.getPathSegments();
            if(!settings.getBoolean(ModuleSettings.SYSTEM_ICON_PACK, false) || snapshot==null || parts.size()!=2
                    || !snapshot.id.equals(parts.get(0)) || !snapshot.files.containsValue(parts.get(1)))
                throw new FileNotFoundException("Icon cache generation unavailable");
            return ParcelFileDescriptor.open(new File(snapshot.directory,parts.get(1)),ParcelFileDescriptor.MODE_READ_ONLY);
        }
    }
    private static void delete(File file) {
        File[] children=file.listFiles(); if(children!=null) for(File child:children) delete(child);
        file.delete();
    }
}
