package io.github.mqmqgo.flymemod.lite;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntFunction;

/** Copies the integer settings before the provider cursor closes on the worker thread. */
final class SettingsSnapshot {
    private final Map<String, Integer> values;

    SettingsSnapshot(String[] columns, IntFunction<Integer> readValue) {
        values = new HashMap<>(columns.length * 2);
        for (int i = 0; i < columns.length; i++) {
            Integer value = readValue.apply(i);
            if (value != null) values.put(columns[i], value);
        }
    }

    int get(String key, int fallback) {
        return values.getOrDefault(key, fallback);
    }

    int bounded(String key, int fallback, int min, int max) {
        return Math.max(min, Math.min(max, get(key, fallback)));
    }

    boolean enabled(String key) {
        return enabled(key, false);
    }

    boolean enabled(String key, boolean fallback) {
        return get(key, fallback ? 1 : 0) != 0;
    }
}
