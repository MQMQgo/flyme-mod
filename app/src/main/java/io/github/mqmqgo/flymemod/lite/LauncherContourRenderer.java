package io.github.mqmqgo.flymemod.lite;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.view.View;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

final class LauncherContourRenderer {
    private static volatile String cachedRoundSource, cachedIconPathSource, cachedSoftSource;
    private static final Map<Bitmap, CoverageEntry> coverageCache = Collections.synchronizedMap(new WeakHashMap<>());
    private RuntimeShader round, nativeCurve, soft, maskOwner;
    private final UniformState roundUniforms = new UniformState(), nativeUniforms = new UniformState(),
            softUniforms = new UniformState();
    private Bitmap inputMask;
    private int inputGeneration;
    private BitmapShader maskInput;
    private final Matrix inputScale = new Matrix();
    private final Matrix shadeScale = new Matrix();
    private float inputWidth, inputHeight;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint pathPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap shadedMask;
    private int shadedGeneration;
    private float shadedWidth, shadedHeight;
    private RenderNode iconNode;
    private Bitmap iconNodeMask;
    private int iconNodeGeneration;
    private float iconNodeWidth, iconNodeHeight, iconNodeDensity;
    private boolean iconNodeNight, iconNodeSoft;
    private final RectF localBounds = new RectF();
    private final float[] edgeParams = new float[16];
    private final float[] shadowParams = new float[16];
    private Bitmap pathMask;
    private Bitmap coverageMask;
    private float coverageHeight;
    private int coverageGeneration;
    private final ContourMaskCache pathCache = new ContourMaskCache();

