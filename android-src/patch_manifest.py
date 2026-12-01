"""Adds the permissions and the foreground service the media notification needs."""
p = "android/app/src/main/AndroidManifest.xml"
s = open(p, encoding="utf-8").read()
if "SakuraMediaService" not in s:
    perms = (
        '    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />\n'
        '    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" />\n'
        '    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />\n'
        '    <uses-permission android:name="android.permission.WAKE_LOCK" />\n'
    )
    service = (
        '        <service android:name=".SakuraMediaService" android:exported="false"'
        ' android:foregroundServiceType="mediaPlayback" />\n'
    )
    assert "<application" in s and "</application>" in s
    s = s.replace("<application", perms + "    <application", 1)
    s = s.replace("</application>", service + "    </application>", 1)
    open(p, "w", encoding="utf-8").write(s)
print(s)
