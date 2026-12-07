package app.space;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Custom app names and icons, shown inside SilverPiercer only. */
final class Look {
    private Look() {}

    static String label(Context c, ApplicationInfo info) {
        String name = Store.nameOverride(info.packageName);
        return name != null && !name.isEmpty() ? name : info.loadLabel(c.getPackageManager()).toString();
    }

    static Drawable icon(Context c, ApplicationInfo info) {
        File f = Store.iconFile(info.packageName);
        if (f.exists()) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) return new BitmapDrawable(c.getResources(), b);
        }
        return info.loadIcon(c.getPackageManager());
    }

    /** Decodes, scales and stores the icon. Returns false (and changes nothing) if it is broken. */
    static boolean saveIcon(String pkg, InputStream in) {
        try {
            Bitmap b = BitmapFactory.decodeStream(in);
            if (b == null || b.getWidth() < 8 || b.getHeight() < 8) return false;
            Bitmap scaled = Bitmap.createScaledBitmap(b, 192, 192, true);
            Store.ensureIconDir();
            File tmp = new File(Store.iconFile(pkg).getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) return false;
            }
            return tmp.renameTo(Store.iconFile(pkg));
        } catch (Throwable e) {
            return false;
        }
    }

    static boolean saveIconFromUrl(String pkg, String url) {
        try {
            if (!url.startsWith("http://") && !url.startsWith("https://")) return false;
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(10000);
            con.setReadTimeout(15000);
            if (con.getResponseCode() != 200) return false;
            try (InputStream in = con.getInputStream()) {
                return saveIcon(pkg, in);
            }
        } catch (Throwable e) {
            return false;
        }
    }

    static void reset(String pkg) {
        Store.setNameOverride(pkg, null);
        Store.iconFile(pkg).delete();
    }
}