    LauncherContourRenderer(View view) throws Exception { this(view.getContext()); }
    LauncherContourRenderer(Context context) throws Exception {
        ensureSources(context);
    }
    private static void ensureSources(Context context) throws Exception {
        if (cachedSoftSource != null) return;
        synchronized (LauncherContourRenderer.class) {
            if (cachedSoftSource != null) return;
            Context module = context.createPackageContext(BuildConfig.APPLICATION_ID, 0);
            cachedRoundSource = source(module, "contour_round");
            cachedIconPathSource = source(module, "contour_icon_path");
            cachedSoftSource = source(module, "contour_soft");
        }
    }
    private RuntimeShader roundShader() {
        if (round == null) round = new RuntimeShader(cachedRoundSource);
        return round;
    }
    private RuntimeShader nativeCurveShader() {
        if (nativeCurve == null) nativeCurve = new RuntimeShader(cachedIconPathSource);
        return nativeCurve;
    }
    private RuntimeShader softShader() {
        if (soft == null) soft = new RuntimeShader(cachedSoftSource);
        return soft;
    }
    private static String source(Context context, String name) throws Exception {
        try (java.io.InputStream input = context.getAssets().open("coloros_material/" + name + ".agsl")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
    void drawMenu(View view, Canvas canvas, RectF bounds, float radius) {
        drawMenu(view, canvas, bounds, radius, 1f);
    }

    void drawMenu(View view, Canvas canvas, RectF bounds, float radius, float alpha) {
        drawSurface(view, canvas, bounds, radius, alpha, null, ContourInnerLight.SCENE_LAUNCHER_MENU);
    }

    void drawSurface(View view, Canvas canvas, RectF bounds, float radius, float alpha, Path path, int scene) {
        if (bounds.isEmpty() || alpha <= 0 || !canvas.isHardwareAccelerated()) return;
        boolean useSoft = ContourInnerLight.softForScene(scene);
        Bitmap mask = path == null ? null : pathMask(view, path, Math.round(bounds.width()),
                Math.round(bounds.height()), useSoft);
        draw(view.getContext(), canvas, bounds, radius, alpha, mask, scene, useSoft);
    }

    void drawWidgetMask(View view, Canvas canvas, RectF bounds, float alpha, Bitmap mask) {
        int scene = ContourInnerLight.SCENE_LAUNCHER_WIDGET;
        draw(view.getContext(), canvas, bounds, 0f, alpha, mask, scene, ContourInnerLight.softForScene(scene));
    }

    // All icon sources (home, editor, pack previews and launch animations) use the same mask.
    static final class IconLayers {
        final Bitmap mask;
        private final float shadowDepth;
        private Bitmap shadow;

        IconLayers(int[] pixels, int width, int height, float density, float displayWidth) {
            int[] encoded = IconContourPixels.mask(pixels, width, height, 2f * density * width / displayWidth);
            mask = Bitmap.createBitmap(encoded, width, height, Bitmap.Config.ARGB_8888);
            shadowDepth = 3f * density * width / displayWidth;
            // Both effects use the same alpha threshold. Only classic needs the extra shadow texture.
            if (!ContourInnerLight.softForScene(ContourInnerLight.SCENE_LAUNCHER_ICON)) {
                shadow = createShadow(encoded);
            }
        }

        private Bitmap createShadow(int[] encoded) {
            int w = mask.getWidth(), h = mask.getHeight();
            return Bitmap.createBitmap(IconInnerShadow.pixels(encoded, w, h, shadowDepth),
                    w, h, Bitmap.Config.ARGB_8888);
        }

        Bitmap shadow() {
            if (shadow == null) {
                // First switch from soft to classic. Keep the existing shape, including transparent holes.
                int w = mask.getWidth(), h = mask.getHeight();
                int[] encoded = new int[w * h];
                mask.getPixels(encoded, 0, w, 0, 0, w, h);
                shadow = createShadow(encoded);
            }
            return shadow;
        }
    }

    void drawIcon(Context context, Canvas canvas, RectF bounds, float alpha, IconLayers layers) {
        if (bounds.isEmpty() || alpha <= 0 || !canvas.isHardwareAccelerated()) return;
        boolean useSoft = ContourInnerLight.softForScene(ContourInnerLight.SCENE_LAUNCHER_ICON);
        float clampedAlpha = Math.max(0f, Math.min(1f, alpha));
        if (!useSoft) {
            shadowPaint.setAlpha(Math.round(255f * clampedAlpha));
            canvas.drawBitmap(layers.shadow(), null, bounds, shadowPaint);
        }
        Bitmap mask = layers.mask;
        float width = bounds.width(), height = bounds.height();
        float density = context.getResources().getDisplayMetrics().density;
        boolean night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int generation = mask.getGenerationId();
        if (iconNode == null || !iconNode.hasDisplayList() || iconNodeMask != mask || iconNodeGeneration != generation
                || iconNodeWidth != width || iconNodeHeight != height
                || iconNodeDensity != density || iconNodeNight != night || iconNodeSoft != useSoft) {
            if (iconNode == null) {
                iconNode = new RenderNode("LauncherIconContour");
                iconNode.setUseCompositingLayer(true, null);
            }
            int nodeW = Math.max(1, Math.round(width));
            int nodeH = Math.max(1, Math.round(height));
            iconNode.setPosition(0, 0, nodeW, nodeH);
            RecordingCanvas recording = iconNode.beginRecording(nodeW, nodeH);
            try {
                localBounds.set(0f, 0f, width, height);
                drawIconDirect(context, recording, localBounds, mask, useSoft);
            } finally {
                iconNode.endRecording();
            }
            iconNodeMask = mask;
            iconNodeGeneration = generation;
            iconNodeWidth = width;
            iconNodeHeight = height;
            iconNodeDensity = density;
            iconNodeNight = night;
            iconNodeSoft = useSoft;
        }
        iconNode.setAlpha(clampedAlpha);
        int saved = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        try { canvas.drawRenderNode(iconNode); }
        finally { canvas.restoreToCount(saved); }
    }
    private void drawIconDirect(Context context, Canvas canvas, RectF bounds, Bitmap mask, boolean useSoft) {
        if (!useSoft) drawIconShade(canvas, bounds, mask);
        draw(context, canvas, bounds, 0f, 1f, mask, ContourInnerLight.SCENE_LAUNCHER_ICON, useSoft);
    }
    private void drawIconShade(Canvas canvas, RectF bounds, Bitmap mask) {
        if (shadedMask != mask || shadedGeneration != mask.getGenerationId()
                || shadedWidth != bounds.width() || shadedHeight != bounds.height()) {
            BitmapShader silhouette = new BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            shadeScale.setScale(bounds.width()/mask.getWidth(), bounds.height()/mask.getHeight());
            silhouette.setLocalMatrix(shadeScale);
            Shader gradient = new LinearGradient(0, 0, 0, bounds.height(),
                    Color.TRANSPARENT, 0x1f000000, Shader.TileMode.CLAMP);
            // Mask the gradient to the icon, including transparent holes, before drawing its light.
            iconShadePaint.setShader(new ComposeShader(gradient, silhouette, BlendMode.DST_IN));
            shadedMask = mask; shadedGeneration = mask.getGenerationId();
            shadedWidth = bounds.width(); shadedHeight = bounds.height();
        }
        int saved = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        try { canvas.drawRect(0, 0, bounds.width(), bounds.height(), iconShadePaint); }
        finally { canvas.restoreToCount(saved); }
    }

    private void draw(Context context, Canvas canvas, RectF bounds, float radius, float alpha, Bitmap mask,
                      int scene, boolean useSoft) {
        if (bounds.isEmpty() || alpha <= 0 || !canvas.isHardwareAccelerated()) return;
        RuntimeShader shader = useSoft ? softShader() : mask == null ? roundShader() : nativeCurveShader();
        int maskMode = mask == null ? ContourInnerLight.MASK_NONE : mask == pathMask
                ? ContourInnerLight.MASK_PATH : ContourInnerLight.MASK_SILHOUETTE;
        float width = bounds.width(), height = bounds.height();
        if (mask != null) {
            boolean changed = inputMask != mask || inputGeneration != mask.getGenerationId();
            if (changed) {
                inputMask = mask;
                inputGeneration = mask.getGenerationId();
                maskInput = new BitmapShader(mask, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            }
            if (changed || inputWidth != width || inputHeight != height || maskOwner != shader) {
                inputWidth = width;
                inputHeight = height;
                inputScale.setScale(width / mask.getWidth(), height / mask.getHeight());
                maskInput.setLocalMatrix(inputScale);
                shader.setInputBuffer("uMask", maskInput);
                maskOwner = shader;
            }
        }
        radius = Math.min(radius, Math.min(width, height) / 2f);
        if (useSoft && mask != null && radius <= 0f) radius = maskCoverageHeight(mask, width, height);
        float density = context.getResources().getDisplayMetrics().density;
        boolean night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        UniformState state = useSoft ? softUniforms : mask == null ? roundUniforms : nativeUniforms;
        if (!state.ready || state.width != width || state.height != height || state.radius != radius
                || state.maskMode != maskMode || state.density != density || state.night != night || state.scene != scene) {
            shader.setFloatUniform("u_size", width, height);
            if (useSoft) {
                shader.setFloatUniform("u_notificationCorners", radius, radius, radius, radius);
                ContourInnerLight.configureSoft(shader, density, night, maskMode);
            } else {
                shader.setFloatUniform("u_fadeDistance", 0f);
                shader.setFloatUniform("u_corner", radius);
                shader.setFloatUniform("u_weight", .2f);
                if (mask != null) {
                    shader.setFloatUniform("uMaskDepth", scene == ContourInnerLight.SCENE_LAUNCHER_ICON
                            ? 2f * density : ContourInnerLight.cardMaskDepth(density));
                }
                ContourInnerLight.configure(shader, density, night, scene, edgeParams, shadowParams);
            }
            state.width = width; state.height = height; state.radius = radius; state.maskMode = maskMode;
            state.density = density; state.night = night; state.scene = scene; state.ready = true;
        }
        paint.setShader(shader); paint.setAlpha(Math.round(255f*Math.max(0f, Math.min(1f, alpha))));
        int save = canvas.save(); canvas.translate(bounds.left, bounds.top);
        try { canvas.drawRect(0, 0, width, height, paint); }
        finally { canvas.restoreToCount(save); }
    }
    private float maskCoverageHeight(Bitmap mask, float width, float height) {
        int gen = mask.getGenerationId();
        if (coverageMask != mask || coverageGeneration != gen) {
            CoverageEntry cached = coverageCache.get(mask);
            if (cached != null && cached.generation == gen) {
                coverageHeight = cached.ratio;
            } else {
                int w=mask.getWidth(), h=mask.getHeight(); int[] pixels=new int[w*h];
                mask.getPixels(pixels,0,w,0,0,w,h);
                int left=w, right=-1, top=h, bottom=-1;
                for(int y=0;y<h;y++) for(int x=0;x<w;x++) if((pixels[y*w+x]>>>24)>=128) {
                    left=Math.min(left,x); right=Math.max(right,x); top=Math.min(top,y); bottom=Math.max(bottom,y);
                }
                int leftTop=top, rightTop=top;
                if(right>=left) {
                    while(leftTop<=bottom && (pixels[leftTop*w+left]>>>24)<128) leftTop++;
                    while(rightTop<=bottom && (pixels[rightTop*w+right]>>>24)<128) rightTop++;
                }
                coverageHeight=Math.max(0,Math.min(h/2f,Math.max(leftTop,rightTop)-top))/(float)h;
                coverageCache.put(mask, new CoverageEntry(gen, coverageHeight));
            }
            coverageMask=mask;
            coverageGeneration=gen;
        }
        return Math.min(width/2f,coverageHeight*height);
    }
    private record CoverageEntry(int generation, float ratio) {}
    private static final class UniformState {
        boolean ready, night;
        int scene, maskMode;
        float width, height, radius, density;
    }
    private Bitmap pathMask(View view, Path path, int width, int height, boolean useSoft) {
        float density = view.getResources().getDisplayMetrics().density;
        float stroke = useSoft ? ContourInnerLight.softMaskDepth(density) : ContourInnerLight.cardMaskDepth(density);

        if (pathCache.matches(path,width,height,stroke)) return pathMask;
        Bitmap bitmap = pathMask;
        if (bitmap == null || bitmap.isRecycled() || bitmap.getWidth() != width || bitmap.getHeight() != height) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        } else {
            bitmap.eraseColor(Color.TRANSPARENT);
        }
        ContourMaskCache.rasterize(new Canvas(bitmap), path, pathPaint, stroke, useSoft);
        pathMask = bitmap; pathCache.remember(path,width,height,stroke);
        return bitmap;
    }
}
