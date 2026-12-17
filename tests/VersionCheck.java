import btm.m.hyperbackport.*;
import kotlin.Unit;
import java.util.ArrayList;
import java.util.List;

class VersionCheck {
    static void check(boolean valid) {
        if (!valid) throw new AssertionError();
    }

    public static void main(String[] args) {
        var recorder = RequiredVersion.RECORDER;
        var sidebar = RequiredVersion.SIDEBAR;
        check(recorder.getVersion().equals(new AppVersion("4.16.3.9.1", 41603091L)));
        check(sidebar.getVersion().equals(new AppVersion("14.2.1-261211.0.1", 40001421L)));
        check(recorder.getScope().getPackageName().equals("com.miui.screenrecorder"));
        check(sidebar.getScope().getPackageName().equals("com.miui.securitycenter"));

        var defaults = new BackportSettings();
        var params = defaults.getGlass().getAdjustments();
        var glass = new SoftGlassSettings(true, 147, 100, 100, 100, params);
        var both = new BackportSettings(true, false, true, true, SidebarGlassSource.HYPERLIGHT, glass, false);
        var issues = new ArrayList<VersionIssue>();
        for (var target : RequiredVersion.values()) {
            var required = target.getVersion();
            for (var actual : new AppVersion[]{required, null,
                    new AppVersion(required.getName(), required.getCode() + 1),
                    new AppVersion(required.getName() + ".1", required.getCode())}) {
                for (var previous : new BackportSettings[]{null, defaults}) {
                    issues.clear();
                    var value = RequiredVersionsKt.checkVersions(both, previous,
                        key -> key == target ? actual : key.getVersion(),
                        issue -> { issues.add(issue); return Unit.INSTANCE; });
                    boolean ok = required.equals(actual);
                    check(issues.equals(ok ? List.of() : List.of(new VersionIssue(target, actual))));
                    check(value.getRecorder() == (target != recorder || ok));
                    check(value.getGlass().getEnabled() == (target != sidebar || ok));
                    check(SfgClientKt.getUsesSfg(value) == value.getGlass().getEnabled());
                    check(value.getVolume() && !value.getHideEntry() && value.getStacked());
                    check(value.getGlass().getRefractionBlur() == 147 && value.getGlassSource() == SidebarGlassSource.HYPERLIGHT);
                    check(value.getGlass().getAdjustments().equals(params));
                }
            }
        }
        for (var next : List.of(both, defaults)) {
            check(RequiredVersionsKt.checkVersions(next, both, k -> { throw new AssertionError(); },
                issue -> { throw new AssertionError(); }) == next);
        }
        System.out.println("PASS: 16 version cases, target isolation, retained parameters, SFG gate and no lookup on disable/unchanged");
    }
}
