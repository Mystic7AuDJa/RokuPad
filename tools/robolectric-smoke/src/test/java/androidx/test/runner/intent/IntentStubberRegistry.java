// Test-only stand-in for part of androidx.test:monitor (Apache-2.0, Google Maven only),
// written here so Robolectric can run where Google Maven is unreachable. Not in the APK.
package androidx.test.runner.intent;
public final class IntentStubberRegistry {
  public static boolean isLoaded() { return false; }
  public static IntentStubber getInstance() { return null; }
}
