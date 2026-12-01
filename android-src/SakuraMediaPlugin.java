package com.sakura.music;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import org.json.JSONObject;

/** Bridge between the web player (index.html) and the native media notification. */
@CapacitorPlugin(name = "SakuraMedia")
public class SakuraMediaPlugin extends Plugin {
  private static boolean asked = false;
  private final Handler main = new Handler(Looper.getMainLooper());

  @Override
  public void load() {
    SakuraMediaService.listener = new SakuraMediaService.Listener() {
      @Override
      public void onAction(final String action) {
        final String js = "window.__skMedia&&window.__skMedia(" + JSONObject.quote(action) + ")";
        getBridge().getWebView().post(new Runnable() {
          @Override public void run() {
            getBridge().getWebView().evaluateJavascript(js, null);
          }
        });
      }
    };
  }

  @PluginMethod
  public void update(PluginCall call) {
    JSObject d = call.getData();
    SakuraMediaService.title = d.optString("title", "");
    SakuraMediaService.artist = d.optString("artist", "");
    SakuraMediaService.artUrl = d.optString("art", "");
    SakuraMediaService.playing = d.optBoolean("playing", false);
    SakuraMediaService.posMs = d.optLong("posMs", 0);
    SakuraMediaService.durMs = d.optLong("durMs", 0);
    askNotifications();
    main.post(new Runnable() {
      @Override public void run() {
        SakuraMediaService s = SakuraMediaService.instance;
        if (s != null) {
          s.refresh(false);
          return;
        }
        if (!SakuraMediaService.playing) return;
        try {
          Context c = getContext();
          Intent i = new Intent(c, SakuraMediaService.class);
          if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
          else c.startService(i);
        } catch (Exception e) {
          // not allowed to start right now; the next update will try again
        }
      }
    });
    call.resolve();
  }

  @PluginMethod
  public void hide(PluginCall call) {
    main.post(new Runnable() {
      @Override public void run() {
        SakuraMediaService s = SakuraMediaService.instance;
        if (s != null) s.shutdown();
      }
    });
    call.resolve();
  }

  /** Android 13+ needs the user's permission to show the notification. Asked once per launch. */
  private void askNotifications() {
    if (asked || Build.VERSION.SDK_INT < 33 || getActivity() == null) return;
    asked = true;
    getActivity().runOnUiThread(new Runnable() {
      @Override public void run() {
        try {
          if (getContext().checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            getActivity().requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 7731);
          }
        } catch (Exception e) {
          // ignore
        }
      }
    });
  }
}
