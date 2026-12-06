package top.niunaijun.blackbox.utils;

import java.io.File;
import java.util.Arrays;
import java.util.List;

import top.niunaijun.blackbox.core.env.BEnvironment;

/** Keeps the split APKs of a virtual app next to its base.apk. */
public class SplitInstaller {

    private static File dir(String packageName) {
        return new File(BEnvironment.getAppDir(packageName), "splits");
    }

    public static void add(String packageName, List<File> splits) throws Exception {
        File dir = dir(packageName);
        FileUtils.mkdirs(dir);
        for (File split : splits) {
            File target = new File(dir, split.getName());
            FileUtils.copyFile(split, target);
            target.setReadOnly();
            NativeUtils.copyNativeLib(target, BEnvironment.getAppLibDir(packageName));
        }
    }

    public static File[] list(String packageName) {
        File[] files = dir(packageName).listFiles((d, name) -> name.endsWith(".apk"));
        if (files == null) return new File[0];
        Arrays.sort(files);
        return files;
    }
}
