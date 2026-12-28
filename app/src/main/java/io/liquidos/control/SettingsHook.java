package io.liquidos.control;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

final class SettingsHook {
    static final String PKG = "com.android.settings";
    private static final String MODULE_PKG = "io.liquidos.control";
    private static final String MODULE_ACT = "io.liquidos.control.MainActivity";
    private static final String TITLE = "LiquidOS Tweaks";
    private static final String SUMMARY = "";
    private static final String TAG = "LiquidOS";
    private static final int TILE_ID = -1280397139;

    private final XposedModule module;
    private volatile WeakReference<Object> adapterRef;
    private Field fAdapterList;
    private Field fItemObj;
    private Field fItemView;
    private Field fItems;
    private Field fVList;
    private Constructor<?> itemCtor;
    private int layoutTile;
    private Method mCardStyle;
    private Object tile;
    private Class<?> tileCls;
    private final java.util.concurrent.ConcurrentHashMap<String, Method> methodCache = new java.util.concurrent.ConcurrentHashMap<>(16);
    private static final View.OnClickListener LAUNCH_CLICK = v -> {
        try {
            v.getContext().startActivity(launchIntent());
        } catch (Throwable t) {
            Log.e(TAG, "launch LiquidOS Control failed", t);
        }
    };

    SettingsHook(XposedModule module) {
        this.module = module;
    }

