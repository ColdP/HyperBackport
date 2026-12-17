import android.content.SharedPreferences;
import btm.m.hyperbackport.*;
import java.lang.reflect.Proxy;
import java.util.*;

class SettingsCheck {
    static SharedPreferences prefs(Map<String,Object> store) {
        var loader = SettingsCheck.class.getClassLoader();
        var editor = Proxy.newProxyInstance(loader, new Class[]{SharedPreferences.Editor.class},
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "putBoolean", "putInt" -> { store.put((String) args[0], args[1]); return proxy; }
                    case "commit" -> { return true; }
                    default -> throw new AssertionError(method);
                }
            });
        return (SharedPreferences) Proxy.newProxyInstance(loader, new Class[]{SharedPreferences.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "contains" -> store.containsKey(args[0]);
                case "getInt", "getBoolean" -> store.getOrDefault(args[0], args[1]);
                case "edit" -> editor;
                default -> throw new AssertionError(method);
            });
    }
    static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }
    public static void main(String[] args) throws Exception {
        var local = prefs(new HashMap<>());
        var values = new HashMap<String,Object>();
        var remote = prefs(values);
        var write = BackportSettingsKt.class.getDeclaredMethod("writeTo", BackportSettings.class, SharedPreferences.class);
        write.setAccessible(true);
        check(BackportSettingsKt.readSettings(local, remote).equals(new BackportSettings()));
        var sliders = new HashMap<String,Integer>();
        int i = 10;
        for (var d : SoftGlassParametersKt.getSoftGlassParameters()) sliders.put(d.getKey(), i++);
        var custom = new SoftGlassSettings(true, 137, 100, 100, 100, sliders);
        var enabled = new BackportSettings(true, false, true, true, SidebarGlassSource.CUSTOM, custom);
        write.invoke(null, enabled, remote);
        check(values.size() == 22);
        check(BackportSettingsKt.readSettings(local, remote).equals(enabled));
        check(BackportSettingsKt.isSystemStackedSignalSelected(remote));
        var api = new BackportSettings(true, false, true, true, SidebarGlassSource.HYPERLIGHT, custom);
        write.invoke(null, api, local);
        check(BackportSettingsKt.readSettings(local, remote).equals(api));
        write.invoke(null, api, remote);
        check(BackportSettingsKt.readSettings(remote, remote).equals(api));
        var system = new BackportSettings(true, false, true, true, SidebarGlassSource.SYSTEM, custom);
        write.invoke(null, system, remote);
        check(BackportSettingsKt.readSettings(remote, remote).equals(system));
        check(BackportSettingsKt.readSettings(prefs(new HashMap<>()), remote).equals(system));
        check(!SfgClientKt.getUsesSfg(system) && SfgClientKt.getUsesSfg(api));
        check(!((Boolean) values.get("sidebar_glass_v1_hyperlight")));
        var legacy = new HashMap<String,Object>();
        legacy.put("sidebar_glass_v1_hyperlight", false);
        check(BackportSettingsKt.readSettings(prefs(legacy), remote).equals(enabled));
        legacy.put("sidebar_glass_v1_hyperlight", true);
        check(BackportSettingsKt.readSettings(prefs(legacy), remote).equals(api));
        for (var next : List.of(enabled, system, api, enabled)) {
            write.invoke(null, next, local);
            var restored = BackportSettingsKt.readSettings(local, remote);
            check(restored.equals(next));
            write.invoke(null, restored, remote);
            check(BackportSettingsKt.readSettings(remote, remote).equals(next));
        }
        values.put("sidebar_glass_v1_refraction_blur", 500);
        check(BackportSettingsKt.readSettings(remote, remote).getGlass().getRefractionBlur() == 200);
        System.out.println("PASS: 22 keys, defaults, remote fallback, legacy local priority, Custom/API/System transitions, range checks");
    }
}
