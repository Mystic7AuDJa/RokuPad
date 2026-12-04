// Test-only stand-in for part of androidx.test:monitor (Apache-2.0, Google Maven only),
// written here so Robolectric can run where Google Maven is unreachable. Not in the APK.
package androidx.test.runner.lifecycle;
public final class ActivityLifecycleMonitorRegistry {
  private static ActivityLifecycleMonitor instance;
  public static void registerInstance(ActivityLifecycleMonitor m) { instance = m; }
  public static ActivityLifecycleMonitor getInstance() { return instance; }
}