    void install(ClassLoader cl) throws Throwable {
        Class<?> cA = cl.loadClass("com.vivo.settings.dashboard.a");
        Class<?> cAB = cl.loadClass("com.vivo.settings.dashboard.a$b");
        Class<?> cH0 = cl.loadClass("com.vivo.settings.dashboard.h0");
        Class<?> cH0E = cl.loadClass("com.vivo.settings.dashboard.h0$e");
        Class<?> cH0H = cl.loadClass("com.vivo.settings.dashboard.h0$h");
        this.tileCls = cl.loadClass("com.vivo.settings.settingslib.drawer.Tile");

        this.itemCtor = acc(cAB.getDeclaredConstructor(Object.class, int.class, int.class));
        this.fItems = acc(cA.getDeclaredField("a"));
        this.fItemObj = acc(cAB.getDeclaredField("a"));
        this.fVList = acc(cH0E.getDeclaredField("h"));
        this.fItemView = findItemView(cH0E);
        for (Method m : cH0E.getDeclaredMethods()) {
            if (m.getName().equals("c") && m.getParameterCount() == 2 && m.getParameterTypes()[1] == tileCls) {
                this.mCardStyle = acc(m);
            }
        }
        this.layoutTile = acc(cH0.getDeclaredField("l")).getInt(null);
        this.fAdapterList = acc(cH0.getDeclaredField("i"));

        module.hook(cH0.getDeclaredMethod("B", List.class, List.class))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object r = chain.proceed();
                    adapterRef = new WeakReference<>(chain.getThisObject());
                    try {
                        Object listHolder = fAdapterList.get(chain.getThisObject());
                        if (listHolder != null && inject(listHolder)) {
                            call(chain.getThisObject(), "x", "LiquidOS entry");
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "settings entry inject failed", t);
                    }
                    return r;
                });

        Method bindM = null;
        for (Method m : cH0H.getDeclaredMethods()) {
            if (m.getName().equals("e") && m.getParameterCount() == 6 && m.getParameterTypes()[0] == tileCls) {
                bindM = m;
                break;
            }
        }
        if (bindM == null) throw new NoSuchMethodException("h0$h.e(Tile,...)");
        module.hook(bindM)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object arg = chain.getArg(0);
                    if (arg == null || arg != tile) return chain.proceed();
                    boolean origOk = false;
                    try {
                        chain.proceed();
                        origOk = true;
                    } catch (Throwable ignored) {}
                    try {
                        decorate(chain.getThisObject(), origOk);
                    } catch (Throwable t) {
                        Log.e(TAG, "settings decorate failed", t);
                    }
                    return null;
                });

        Conf.subscribe(k -> {
            if ("settings_entry".equals(k)) liveToggle();
        });

        Log.i(TAG, "SettingsHook v10.0 installed");
        try { module.log(Log.INFO, TAG, "SettingsHook v10.0 installed"); } catch (Throwable ignored) {}
    }

    private void liveToggle() {
        WeakReference<Object> ref = adapterRef;
        Object adapter = ref == null ? null : ref.get();
        if (adapter == null) return;
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                Object listHolder = fAdapterList.get(adapter);
                if (listHolder == null) return;
                boolean show = Conf.getBool("persist.land.settings_entry", true);
                boolean changed;
                synchronized (adapter) {
                    changed = show ? inject(listHolder) : remove(listHolder);
                }
                if (changed) call(adapter, "notifyDataSetChanged");
            } catch (Throwable t) {
                Log.e(TAG, "settings live toggle failed", t);
            }
        });
    }

    private boolean remove(Object listHolder) throws Throwable {
        if (tile == null) return false;
        List<?> list = (List<?>) fItems.get(listHolder);
        if (list == null) return false;
        boolean changed = false;
        Iterator<?> it = list.iterator();
        while (it.hasNext()) {
            if (fItemObj.get(it.next()) == tile) {
                it.remove();
                changed = true;
            }
        }
        return changed;
    }

    static Intent launchIntent() {
        return new Intent(Intent.ACTION_MAIN)
                .setComponent(new ComponentName(MODULE_PKG, MODULE_ACT))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private Object tile() throws Throwable {
        if (tile != null) return tile;
        Object t = tileCls.getDeclaredConstructor().newInstance();
        set(t, "a", TITLE);
        set(t, "e", SUMMARY);
        set(t, "n", TILE_ID);
        set(t, "r", true);
        set(t, "i", launchIntent());
        try {
            Bitmap bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            EntryIcon icon = new EntryIcon();
            icon.setBounds(0, 0, 96, 96);
            icon.draw(new Canvas(bmp));
            set(t, "g", Icon.createWithBitmap(bmp));
        } catch (Throwable ignored) {}
        tile = t;
        return t;
    }

    @SuppressWarnings("unchecked")
    private boolean inject(Object listHolder) throws Throwable {
        if (!Conf.getBool("persist.land.settings_entry", true)) return false;
        List<Object> list = (List<Object>) fItems.get(listHolder);
        if (list == null) return false;
        Object t = tile();
        for (Object item : list) {
            if (fItemObj.get(item) == t) return false;
        }
        list.add(0, itemCtor.newInstance(t, layoutTile, Objects.hash(TITLE)));
        return true;
    }

    private void decorate(Object holder, boolean origOk) throws Throwable {
        View view = (View) fItemView.get(holder);
        if (view == null) return;
        Object vlist = fVList.get(holder);
        if (vlist != null) {
            if (!origOk) {
                call(vlist, "setTitle", TITLE);
                if (mCardStyle != null) mCardStyle.invoke(holder, vlist, tile);
            }
            call(vlist, "setPriorityWidthStates", 1);
            call(vlist, "setShowSummary", false);
            call(vlist, "setSummary", "");
            EntryIcon icon = new EntryIcon();
            if (!call(vlist, "setIcon", icon)) {
                Object iv = call0(vlist, "getIconView");
                if (iv instanceof ImageView) ((ImageView) iv).setImageDrawable(icon);
            }
            call(vlist, "setContentDescription", TITLE);
        }
        view.setEnabled(true);
        view.setClickable(true);
        view.setOnClickListener(LAUNCH_CLICK);
    }

    private void set(Object obj, String field, Object val) throws Throwable {
        acc(tileCls.getDeclaredField(field)).set(obj, val);
    }

    private static <T extends AccessibleObject> T acc(T o) {
        o.setAccessible(true);
        return o;
    }

    private static Field findItemView(Class<?> cls) throws NoSuchFieldException {
        for (Class<?> c = cls; c != null; c = c.getSuperclass()) {
            try { return acc(c.getDeclaredField("itemView")); }
            catch (NoSuchFieldException ignored) {}
        }
        throw new NoSuchFieldException("itemView");
    }

    private boolean call(Object obj, String name, Object... args) {
        try {
            invoke(obj, name, args);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private Object call0(Object obj, String name) {
        try {
            return invoke(obj, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object invoke(Object obj, String name, Object... args) throws Throwable {
        String cacheKey = obj.getClass().getName() + "#" + name + "#" + args.length;
        Method cached = methodCache.get(cacheKey);
        if (cached != null) {
            return cached.invoke(obj, args);
        }
        for (Class<?> c = obj.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                    Class<?>[] pts = m.getParameterTypes();
                    boolean match = true;
                    for (int i = 0; i < pts.length && match; i++) {
                        match = fits(pts[i], args[i]);
                    }
                    if (match) {
                        m.setAccessible(true);
                        methodCache.put(cacheKey, m);
                        return m.invoke(obj, args);
                    }
                }
            }
        }
        throw new NoSuchMethodException(obj.getClass().getName() + "." + name);
    }

    private static boolean fits(Class<?> cls, Object arg) {
        if (arg == null) return !cls.isPrimitive();
        if (cls == int.class) return arg instanceof Integer;
        if (cls == boolean.class) return arg instanceof Boolean;
        if (cls == float.class) return arg instanceof Float;
        if (cls == long.class) return arg instanceof Long;
        return cls.isInstance(arg);
    }

    static final class EntryIcon extends Drawable {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint drop = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final RectF insetRect = new RectF();
        private final Path dropPath = new Path();

        EntryIcon() {
            rim.setStyle(Paint.Style.STROKE);
            rim.setColor(0x266082AA);
            shadow.setStyle(Paint.Style.FILL);
            shadow.setColor(0x1E0066EE);
            drop.setStyle(Paint.Style.FILL);
            shine.setStyle(Paint.Style.STROKE);
            shine.setStrokeCap(Paint.Cap.ROUND);
            shine.setColor(0xD8FFFFFF);
        }

        @Override public int getIntrinsicWidth() { return 96; }
        @Override public int getIntrinsicHeight() { return 96; }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public void setColorFilter(ColorFilter colorFilter) {}

        @Override
        protected void onBoundsChange(Rect bounds) {
            bg.setShader(new LinearGradient(
                    bounds.exactCenterX(), bounds.top, bounds.exactCenterX(), bounds.bottom,
                    new int[]{0xFFFFFFFF, 0xFFF4F8FC, 0xFFE6EEF7},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP));
            drop.setShader(new LinearGradient(
                    bounds.left + bounds.width() * 0.30f, bounds.top + bounds.height() * 0.22f,
                    bounds.left + bounds.width() * 0.70f, bounds.top + bounds.height() * 0.80f,
                    new int[]{0xFF2CE0FF, 0xFF0099FF, 0xFF005CE6},
                    new float[]{0f, 0.48f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height());
            if (s <= 0f) return;
            float l = b.exactCenterX() - s / 2f;
            float t = b.exactCenterY() - s / 2f;
            rect.set(l, t, l + s, t + s);
            float r = s * 0.28f;
            canvas.drawRoundRect(rect, r, r, bg);
            rim.setStrokeWidth(Math.max(1f, s * 0.022f));
            float inset = s * 0.015f;
            insetRect.set(l + inset, t + inset, l + s - inset, t + s - inset);
            canvas.drawRoundRect(insetRect, r * 0.95f, r * 0.95f, rim);

            float cx = rect.centerX();
            float cy = rect.centerY();
            buildDroplet(cx, cy + s * 0.025f, s);
            canvas.drawPath(dropPath, shadow);

            buildDroplet(cx, cy, s);
            canvas.drawPath(dropPath, drop);

            shine.setStrokeWidth(Math.max(1.4f, s * 0.036f));
            canvas.drawArc(cx - s * 0.135f, cy - s * 0.01f, cx + s * 0.135f, cy + s * 0.22f, 118f, 52f, false, shine);
        }

        private void buildDroplet(float cx, float cy, float s) {
            dropPath.reset();
            float topY = cy - s * 0.285f;
            dropPath.moveTo(cx, topY);
            dropPath.cubicTo(cx - s * 0.075f, cy - s * 0.145f, cx - s * 0.225f, cy - s * 0.005f, cx - s * 0.225f, cy + s * 0.115f);
            dropPath.cubicTo(cx - s * 0.225f, cy + s * 0.238f, cx - s * 0.125f, cy + s * 0.295f, cx, cy + s * 0.295f);
            dropPath.cubicTo(cx + s * 0.125f, cy + s * 0.295f, cx + s * 0.225f, cy + s * 0.238f, cx + s * 0.225f, cy + s * 0.115f);
            dropPath.cubicTo(cx + s * 0.225f, cy - s * 0.005f, cx + s * 0.075f, cy - s * 0.145f, cx, topY);
            dropPath.close();
        }

        @Override
        public void setAlpha(int alpha) {
            bg.setAlpha(alpha);
            drop.setAlpha(alpha);
            shine.setAlpha(alpha);
            invalidateSelf();
        }
    }
}
