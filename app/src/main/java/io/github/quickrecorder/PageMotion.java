package io.github.quickrecorder;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;

/** Shared X axis for child pages. The dock is outside this animation host. */
final class PageMotion {
    private final PathInterpolator motion = new PathInterpolator(.2f, 0, 0, 1);
    private final PathInterpolator exit = new PathInterpolator(.3f, 0, 1, 1);
    private AnimatorSet active;

    void finish() {
        if (active != null) active.end();
    }

    void replace(ViewGroup host, View from, View to, int distance) {
        finish();
        boolean animate =
                from != null
                        && from.isLaidOut()
                        && distance != 0
                        && ValueAnimator.areAnimatorsEnabled();
        if (from != null) host.removeView(from);
        host.addView(to, new ViewGroup.LayoutParams(-1, -1));
        if (!animate) return;

        // Draw the outgoing view without keeping it in the touch or accessibility hierarchy.
        host.getOverlay().add(from);
        to.setTranslationX(distance);
        to.setAlpha(0);
        ObjectAnimator leave = ObjectAnimator.ofFloat(from, View.TRANSLATION_X, 0, -distance);
        ObjectAnimator enter = ObjectAnimator.ofFloat(to, View.TRANSLATION_X, distance, 0);
        leave.setDuration(300).setInterpolator(motion);
        enter.setDuration(300).setInterpolator(motion);
        ObjectAnimator fadeOut = ObjectAnimator.ofFloat(from, View.ALPHA, 1, 0);
        fadeOut.setDuration(95).setInterpolator(exit);
        ObjectAnimator fadeIn = ObjectAnimator.ofFloat(to, View.ALPHA, 0, 1);
        fadeIn.setDuration(195).setInterpolator(motion);
        fadeIn.setStartDelay(90);
        active = new AnimatorSet();
        active.playTogether(leave, enter, fadeIn, fadeOut);
        active.addListener(
                new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        host.getOverlay().remove(from);
                        to.setTranslationX(0);
                        to.setAlpha(1);
                        active = null;
                    }
                });
        active.start();
    }
}
