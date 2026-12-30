package studio.luma.prism;

import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;

import static android.opengl.EGL14.*;
import static android.opengl.GLES20.*;

/**
 * ARCore's default texture update path requires a current GL context and OES
 * texture even though Prism only consumes the matching CPU image. Owned by the
 * camera HandlerThread. No window, render loop or second camera stream.
 */
final class ArGl {
    private EGLDisplay display = EGL_NO_DISPLAY;
    private EGLContext context = EGL_NO_CONTEXT;
    private EGLSurface surface = EGL_NO_SURFACE;
    private final int[] texture = new int[1];
    private boolean initialized, current;

    int open() {
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        require(display != EGL_NO_DISPLAY, "display");
        int[] version = new int[2];
        initialized = eglInitialize(display, version, 0, version, 1);
        require(initialized, "initialize");
        int[] attr = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
                      EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE};
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        require(eglChooseConfig(display, attr, 0, configs, 0, 1, count, 0)
                && count[0]>0 && configs[0]!=null, "choose config");
        context = eglCreateContext(display, configs[0], EGL_NO_CONTEXT,
                new int[]{EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE}, 0);
        require(context != EGL_NO_CONTEXT, "create context");
        surface = eglCreatePbufferSurface(display, configs[0],
                new int[]{EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE}, 0);
        require(surface != EGL_NO_SURFACE, "create surface");
        current = eglMakeCurrent(display, surface, surface, context);
        require(current, "make current");

        int target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
        glGenTextures(1, texture, 0);
        glBindTexture(target, texture[0]);
        glTexParameteri(target, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(target, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(target, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(target, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glBindTexture(target, 0);
        int error = glGetError();
        if (texture[0]==0 || error!=GL_NO_ERROR)
            throw new IllegalStateException("ARCore external texture error " + error);
        return texture[0];
    }

    private static void require(boolean ok, String step) {
        if (!ok) throw new IllegalStateException("EGL " + step + " error " + eglGetError());
    }

    void close() {
        if (!initialized) return;
        if (current) {
            if (texture[0]!=0) glDeleteTextures(1, texture, 0);
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            current = false;
        }
        if (surface!=EGL_NO_SURFACE) eglDestroySurface(display, surface);
        if (context!=EGL_NO_CONTEXT) eglDestroyContext(display, context);
        eglReleaseThread();
        eglTerminate(display);
        initialized = false;
    }
}
