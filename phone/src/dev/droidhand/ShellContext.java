package dev.droidhand;

import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/**
 * A Context for a process that app_process started. Android's services check that the caller's
 * package belongs to its user id, and this process runs as adb's shell user, so it names the
 * shell package. How to build one without an app comes from another project:
 * see THIRD-PARTY-NOTICES.txt.
 */
final class ShellContext extends ContextWrapper {
    static final String PACKAGE = "com.android.shell";
    static final int UID = 2000;

    static ShellContext create() throws Exception {
        Class<?> cls = Class.forName("android.app.ActivityThread");
        Constructor<?> constructor = cls.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object thread = constructor.newInstance();
        Field current = cls.getDeclaredField("sCurrentActivityThread");
        current.setAccessible(true);
        current.set(null, thread);
        Field system = cls.getDeclaredField("mSystemThread");
        system.setAccessible(true);
        system.setBoolean(thread, true);
        // Reading another app's name and icons asks for the configuration it is read in.
        Class<?> controller = Class.forName("android.app.ConfigurationController");
        Constructor<?> make = controller.getDeclaredConstructor(Class.forName("android.app.ActivityThreadInternal"));
        make.setAccessible(true);
        Field configuration = cls.getDeclaredField("mConfigurationController");
        configuration.setAccessible(true);
        configuration.set(thread, make.newInstance(thread));
        try {
            // Since Android 16 the window manager's client looks for memory that the system hands to
            // real apps. An empty piece of its own does.
            Class<?> shared = Class.forName("com.android.internal.os.ApplicationSharedMemory");
            shared.getMethod("setInstance", shared).invoke(null, shared.getMethod("create").invoke(null));
        } catch (ReflectiveOperationException | LinkageError older) {
            // Not there, so nothing looks for it.
        }
        return new ShellContext((Context) cls.getDeclaredMethod("getSystemContext").invoke(thread));
    }

    private ShellContext(Context base) { super(base); }

    @Override public String getPackageName() { return PACKAGE; }
    @Override public String getOpPackageName() { return PACKAGE; }
    @Override public Context getApplicationContext() { return this; }
    @Override public Context createPackageContext(String packageName, int flags) { return this; }
    @Override public AttributionSource getAttributionSource() {
        return new AttributionSource.Builder(UID).setPackageName(PACKAGE).build();
    }

    @Override public Object getSystemService(String name) {
        Object service = super.getSystemService(name);
        if (service != null && (CLIPBOARD_SERVICE.equals(name) || ACTIVITY_SERVICE.equals(name))) {
            // These two keep the context they were made with and ask it for the package name.
            try {
                Field field = service.getClass().getDeclaredField("mContext");
                field.setAccessible(true);
                field.set(service, this);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        return service;
    }
}
