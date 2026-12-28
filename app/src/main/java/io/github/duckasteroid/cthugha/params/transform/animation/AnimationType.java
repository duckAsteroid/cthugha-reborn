package io.github.duckasteroid.cthugha.params.transform.animation;

import java.util.function.Function;

/** The built-in animation packages, as offered by an {@link AnimationList}'s picker. */
public enum AnimationType {
    BREATHE("Breathe", BuiltInPackages.Breathe::new,
            "Grows and shrinks evenly around normal size."),
    SPIN("Spin", BuiltInPackages.Spin::new,
            "Turns continuously, optionally wobbling in speed."),
    ORBIT("Orbit", BuiltInPackages.Orbit::new,
            "Circles around a point."),
    DRIFT("Drift", BuiltInPackages.Drift::new,
            "Wanders slowly around the screen in a looping figure."),
    JELLY("Jelly", BuiltInPackages.Jelly::new,
            "Squashes and stretches like jelly."),
    BEAT_PULSE("Beat Pulse", BuiltInPackages.BeatPulse::new,
            "Kicks bigger with the music, then settles: on the tracked beat, or on each kick drum."),
    TUMBLE("Tumble", BuiltInPackages.Tumble::new,
            "Rocks back and forth like a pendulum."),
    COIN_SPIN("Coin Spin", BuiltInPackages.CoinSpin::new,
            "Spins round its vertical axis, going edge-on and back."),
    FLIP("Flip", BuiltInPackages.Flip::new,
            "Tumbles end over end."),
    SWING("Swing", BuiltInPackages.Swing::new,
            "Swings to and fro in depth, like a door or pendulum."),
    FLY_THROUGH("Fly Through", BuiltInPackages.FlyThrough::new,
            "Rushes towards the viewer from far away, then loops."),
    TUMBLE_3D("Tumble 3D", BuiltInPackages.Tumble3D::new,
            "Rotates on both depth axes at different rates for an irregular tumble.");

    private final String label;
    private final Function<String, AnimationPackage> factory;
    private final String description;

    AnimationType(String label, Function<String, AnimationPackage> factory, String description) {
        this.label = label;
        this.factory = factory;
        this.description = description;
    }

    /** One sentence saying what this package does; set on every instance's node. */
    public String description() {
        return description;
    }

    public String label() {
        return label;
    }

    /** A new instance of this package named {@code name}. */
    public AnimationPackage newInstance(String name) {
        return factory.apply(name);
    }

    @Override
    public String toString() {
        return label;
    }
}
