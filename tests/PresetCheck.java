import android.content.SharedPreferences;
import btm.m.hyperbackport.*;
import org.json.JSONObject;
import java.lang.reflect.Proxy;
import java.util.*;

class PresetCheck {
    static final SoftGlassPresetCodec codec = SoftGlassPresetCodec.INSTANCE;
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    static void rejects(Runnable op) {
        try { op.run(); } catch (Exception expected) { return; }
        throw new AssertionError("Unexpectedly accepted input");
    }

    static SharedPreferences prefs() {
        var map = new HashMap<String,String>();
        var loader = PresetCheck.class.getClassLoader();
        var editor = Proxy.newProxyInstance(loader, new Class[]{SharedPreferences.Editor.class},
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "putString" -> { map.put((String) args[0], (String) args[1]); return proxy; }
                    case "apply" -> { return null; }
                    default -> throw new AssertionError(method);
                }
            });
        return (SharedPreferences) Proxy.newProxyInstance(loader, new Class[]{SharedPreferences.class},
            (proxy, method, args) -> switch (method.getName()) {
                case "getString" -> map.getOrDefault(args[0], (String) args[1]);
                case "edit" -> editor;
                default -> throw new AssertionError(method);
            });
    }

    public static void main(String[] args) {
        var builtIns = SoftGlassPresetsKt.builtInSoftGlassPresets();
        var names = List.of("澄光", "薄纱", "浮影", "朦光", "凝雾", "云隐");
        var blur = List.of(13, 22, 44, 55, 115, 117);
        check(builtIns.size() == names.size());
        var store = prefs();
        var library = GlassPresetLibrary.Companion.read(store);
        var qr = PresetQrPayload.INSTANCE;
        for (int i = 0; i < names.size(); i++) {
            var original = builtIns.get(i);
            check(original.getBuiltIn() && original.getName().equals(names.get(i)));
            check(original.getSettings().getRefractionBlur() == blur.get(i));
            String json = codec.encode(original);
            var obj = new JSONObject(json);
            check(obj.getString("type").equals("HyperChangerSoftGlassPreset") && obj.getInt("version") == 5);
            check(obj.getJSONObject("glass").length() == 15);
            int n = 768;
            var matrix = qr.encode(json, n);
            int[] pixels = new int[n*n];
            for (int p = 0; p < pixels.length; p++) pixels[p] = matrix.get(p%n, p/n) ? 0xff000000 : 0xffffffff;
            String decoded = qr.decode(n, n, pixels);
            check(decoded.equals(json));
            var copy = codec.decode(decoded);
            check(copy.getName().equals(original.getName()) && !copy.getBuiltIn());
            check(copy.getSettings().equals(original.getSettings()));
            var old = new SoftGlassSettings(true, 72, 99, 98, 97, Map.of()).normalized();
            var applied = copy.applyTo(old);
            check(applied.getEnabled() && applied.getBackgroundBlur() == 99 && applied.getBackgroundScale() == 98);
            check(GlassPresetLibraryKt.matchesSidebar(applied, original.getSettings()));
            check(GlassPresetLibraryKt.withSidebarValues(copy.getSettings(), applied).equals(original.getSettings()));
            var added = library.save(copy);
            var next = added.copy(added.getUsers(), copy.getId());
            next.write(store, library);
            library = GlassPresetLibrary.Companion.read(store);
            check(library.equals(next));
        }
        var saved = library.getUsers().get(5);
        var draft = new SoftGlassSettings(true, 95, 100, 100, 100, Map.of()).normalized();
        var snapshot = library.snapshot(draft, saved);
        check(snapshot.getRefractionBlur() == 95 && snapshot.getBackgroundBlur() == saved.getSettings().getBackgroundBlur());
        check(library.snapshot(draft, builtIns.get(0)).equals(builtIns.get(0).getSettings()));
        var renamed = saved.copy("自定义 ☁", saved.getSettings(), saved.getId(), false);
        var edited = library.save(renamed);
        edited.write(store, library);
        check(GlassPresetLibrary.Companion.read(store).equals(edited) && edited.getUsers().size() == 6);
        var deleted = edited.delete(renamed.getId());
        deleted.write(store, edited);
        check(GlassPresetLibrary.Companion.read(store).equals(deleted) && deleted.getAppliedId() == null);
        rejects(() -> deleted.save(builtIns.get(0)));
        String sample = codec.encode(builtIns.get(1));
        for (int v = 1; v <= 4; v++) {
            var root = new JSONObject(sample).put("version",v);
            var g = root.getJSONObject("glass").put("reflection", -30);
            if (v < 4) {
                root.put("scope", "all");
                root.getJSONObject("background").put("darkening",100);
            }
            if (v < 3) g.remove("edge_feather");
            if (v < 2) g.remove("refraction_blur");
            var decoded = codec.decode(root.toString()).getSettings();
            check(decoded.getRefractionBlur() == (v == 1 ? 29 : 22));
            check(decoded.getAdjustments().get("edge_feather") == (v == 4 ? 60 : 30));
        }
        rejects(() -> codec.decode("x".repeat(16385)));
        rejects(() -> codec.decode(new JSONObject(sample).put("version",6).toString()));
        rejects(() -> codec.decode(new JSONObject(sample).put("type","wrong").toString()));
        rejects(() -> codec.decode(new JSONObject(sample).put("name","  ").toString()));
        var invalid = new JSONObject(sample);
        invalid.getJSONObject("glass").put("refraction_blur", 201);
        rejects(() -> codec.decode(invalid.toString()));
        System.out.println("PASS: 6 built-ins, JSON and QR round trips, v1-v5, sidebar-only apply, library persistence, rename, delete and rejected inputs");
    }
}
