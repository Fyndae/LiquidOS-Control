package io.liquidos.control;

import android.graphics.Paint;
import android.graphics.Shader;

import java.lang.reflect.Field;

final class GlassPaint extends Paint {
    static volatile boolean dot = false;
    static volatile boolean enabled = true;
    private final Object animator;
    private final Field blurVisible;

    GlassPaint(Paint paint, Object animator, Field blurVisible) {
        super(paint);
        this.animator = animator;
        this.blurVisible = blurVisible;
    }

    private boolean active() {
        if (!enabled || animator == null || blurVisible == null || dot) return false;
        try {
            return blurVisible.getBoolean(animator);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void setColor(int color) {
        if (active()) color = 0;
        super.setColor(color);
    }

    @Override
    public Shader setShader(Shader shader) {
        if (active()) {
            super.setColor(0);
            return super.setShader(null);
        }
        return super.setShader(shader);
    }
}
