package com.kubo.demo;

import com.sun.javafx.scene.SceneHelper;
import com.sun.javafx.tk.TKScene;
import com.sun.javafx.tk.TKSceneListener;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/**
 * The mouse of whoever is filming. While a film plays it does nothing in Kubo: bumped, it would light things up, and
 * Kubo would take a click made at that moment for a drag. The keyboard still answers.
 */
final class RealMouse {

    private static boolean held;

    private RealMouse() {
    }

    /** On the JavaFX thread, like the rest. */
    static void hold(boolean hold) {
        held = hold;
        watch();
    }

    /** Called again as windows open: each one has its own way in. */
    static void watch() {
        if (!held) {
            return;
        }
        for (Window window : Window.getWindows()) {
            if (!(window instanceof Stage stage && Cue.is(stage)) && window.getScene() != null) {
                between(window.getScene());
            }
        }
    }

    private static void between(Scene scene) {
        TKScene peer = SceneHelper.getPeer(scene);
        if (peer == null) {
            return;
        }
        try {
            Field field = Class.forName("com.sun.javafx.tk.quantum.GlassScene").getDeclaredField("sceneListener");
            field.setAccessible(true);
            Object real = field.get(peer);
            if (real == null || Proxy.isProxyClass(real.getClass())) {
                return;
            }
            peer.setTKSceneListener((TKSceneListener) Proxy.newProxyInstance(TKSceneListener.class.getClassLoader(),
                    new Class<?>[]{TKSceneListener.class}, (proxy, method, with) -> {
                        if (held && method.getName().matches("(mouse|scroll|menu|zoom|rotate|swipe|touch)Event.*")) {
                            return null;
                        }
                        try {
                            return method.invoke(real, with);
                        } catch (InvocationTargetException thrown) {
                            throw thrown.getCause();
                        }
                    }));
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }
}
