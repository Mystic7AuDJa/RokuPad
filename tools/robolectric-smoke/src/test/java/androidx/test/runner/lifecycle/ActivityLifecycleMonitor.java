// Test-only stand-in for part of androidx.test:monitor (Apache-2.0, Google Maven only),
// written here so Robolectric can run where Google Maven is unreachable. Not in the APK.
package androidx.test.runner.lifecycle;
public interface ActivityLifecycleMonitor {
  void addLifecycleCallback(ActivityLifecycleCallback c);
  void removeLifecycleCallback(ActivityLifecycleCallback c);
  Stage getLifecycleStageOf(android.app.Activity a);
  java.util.Collection<android.app.Activity> getActivitiesInStage(Stage s);
}
