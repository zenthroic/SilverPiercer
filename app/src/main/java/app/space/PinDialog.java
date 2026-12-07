package app.space;

import android.app.Dialog;
import android.content.Context;
import android.view.Window;

/** Full-screen dialog around PinView. The callback decides to dismiss, clear or retitle. */
final class PinDialog {
    interface Callback { void onPin(String pin, PinDialog dialog); }

    private final Dialog dialog;
    private final PinView view;

    private PinDialog(Context c, String title, Callback cb) {
        dialog = new Dialog(c, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        view = new PinView(c, title, pin -> cb.onPin(pin, this));
        dialog.setContentView(view);
        dialog.setCancelable(true);
    }

    static PinDialog show(Context c, String title, Callback cb) {
        PinDialog d = new PinDialog(c, title, cb);
        d.dialog.show();
        return d;
    }

    void setTitle(String t) { view.setTitle(t); }
    void dismiss() { dialog.dismiss(); }

    interface Done { void done(String pin); }

    /** Ask twice and return the new PIN to done. */
    static void create(Context c, String title, Done done) {
        final String[] first = {null};
        show(c, title, (pin, d) -> {
            if (first[0] == null) {
                first[0] = pin;
                d.setTitle("Confirm PIN");
            } else if (first[0].equals(pin)) {
                d.dismiss();
                done.done(pin);
            } else {
                first[0] = null;
                d.setTitle("Did not match. " + title);
            }
        });
    }
}
