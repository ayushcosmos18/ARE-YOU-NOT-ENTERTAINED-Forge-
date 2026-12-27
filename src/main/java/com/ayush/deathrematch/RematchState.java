package com.ayush.deathrematch;

public enum RematchState {
    IDLE,
    OFFERED,
    PROMPTED,
    PREPARING,
    FIGHTING,
    RESOLVING;

    public static RematchState fromName(String name) {
        if (name == null || name.isEmpty()) {
            return IDLE;
        }
        try {
            return valueOf(name);
        } catch (IllegalArgumentException ignored) {
            return IDLE;
        }
    }
}
