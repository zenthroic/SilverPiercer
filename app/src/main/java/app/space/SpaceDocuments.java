package app.space;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

import top.niunaijun.blackbox.core.env.BEnvironment;

/** Exposes the virtual space to file managers through the system storage picker. */
public class SpaceDocuments extends DocumentsProvider {
    private static final String TOP = "space";
    private static final String DATA = "data_user_0";
    private static final String SDCARD = "sdcard";

    private static final String[] ROOT_COLUMNS = {Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_ICON};
    private static final String[] COLUMNS = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_FLAGS};

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : ROOT_COLUMNS);
        cursor.newRow()
                .add(Root.COLUMN_ROOT_ID, TOP)
                .add(Root.COLUMN_DOCUMENT_ID, TOP)
                .add(Root.COLUMN_TITLE, "Space")
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE | Root.FLAG_SUPPORTS_IS_CHILD
                        | Root.FLAG_LOCAL_ONLY)
                .add(Root.COLUMN_ICON, R.drawable.icon);
        return cursor;
    }

    private boolean blocked() {
        return getContext() == null || !Guard.componentPresent(getContext());
    }

    private File base(String name) throws FileNotFoundException {
        if (blocked()) throw new FileNotFoundException(name);
        File dir;
        if (DATA.equals(name)) dir = BEnvironment.getUserDir(0);
        else if (SDCARD.equals(name)) dir = BEnvironment.getExternalUserDir(0);
        else throw new FileNotFoundException(name);
        dir.mkdirs();
        return dir;
    }

    private File file(String id) throws FileNotFoundException {
        String[] parts = id.split("/", 2);
        File result = base(parts[0]);
        if (parts.length == 2) {
            for (String segment : parts[1].split("/")) {
                if (segment.equals("..")) throw new FileNotFoundException(id);
            }
            result = new File(result, parts[1]);
        }
        return result;
    }

    private static boolean isLink(File file) {
        try {
            return OsConstants.S_ISLNK(Os.lstat(file.getPath()).st_mode);
        } catch (ErrnoException e) {
            return false;
        }
    }

    private void addRow(MatrixCursor cursor, String id) throws FileNotFoundException {
        String name;
        boolean dir = true;
        long size = 0;
        long modified = 0;
        int flags = 0;
        if (TOP.equals(id)) {
            name = "Space";
        } else {
            File f = file(id);
            if (!f.exists()) throw new FileNotFoundException(id);
            boolean isBase = id.indexOf('/') < 0;
            name = isBase ? id : f.getName();
            dir = f.isDirectory();
            size = f.length();
            modified = f.lastModified();
            if (dir) flags |= Document.FLAG_DIR_SUPPORTS_CREATE;
            else flags |= Document.FLAG_SUPPORTS_WRITE;
            if (!isBase) flags |= Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME;
        }
        cursor.newRow()
                .add(Document.COLUMN_DOCUMENT_ID, id)
                .add(Document.COLUMN_DISPLAY_NAME, name)
                .add(Document.COLUMN_MIME_TYPE, dir ? Document.MIME_TYPE_DIR : mime(name))
                .add(Document.COLUMN_SIZE, size)
                .add(Document.COLUMN_LAST_MODIFIED, modified)
                .add(Document.COLUMN_FLAGS, flags);
    }

    private static String mime(String name) {
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase(java.util.Locale.ROOT);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return type != null ? type : "application/octet-stream";
    }

    @Override
    public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : COLUMNS);
        addRow(cursor, id);
        return cursor;
    }

    @Override
    public Cursor queryChildDocuments(String parent, String[] projection, String sort)
            throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : COLUMNS);
        if (blocked()) {
            return cursor; // component missing: look empty
        } else if (TOP.equals(parent)) {
            addRow(cursor, DATA);
            addRow(cursor, SDCARD);
        } else {
            String[] names = file(parent).list();
            if (names != null) {
                for (String name : names) {
                    String id = parent + "/" + name;
                    if (file(id).exists()) addRow(cursor, id);
                }
            }
        }
        return cursor;
    }

    @Override
    public boolean isChildDocument(String parent, String child) {
        return TOP.equals(parent) || child.equals(parent) || child.startsWith(parent + "/");
    }

    @Override
    public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String createDocument(String parent, String mime, String name) throws FileNotFoundException {
        if (name.contains("/") || name.equals("..") || name.equals(".")) throw new FileNotFoundException(name);
        File dir = file(parent);
        File target = new File(dir, name);
        for (int i = 1; target.exists(); i++) target = new File(dir, "(" + i + ") " + name);
        try {
            boolean ok = Document.MIME_TYPE_DIR.equals(mime) ? target.mkdir() : target.createNewFile();
            if (!ok) throw new FileNotFoundException("Cannot create " + name);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        return parent + "/" + target.getName();
    }

    @Override
    public String renameDocument(String id, String name) throws FileNotFoundException {
        int slash = id.lastIndexOf('/');
        if (slash < 0 || name.contains("/") || name.equals("..") || name.equals(".")) {
            throw new FileNotFoundException(name);
        }
        File source = file(id);
        File target = new File(source.getParentFile(), name);
        if (target.exists() || !source.renameTo(target)) throw new FileNotFoundException("Cannot rename");
        return id.substring(0, slash + 1) + name;
    }

    @Override
    public void deleteDocument(String id) throws FileNotFoundException {
        if (id.indexOf('/') < 0 || !delete(file(id))) throw new FileNotFoundException("Cannot delete " + id);
    }

    /** Links are removed themselves and never followed. */
    private static boolean delete(File file) {
        if (!isLink(file)) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) delete(child);
        }
        return file.delete();
    }
}
