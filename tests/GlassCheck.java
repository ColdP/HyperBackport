import btm.m.hyperbackport.*;
import static btm.m.hyperbackport.SoftGlassParametersKt.*;
import java.util.*;

/** Host JVM smoke test against the actual compiled Kotlin implementation. */
class GlassCheck {
    static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
    public static void main(String[] args) {
        var defs = getSoftGlassParameters();
        var defaults = new SoftGlassSettings().resetParameters();
        check(defs.size() == 14 && defaults.getAdjustments().size() == 14);
        check(defaults.getRefractionBlur() == 100 && defaults.getAdjustments().get("darker") == -100);
        check(softGlassBlur(80, 0) == 0 && softGlassBlur(80, 200) == 160 && softGlassBlur(0, 200) == 0);
        check(softGlassBlur(80, 100) == 80 && softGlassBlur(80, 350) == 160);
        float[] src = new float[42];
        Arrays.fill(src, .4f);
        src[32] = 2f;
        float[] original = src.clone();
        var seen = new HashSet<Integer>();
        for (var d : defs) {
            check(seen.add(d.getSlot()));
            for (int adjustment : new int[]{-1000, -20, 0, 30, 1000}) {
                var cfg = new SoftGlassSettings(true, 100, 100, 100, 100, Map.of(d.getKey(), adjustment)).normalized();
                int v = Math.clamp(adjustment, d.getAdjustmentRange().getFirst(), d.getAdjustmentRange().getLast());
                check(cfg.getAdjustments().get(d.getKey()) == v);
                float[] result = tuneSoftGlass(src, cfg, false, 0);
                check(result != src && Arrays.equals(src, original));
                for (int i = 0; i < result.length; i++) {
                    if (i != d.getSlot()) check(result[i] == src[i]);
                    else {
                        float delta = d.getKey().equals("edge_feather") ? -v : v;
                        float expected = Math.clamp(src[i] * (1f + delta / 100f), d.getBounds().getStart(), d.getBounds().getEndInclusive());
                        check(Math.abs(expected - result[i]) < .0001f);
                    }
                }
            }
        }
        check(tuneSoftGlass(src, defaults, false, 0) == src);
        check(!hasSoftGlassRecipe(new float[42]) && !hasSoftGlassRecipe(new float[41]));
        src[4] = Float.NaN;
        check(!hasSoftGlassRecipe(src));
        System.out.println("PASS: 14 independent slots, 70 adjustment cases, blur, defaults, disabled and invalid inputs");
    }
}
