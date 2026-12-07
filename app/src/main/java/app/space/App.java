package app.space;

import android.app.Application;
import android.content.Context;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.ClientConfiguration;

public class App extends Application {
    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        top.niunaijun.blackbox.fake.delegate.AppInstrumentation.sLifecycleHook = new AppLock();
        BlackBoxCore core = BlackBoxCore.get();
        core.closeCodeInit();
        core.onBeforeMainApplicationAttach(this, base);
        core.doAttachBaseContext(base, new ClientConfiguration() {
            @Override public String getHostPackageName() { return base.getPackageName(); }
            @Override public boolean isEnableDaemonService() { return false; }
        });
        core.onAfterMainApplicationAttach(this, base);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        BlackBoxCore.get().doCreate();
    }
}
