package dev.flowrust;

import android.view.Choreographer;
import android.view.View;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** A small shared, display-synchronized spring scheduler for launcher-owned motion. */
final class FlowMotion implements Choreographer.FrameCallback {
  interface Update {
    void apply(float value);
  }

  private static final float MAX_FRAME_SECONDS = .05f;
  private static final float MAX_STEP_SECONDS = 1f / 120f;
  private static final float POSITION_EPSILON = .001f;
  private static final float VELOCITY_EPSILON = .01f;

  private final Home home;
  private final Choreographer choreographer = Choreographer.getInstance();
  private final ArrayList<Spring> active = new ArrayList<>();
  private final WeakHashMap<View, Spring> viewSprings = new WeakHashMap<>();

  FlowMotion(Home host) {
    home = host;
  }
  private boolean posted;
  private long previousFrameNanos;

  Spring spring(
      float value,
      float target,
      float velocity,
      float stiffness,
      float dampingRatio,
      Update update,
      Runnable onFinished) {
    Spring spring =
        new Spring(
            this,
            value,
            target,
            velocity,
            stiffness,
            dampingRatio,
            update,
            onFinished);
    active.add(spring);
    schedule();
    return spring;
  }

  /** Animate common View properties through the shared spring scheduler. */
  void to(View view, float alpha, float translationX, float translationY, float scaleX, float scaleY) {
    to(view, alpha, translationX, translationY, scaleX, scaleY, null);
  }

  void to(View view, float alpha, float translationX, float translationY, float scaleX, float scaleY, Runnable onFinished) {
    if (view == null) return;
    Spring previous = viewSprings.remove(view);
    if (previous != null) previous.cancel();
    float startAlpha = view.getAlpha();
    float startX = view.getTranslationX();
    float startY = view.getTranslationY();
    float startScaleX = view.getScaleX();
    float startScaleY = view.getScaleY();
    float intensity = home.performance == null ? 1f : home.performance.motionScale();
    if (intensity <= 0f) {
      view.setAlpha(alpha);
      view.setTranslationX(translationX);
      view.setTranslationY(translationY);
      view.setScaleX(scaleX);
      view.setScaleY(scaleY);
      if (onFinished != null) onFinished.run();
      return;
    }
    final Spring[] holder = new Spring[1];
    holder[0] = spring(
        0f, 1f, 0f,
        home.performance == null ? 260f : home.performance.springStiffness(),
        home.performance == null ? .92f : home.performance.springDamping(),
        value -> {
          float t = Math.max(0f, Math.min(1f, value));
          view.setAlpha(startAlpha + (alpha - startAlpha) * t);
          view.setTranslationX(startX + (translationX - startX) * t);
          view.setTranslationY(startY + (translationY - startY) * t);
          view.setScaleX(startScaleX + (scaleX - startScaleX) * t);
          view.setScaleY(startScaleY + (scaleY - startScaleY) * t);
        },
        () -> {
          viewSprings.remove(view);
          if (onFinished != null) onFinished.run();
        });
    viewSprings.put(view, holder[0]);
  }

  void scale(View view, float x, float y) {
    if (view == null) return;
    to(view, view.getAlpha(), view.getTranslationX(), view.getTranslationY(), x, y);
  }

  void cancel(View view) {
    if (view == null) return;
    Spring previous = viewSprings.remove(view);
    if (previous != null) previous.cancel();
  }

  private void schedule() {
    if (!posted && !active.isEmpty()) {
      posted = true;
      choreographer.postFrameCallback(this);
    }
  }

