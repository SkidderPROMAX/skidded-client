package skidded.core.config;

/**
 * A typed setting, identified by a "module.setting" key ([a-z0-9._-]). The value stays within its bounds: an out-of-bounds
 * value is clamped to the bound, including when it comes from a file. The factories cover the types the modules
 * need; another type is added with a Codec.
 */
public final class Setting<T> {
    /** Reading, writing and normalization of a setting type. parse() returns null if the text is invalid. */
    interface Codec<T> {
        T parse(String text);

        String format(T value);

        T normalize(T value);
    }

    private final String key;
    private final T defaultValue;
    private final Codec<T> codec;
    private volatile T value;

    private Setting(String key, T defaultValue, Codec<T> codec) {
        if (!validKey(key)) throw new IllegalArgumentException("invalid key: " + key);
        this.key = key;
        this.codec = codec;
        this.defaultValue = codec.normalize(defaultValue);
        this.value = this.defaultValue;
    }

    static boolean validKey(String key) {
        if (key == null || key.isEmpty()) return false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '.' || c == '_' || c == '-')) return false;
        }
        return true;
    }

    public String key() {
        return key;
    }

    public T get() {
        return value;
    }

    public T defaultValue() {
        return defaultValue;
    }

    public void set(T newValue) {
        if (newValue == null) throw new IllegalArgumentException("null value for " + key);
        value = codec.normalize(newValue);
    }

    public void reset() {
        value = defaultValue;
    }

    public boolean isDefault() {
        return value.equals(defaultValue);
    }

    public String serialize() {
        return codec.format(value);
    }

    /** Reads a value written by serialize(); false (and value unchanged) if the text is invalid. */
    public boolean deserialize(String text) {
        T parsed = codec.parse(text);
        if (parsed == null) return false;
        value = codec.normalize(parsed);
        return true;
    }

    public static Setting<Boolean> bool(String key, boolean defaultValue) {
        return new Setting<Boolean>(key, defaultValue, new Codec<Boolean>() {
            @Override
            public Boolean parse(String text) {
                if (text.equalsIgnoreCase("true")) return Boolean.TRUE;
                if (text.equalsIgnoreCase("false")) return Boolean.FALSE;
                return null;
            }

            @Override
            public String format(Boolean v) {
                return v.toString();
            }

            @Override
            public Boolean normalize(Boolean v) {
                return v;
            }
        });
    }

    public static Setting<Integer> integer(String key, int defaultValue, final int min, final int max) {
        if (min > max) throw new IllegalArgumentException("reversed bounds for " + key);
        return new Setting<Integer>(key, defaultValue, new Codec<Integer>() {
            @Override
            public Integer parse(String text) {
                try {
                    return Integer.valueOf(text.trim());
                } catch (NumberFormatException e) {
                    return null;
                }
            }

            @Override
            public String format(Integer v) {
                return v.toString();
            }

            @Override
            public Integer normalize(Integer v) {
                return Integer.valueOf(Math.max(min, Math.min(max, v.intValue())));
            }
        });
    }

    public static Setting<Double> decimal(String key, double defaultValue, final double min, final double max) {
        if (!(min <= max)) throw new IllegalArgumentException("invalid bounds for " + key);
        return new Setting<Double>(key, defaultValue, new Codec<Double>() {
            @Override
            public Double parse(String text) {
                try {
                    double parsed = Double.parseDouble(text.trim());
                    return Double.isNaN(parsed) || Double.isInfinite(parsed) ? null : Double.valueOf(parsed);
                } catch (NumberFormatException e) {
                    return null;
                }
            }

            @Override
            public String format(Double v) {
                return v.toString();
            }

            @Override
            public Double normalize(Double v) {
                // NaN has no place within the bounds: Math.max/min would let it through
                if (v.isNaN()) throw new IllegalArgumentException("NaN value for " + key);
                return Double.valueOf(Math.max(min, Math.min(max, v.doubleValue())));
            }
        });
    }

    public static Setting<String> string(String key, String defaultValue) {
        return new Setting<String>(key, defaultValue, new Codec<String>() {
            @Override
            public String parse(String text) {
                return text;
            }

            @Override
            public String format(String v) {
                return v;
            }

            @Override
            public String normalize(String v) {
                return v;
            }
        });
    }

    /** A choice among the constants of an enumeration, written by its name. */
    public static <E extends Enum<E>> Setting<E> choice(String key, final E defaultValue) {
        final Class<E> type = defaultValue.getDeclaringClass();
        return new Setting<E>(key, defaultValue, new Codec<E>() {
            @Override
            public E parse(String text) {
                try {
                    return Enum.valueOf(type, text.trim());
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }

            @Override
            public String format(E v) {
                return v.name();
            }

            @Override
            public E normalize(E v) {
                return v;
            }
        });
    }
}
