package io.github.mqmqgo.flymemod.privacy;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public class AndroidStateTest {
    @org.junit.Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void journalRoundTripAndCorruptDataDoNotAuthorizeNewCommands() throws Exception {
        var dir = temporary.newFolder();
        Journal store = new Journal(dir);
        assertTrue(store.read().isEmpty());
        Rule list = Rule.ALL.stream().filter(r -> r.kind() == Rule.Kind.LIST).findFirst().orElseThrow();
        Rule toggle = Rule.ALL.get(0);
        var saved = Map.of(list, new Change(list, "com.example.one, com.example.two", ""),
                toggle, new Change(toggle, Rule.ABSENT, "0"), Rule.HOST, new Change(Rule.HOST, "off", "on"));
        store.write(saved);
        assertEquals(saved, new Journal(dir).read());
        store.write(Map.of());
        assertTrue(store.read().isEmpty());
        var path = dir.toPath().resolve("privacy-v1.properties");
        Files.writeString(path, "unknown=bad");
        assertThrows(IOException.class, store::read);
        Files.writeString(path, toggle.id() + "=0\\ninvalid");
        assertThrows(IOException.class, store::read);
    }

    private PackageInfo install(Rule rule, int flags) {
        var app = RuntimeEnvironment.getApplication();
        PackageInfo info = new PackageInfo();
        info.packageName = rule.key();
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.flags = flags;
        info.applicationInfo.enabled = true;
        info.applicationInfo.packageName = rule.key();
        if (rule.kind() == Rule.Kind.SERVICE) {
            ServiceInfo service = new ServiceInfo();
            service.packageName = rule.key();
            service.name = rule.argument();
            service.applicationInfo = info.applicationInfo;
            service.enabled = true;
            info.services = new ServiceInfo[]{service};
        }
        shadowOf(app.getPackageManager()).installPackage(info);
        return info;
    }

    @Test public void ignoresNonSystemAppEvenWithMatchingPackageName() {
        Rule rule = Rule.ALL.stream().filter(r -> r.group() == Group.CARRIER).findFirst().orElseThrow();
        PackageStates packages = new PackageStates(RuntimeEnvironment.getApplication());
        install(rule, ApplicationInfo.FLAG_INSTALLED);
        assertEquals(Reading.Status.SKIPPED, packages.inspect(rule).status());
    }

    @Test public void updatedSystemAppIsNeverEligibleForRemoval() {
        var app = RuntimeEnvironment.getApplication();
        Rule rule = Rule.ALL.stream().filter(r -> r.group() == Group.CARRIER).findFirst().orElseThrow();
        install(rule, ApplicationInfo.FLAG_INSTALLED | ApplicationInfo.FLAG_SYSTEM
                | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP);
        PackageStates packages = new PackageStates(app);
        assertTrue(packages.inspect(rule).editable());
        assertFalse(packages.inspect(rule).removable());
        app.getPackageManager().setApplicationEnabledSetting(rule.key(),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
        assertTrue(packages.inspect(rule).matches(Rule.DISABLED));
    }

    @Test public void missingServiceIsSkippedAndExistingServiceTracksExactState() {
        var app = RuntimeEnvironment.getApplication();
        Rule service = Rule.ALL.stream().filter(r -> r.kind() == Rule.Kind.SERVICE).findFirst().orElseThrow();
        install(service, ApplicationInfo.FLAG_INSTALLED | ApplicationInfo.FLAG_SYSTEM);
        var packages = new PackageStates(app);
        assertTrue(packages.inspect(service).matches("default"));
        var component = new android.content.ComponentName(service.key(), service.argument());
        app.getPackageManager().setComponentEnabledSetting(component,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
        assertTrue(packages.inspect(service).matches("disabled"));
        Rule missing = Rule.ALL.stream().filter(r -> r.kind() == Rule.Kind.SERVICE && r != service)
                .findFirst().orElseThrow();
        assertEquals(Reading.Status.SKIPPED, packages.inspect(missing).status());
    }
}