  @Override
  public void doFrame(long frameTimeNanos) {
    posted = false;
    float elapsed =
        previousFrameNanos == 0
            ? 0
            : Math.max(
                0,
                Math.min(
                    MAX_FRAME_SECONDS,
                    (frameTimeNanos - previousFrameNanos) * 1.0e-9f));
    previousFrameNanos = frameTimeNanos;
    if (elapsed > 0 && home.performance != null) home.performance.recordFrame(elapsed * 1000f);
    if (elapsed > 0) {
      int steps = Math.max(1, (int) Math.ceil(elapsed / MAX_STEP_SECONDS));
      float dt = elapsed / steps;
      // Completion callbacks may cancel or create other springs. Iterate a stable frame
      // snapshot so those callbacks cannot invalidate indexes in the live active list.
      Spring[] frameSprings = active.toArray(new Spring[0]);
      for (int i = frameSprings.length - 1; i >= 0; i--) {
        Spring spring = frameSprings[i];
        if (!spring.running) continue;
        for (int step = 0; step < steps; step++) spring.integrate(dt);
        spring.update.apply(spring.value);
        if (spring.settled() && spring.running) {
          spring.value = spring.target;
          spring.velocity = 0;
          spring.update.apply(spring.value);
          spring.running = false;
          active.remove(spring);
          spring.complete();
        }
      }
    }
    if (!active.isEmpty()) schedule();
    else previousFrameNanos = 0;
  }

  private void finish(Spring spring) {
    if (!spring.running) return;
    active.remove(spring);
    spring.running = false;
    spring.value = spring.target;
    spring.velocity = 0;
    spring.update.apply(spring.value);
    spring.complete();
    if (active.isEmpty() && posted) {
      choreographer.removeFrameCallback(this);
      posted = false;
      previousFrameNanos = 0;
    }
  }

  private void cancel(Spring spring) {
    if (!spring.running) return;
    active.remove(spring);
    spring.running = false;
    if (active.isEmpty() && posted) {
      choreographer.removeFrameCallback(this);
      posted = false;
      previousFrameNanos = 0;
    }
  }

  void clear() {
    for (Spring spring : active) spring.running = false;
    active.clear();
    viewSprings.clear();
    if (posted) choreographer.removeFrameCallback(this);
    posted = false;
    previousFrameNanos = 0;
  }

  static final class Spring {
    private final FlowMotion owner;
    private final float stiffness;
    private final float dampingRatio;
    private final Update update;
    private final Runnable onFinished;
    private float value, target, velocity;
    private boolean running = true;

    Spring(
        FlowMotion owner,
        float value,
        float target,
        float velocity,
        float stiffness,
        float dampingRatio,
        Update update,
        Runnable onFinished) {
      this.owner = owner;
      this.value = value;
      this.target = target;
      this.velocity = velocity;
      this.stiffness = Math.max(80f, Math.min(900f, stiffness));
      this.dampingRatio = Math.max(.45f, Math.min(1.35f, dampingRatio));
      this.update = update;
      this.onFinished = onFinished;
    }

    private void integrate(float dt) {
      float damping = 2f * dampingRatio * (float) Math.sqrt(stiffness);
      float acceleration = stiffness * (target - value) - damping * velocity;
      velocity += acceleration * dt;
      value += velocity * dt;
      if (Float.isNaN(value) || Float.isInfinite(value)
          || Float.isNaN(velocity) || Float.isInfinite(velocity)) {
        value = target;
        velocity = 0;
      }
    }

    private boolean settled() {
      return Math.abs(target - value) <= POSITION_EPSILON
          && Math.abs(velocity) <= VELOCITY_EPSILON;
    }

    private void complete() {
      if (onFinished != null) onFinished.run();
    }

    float value() {
      return value;
    }

    float velocity() {
      return velocity;
    }

    boolean isRunning() {
      return running;
    }

    /** Retarget without resetting position or momentum. */
    void retarget(float nextTarget) {
      if (!running) return;
      target = nextTarget;
      owner.schedule();
    }

    /** Retarget with an explicit release velocity, in value units per second. */
    void retarget(float nextTarget, float releaseVelocity) {
      if (!running) return;
      target = nextTarget;
      velocity = releaseVelocity;
      owner.schedule();
    }

    void finish() {
      owner.finish(this);
    }

    void cancel() {
      owner.cancel(this);
    }
  }
}
