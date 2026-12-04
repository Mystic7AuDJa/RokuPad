// Test-only stand-in for part of androidx.test:monitor (Apache-2.0, Google Maven only),
// written here so Robolectric can run where Google Maven is unreachable. Not in the APK.
package androidx.test.internal.runner.lifecycle;
public class ApplicationLifecycleMonitorImpl implements androidx.test.runner.lifecycle.ApplicationLifecycleMonitor {
  public void signalLifecycleChange(android.app.Application app, androidx.test.runner.lifecycle.ApplicationStage s) {}
}
