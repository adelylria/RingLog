package com.adelylria.ringlog.model;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public enum EventType {
    RINGING("Anillamiento"),
    CONTROL("Control"),
    AUTOCONTROL("Autocontrol"),
    RECOVERY("Recuperación");

    private static final Set<String> DATABASE_VALUES = Stream.of(values())
            .map(EventType::databaseValue)
            .collect(Collectors.toUnmodifiableSet());

    private final String displayName;

    EventType(String displayName) {
        this.displayName = displayName;
    }

    public String databaseValue() {
        return name();
    }

    public static boolean isDatabaseValue(String value) {
        return value != null && DATABASE_VALUES.contains(value);
    }

    public static EventType fromDatabase(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("El tipo de evento está vacío");
        }
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return displayName;
    }
}
