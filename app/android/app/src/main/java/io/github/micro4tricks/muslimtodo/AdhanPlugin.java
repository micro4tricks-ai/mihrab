package io.github.micro4tricks.muslimtodo;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * The page's link to the native adhan player (js/native.js):
 * schedule({ items: JSON, plan: JSON }) books the prayer alerts and keeps what is needed to book them
 * again with the app closed (AdhanPlan.java); stop() silences the adhan, test({ sound }) plays it now,
 * playing() answers { playing }; location() answers { fine, coarse, background } (may the location be
 * read, and also with the app closed); askBackground() asks Android for the location with the app closed.
 * The "adhan" event ({ playing }) lets the page pause its radio while the adhan plays.
 */
@CapacitorPlugin(name = "Adhan")
public class AdhanPlugin extends Plugin {

    @Override
    public void load() {
        AdhanService.listener = (playing) -> {
            JSObject d = new JSObject();
            d.put("playing", playing);
            notifyListeners("adhan", d);
        };
    }

    @PluginMethod
    public void schedule(PluginCall call) {
        Context ctx = getContext();
        AdhanAlarms.save(ctx, call.getString("items", "[]"));
        AdhanAlarms.bookAll(ctx);
        AdhanPlan.save(ctx, call.getString("plan", ""));
        call.resolve();
    }

    @PluginMethod
    public void location(PluginCall call) {
        Context ctx = getContext();
        JSObject d = new JSObject();
        d.put("fine", AdhanPlan.granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION));
        d.put("coarse", AdhanPlan.granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION));
        d.put("background", AdhanPlan.backgroundLocation(ctx));
        org.json.JSONObject place = AdhanPlan.place(ctx);
        if (place != null && place.has("at")) {
            try { d.put("place", JSObject.fromJSONObject(place)); } catch (Exception ignored) { }
        }
        call.resolve(d);
    }

    @PluginMethod
    public void askBackground(PluginCall call) {
        // Android 11 and later answer this with the app's location page, where «Allow all the time»
        // is chosen; the page asks location() again when it comes back.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && getActivity() != null) {
            ActivityCompat.requestPermissions(getActivity(), new String[] { Manifest.permission.ACCESS_BACKGROUND_LOCATION }, 7301);
        }
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getContext().stopService(new Intent(getContext(), AdhanService.class));
        call.resolve();
    }

    @PluginMethod
    public void playing(PluginCall call) {
        JSObject d = new JSObject();
        d.put("playing", AdhanService.playing);
        call.resolve(d);
    }

    @PluginMethod
    public void test(PluginCall call) {
        Context ctx = getContext();
        Intent s = new Intent(ctx, AdhanService.class)
            .putExtra("sound", call.getString("sound", "adhan_madinah"))
            .putExtra("title", call.getString("title", ""))
            .putExtra("body", call.getString("body", ""))
            .putExtra("stop", call.getString("stop", "Stop"))
            .putExtra("silentOk", true);
        ContextCompat.startForegroundService(ctx, s);
        call.resolve();
    }
}
