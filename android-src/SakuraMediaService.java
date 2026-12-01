package com.sakura.music;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Foreground service that keeps the process alive while music plays and shows
 * the system media player (lock screen, notification shade, headset buttons).
 * The actual audio is played by the WebView; this service only mirrors its state.
 */
public class SakuraMediaService extends Service {
  static final String CHANNEL = "sakura_playback";
  static final int NOTIF_ID = 7731;
  static final String A_PREV = "com.sakura.music.PREV";
  static final String A_TOGGLE = "com.sakura.music.TOGGLE";
  static final String A_NEXT = "com.sakura.music.NEXT";
  static final String A_STOP = "com.sakura.music.STOP";

  interface Listener {
    void onAction(String action);
  }

  static volatile Listener listener;
  static volatile SakuraMediaService instance;
  static volatile String title = "";
  static volatile String artist = "";
  static volatile String artUrl = "";
  static volatile boolean playing;
  static volatile long posMs;
  static volatile long durMs;

  private MediaSession session;
  private Bitmap art;
  private String loadedArtUrl = "";
  private final Handler main = new Handler(Looper.getMainLooper());

  @Override
  @SuppressWarnings("deprecation")
  public void onCreate() {
    super.onCreate();
    instance = this;
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationChannel c = new NotificationChannel(CHANNEL, "Воспроизведение", NotificationManager.IMPORTANCE_LOW);
      c.setShowBadge(false);
      c.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
      ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).createNotificationChannel(c);
    }
    session = new MediaSession(this, "SakuraMusic");
    session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
    session.setCallback(new MediaSession.Callback() {
      @Override public void onPlay() { fire("play"); }
      @Override public void onPause() { fire("pause"); }
      @Override public void onStop() { fire("pause"); }
      @Override public void onSkipToNext() { fire("next"); }
      @Override public void onSkipToPrevious() { fire("prev"); }
      @Override public void onSeekTo(long pos) { fire("seek:" + (pos / 1000.0)); }
    });
    session.setActive(true);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    String a = intent == null ? null : intent.getAction();
    if (A_STOP.equals(a)) {
      shutdown();
      return START_NOT_STICKY;
    }
    if (A_PREV.equals(a)) fire("prev");
    else if (A_NEXT.equals(a)) fire("next");
    else if (A_TOGGLE.equals(a)) fire(playing ? "pause" : "play");
    // started by the plugin (no action): must enter the foreground right away
    refresh(a == null);
    return START_NOT_STICKY;
  }

  void refresh(boolean forceForeground) {
    if (session == null) return;
    if (!artUrl.equals(loadedArtUrl)) {
      loadedArtUrl = artUrl;
      art = null;
      loadArt(artUrl);
    }
    MediaMetadata.Builder mb = new MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
        .putLong(MediaMetadata.METADATA_KEY_DURATION, durMs);
    if (art != null) mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art);
    session.setMetadata(mb.build());

    long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO;
    session.setPlaybackState(new PlaybackState.Builder()
        .setActions(actions)
        .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
            posMs, playing ? 1f : 0f, SystemClock.elapsedRealtime())
        .build());

    Notification n = buildNotification();
    if (playing || forceForeground) {
      if (Build.VERSION.SDK_INT >= 29) {
        startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
      } else {
        startForeground(NOTIF_ID, n);
      }
    } else {
      // paused: leave the foreground but keep the notification so it can be swiped away
      stopForeground(false);
      ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).notify(NOTIF_ID, n);
    }
  }

  @SuppressWarnings("deprecation")
  private Notification buildNotification() {
    Notification.Builder b = Build.VERSION.SDK_INT >= 26
        ? new Notification.Builder(this, CHANNEL)
        : new Notification.Builder(this);
    Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
    if (open != null) {
      b.setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | immutable()));
    }
    b.setSmallIcon(android.R.drawable.ic_media_play)
        .setContentTitle(title)
        .setContentText(artist)
        .setDeleteIntent(action(A_STOP))
        .setOngoing(playing)
        .setShowWhen(false)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "Назад", action(A_PREV)).build())
        .addAction(new Notification.Action.Builder(
            playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
            playing ? "Пауза" : "Играть", action(A_TOGGLE)).build())
        .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "Дальше", action(A_NEXT)).build())
        .setStyle(new Notification.MediaStyle()
            .setMediaSession(session.getSessionToken())
            .setShowActionsInCompactView(0, 1, 2));
    if (art != null) b.setLargeIcon(art);
    return b.build();
  }

  private PendingIntent action(String a) {
    Intent i = new Intent(this, SakuraMediaService.class).setAction(a);
    return PendingIntent.getService(this, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | immutable());
  }

  private static int immutable() {
    return Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
  }

  private void loadArt(final String url) {
    if (url == null || !url.startsWith("http")) return;
    new Thread(new Runnable() {
      @Override public void run() {
        Bitmap bm = null;
        try {
          HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
          c.setConnectTimeout(6000);
          c.setReadTimeout(8000);
          InputStream in = c.getInputStream();
          bm = BitmapFactory.decodeStream(in);
          in.close();
        } catch (Exception e) {
          bm = null;
        }
        if (bm != null && Math.max(bm.getWidth(), bm.getHeight()) > 512) {
          float k = 512f / Math.max(bm.getWidth(), bm.getHeight());
          bm = Bitmap.createScaledBitmap(bm, Math.round(bm.getWidth() * k), Math.round(bm.getHeight() * k), true);
        }
        final Bitmap fin = bm;
        main.post(new Runnable() {
          @Override public void run() {
            if (fin != null && url.equals(artUrl) && session != null) {
              art = fin;
              refresh(false);
            }
          }
        });
      }
    }).start();
  }

  private void fire(String action) {
    Listener l = listener;
    if (l != null) l.onAction(action);
  }

  void shutdown() {
    instance = null;
    try {
      if (session != null) {
        session.setActive(false);
        session.release();
      }
    } catch (Exception e) {
      // ignore
    }
    session = null;
    stopForeground(true);
    stopSelf();
  }

  @Override
  public void onDestroy() {
    if (instance == this) instance = null;
    if (session != null) {
      try {
        session.release();
      } catch (Exception e) {
        // ignore
      }
      session = null;
    }
    super.onDestroy();
  }

  @Override
  public IBinder onBind(Intent intent) {
    return null;
  }
}
