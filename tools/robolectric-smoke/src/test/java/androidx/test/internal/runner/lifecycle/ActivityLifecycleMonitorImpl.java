// Test-only stand-in for part of androidx.test:monitor (Apache-2.0, Google Maven only),
// written here so Robolectric can run where Google Maven is unreachable. Not in the APK.
package androidx.test.internal.runner.lifecycle;
import android.app.Activity;
import androidx.test.runner.lifecycle.*;
import java.util.*;
public class ActivityLifecycleMonitorImpl implements ActivityLifecycleMonitor {
  private final Map<Activity, Stage> stages = new WeakHashMap<>();
  private final List<ActivityLifecycleCallback> callbacks = new ArrayList<>();
  public ActivityLifecycleMonitorImpl() {}
  public ActivityLifecycleMonitorImpl(boolean declawThreadCheck) {}
  public synchronized void signalLifecycleChange(Stage s, Activity a) {
    stages.put(a, s);
    for (ActivityLifecycleCallback c : new ArrayList<>(callbacks)) c.onActivityLifecycleChanged(a, s);
  }
  public synchronized void addLifecycleCallback(ActivityLifecycleCallback c) { callbacks.add(c); }
  public synchronized void removeLifecycleCallback(ActivityLifecycleCallback c) { callbacks.remove(c); }
  public synchronized Stage getLifecycleStageOf(Activity a) { return stages.get(a); }
  public synchronized Collection<Activity> getActivitiesInStage(Stage s) {
    List<Activity> out = new ArrayList<>();
    for (Map.Entry<Activity, Stage> e : stages.entrySet()) if (e.getValue() == s) out.add(e.getKey());
    return out;
  }
}
