// Test-only stand-in for part of androidx.test:monitor (Apache-2.0, Google Maven only),
// written here so Robolectric can run where Google Maven is unreachable. Not in the APK.
package androidx.test.platform.app;
public final class InstrumentationRegistry {
  private static android.app.Instrumentation instrumentation;
  public static void registerInstance(android.app.Instrumentation i, android.os.Bundle args) { instrumentation = i; }
  public static android.app.Instrumentation getInstrumentation() { return instrumentation; }
}
