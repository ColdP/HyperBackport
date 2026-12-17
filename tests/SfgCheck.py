"""Run the debug client's real asynchronous calls against a local provider double."""
from pathlib import Path
import os
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
work = root / "app/build/sfg-check"
classes = root / "app/build/intermediates"
cp = os.pathsep.join(map(str, [
    work,
    classes / "javac/debug/compileDebugJavaWithJavac/classes",
    classes / "built_in_kotlinc/debug/compileDebugKotlin/classes",
    *sys.argv[1:],
]))

# Only replace Android methods required to simulate an in-process ContentResolver.
sources = {
    "android.net.Uri": """
        public record Uri(String value) {
            public static Uri parse(String text) { return new Uri(text); }
        }""",
    "android.os.Looper": "public class Looper { public static Looper getMainLooper() { return new Looper(); } }",
    "android.os.Handler": """
        public class Handler {
            public Handler(Looper loop) {}
            public boolean post(Runnable action) { action.run(); return true; }
        }""",
    "android.os.Bundle": """
        public class Bundle extends java.util.HashMap<String,String> {
            public static final Bundle EMPTY = new Bundle();
            public void putString(String key, String text) { put(key, text); }
            public String getString(String k, String v) { return getOrDefault(k,v); }
            public int getInt(String k, int v) { return v; }
            public long getLong(String k, long v) { return v; }
            public float getFloat(String k, float v) { return v; }
            public boolean getBoolean(String k, boolean v) { return v; }
            public float[] getFloatArray(String k) { return null; }
            public Bundle getBundle(String k) { return null; }
        }""",
    "android.database.ContentObserver": """
        public class ContentObserver {
            public ContentObserver(android.os.Handler h) {}
            public void onChange(boolean self) {}
        }""",
    "android.app.Application": """
        public class Application {
            public static String process;
            public static String getProcessName() { return process; }
        }""",
    "android.content.Context": """
        public class Context {
            private final ContentResolver resolver = new ContentResolver();
            public Context getApplicationContext() { return this; }
            public ContentResolver getContentResolver() { return resolver; }
        }""",
    "android.content.ContentResolver": """
        import android.database.ContentObserver;
        import android.net.Uri;
        import android.os.Bundle;
        public class ContentResolver {
            public java.util.concurrent.BlockingQueue<String> calls = new java.util.concurrent.LinkedBlockingQueue<>();
            public ContentObserver observer;
            public void registerContentObserver(Uri uri, boolean children, ContentObserver o) { observer = o; }
            public void unregisterContentObserver(ContentObserver o) { observer = null; }
            public Bundle call(Uri uri, String method, String arg, Bundle extras) {
                if (!uri.value().equals("content://com.kiminonawa.HyperLight.provider.softglass")
                        || !extras.equals(java.util.Map.of("client_package","btm.m.hyperbackport",
                            "client_name","HyperBackport","client_version","4.0.100.1",
                            "client_process",android.app.Application.process))) throw new AssertionError(extras);
                calls.add(method);
                return new Bundle();
            }
            public void expect(String method) throws Exception {
                if (!method.equals(calls.poll(2, java.util.concurrent.TimeUnit.SECONDS))) throw new AssertionError(method);
            }
        }""",
    "tests.SfgCheck": """
        import btm.m.hyperbackport.SfgClientKt;
        import android.app.Application;
        import android.content.Context;
        public class SfgCheck {
            public static void main(String[] args) throws Exception {
                var context = new Context();
                var resolver = context.getContentResolver();
                Application.process = "btm.m.hyperbackport";
                var settings = SfgClientKt.sfgClient(context, null);
                settings.probeAsync();
                resolver.expect("get_revision");
                if (resolver.observer != null) throw new AssertionError();
                settings.stop();
                resolver.expect("unregister_client");
                Application.process = "com.miui.securitycenter:ui";
                var host = SfgClientKt.sfgClient(context, null);
                host.start();
                host.start();
                resolver.expect("get_snapshot");
                resolver.observer.onChange(false);
                resolver.expect("get_snapshot");
                host.stop();
                resolver.expect("unregister_client");
                if (resolver.observer != null || !host.getSnapshot().available) throw new AssertionError();
                System.out.println("PASS: SFG module identity, process names, revision, subscription, refresh and unregister");
            }
        }""",
}

files = []
for name, source in sources.items():
    path = work / (name.replace(".", "/") + ".java")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("package " + name.rsplit(".", 1)[0] + ";\n" + source, encoding="utf-8")
    files.append(path)
subprocess.run(["javac", "-cp", cp, "-d", work, *files], check=True)
subprocess.run(["java", "-cp", cp, "tests.SfgCheck"], check=True)
