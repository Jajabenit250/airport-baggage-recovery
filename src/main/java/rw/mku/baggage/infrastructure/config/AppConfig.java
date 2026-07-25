package rw.mku.baggage.infrastructure.config;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Immutable, bounded application configuration.
 *
 * <p>Values are layered, later layers winning: packaged defaults, then an optional external file
 * read through the {@link Files}/{@link Path} API, then {@code BAGGAGE_*} environment variables,
 * then {@code -D} system properties. Secrets therefore live in the environment or in an
 * untracked file, never in the source tree — the packaged defaults contain no credentials.</p>
 *
 * <p>"Bounded" is enforced, not assumed: an oversized or absurdly large properties file is
 * rejected rather than loaded, which stops a corrupted or hostile config from exhausting memory
 * at start-up. Every typed accessor range-checks, so a nonsensical port or pool size fails
 * immediately with a clear message instead of surfacing as a mysterious runtime error.</p>
 *
 * <p>There is no public mutable global state here: the class holds an unmodifiable map and is
 * passed explicitly to the components that need it.</p>
 */
public final class AppConfig {

    /** Largest configuration file the loader will read. */
    public static final long MAX_CONFIG_BYTES = 64 * 1024;

    /** Largest number of keys accepted from all layers combined. */
    public static final int MAX_KEYS = 300;

    private static final String CLASSPATH_DEFAULTS = "/application.properties";
    private static final String CONFIG_PATH_PROPERTY = "baggage.config";
    private static final String DEFAULT_CONFIG_FILE = "config/application.properties";
    private static final String ENV_PREFIX = "BAGGAGE_";

    private final Map<String, String> values;
    private final Path sourceFile;

    private AppConfig(Map<String, String> values, Path sourceFile) {
        this.values = Map.copyOf(values);
        this.sourceFile = sourceFile;
    }

    // ------------------------------------------------------------------ loading

    /** Loads using the default search order. Never throws for a missing external file. */
    public static AppConfig load() {
        String override = System.getProperty(CONFIG_PATH_PROPERTY);
        Path path = override != null && !override.isBlank()
                ? Path.of(override)
                : Path.of(DEFAULT_CONFIG_FILE);
        return load(path);
    }

    /**
     * Loads defaults, then overlays the given file when it exists, then environment and system
     * properties.
     *
     * @throws ConfigurationException when the file exists but cannot be read or is out of bounds
     */
    public static AppConfig load(Path externalFile) {
        Map<String, String> merged = new TreeMap<>();
        merged.putAll(readClasspathDefaults());

        Path used = null;
        if (externalFile != null && Files.isRegularFile(externalFile)) {
            merged.putAll(readExternalFile(externalFile));
            used = externalFile.toAbsolutePath();
        }
        merged.putAll(readEnvironment());
        merged.putAll(readSystemProperties(merged.keySet()));

        if (merged.size() > MAX_KEYS) {
            throw new ConfigurationException(
                    "Configuration holds %d keys, the limit is %d".formatted(merged.size(), MAX_KEYS));
        }
        return new AppConfig(merged, used);
    }

    /** Builds a configuration straight from a map. Used by tests to avoid touching the disk. */
    public static AppConfig of(Map<String, String> values) {
        Map<String, String> merged = new TreeMap<>(readClasspathDefaults());
        merged.putAll(values);
        return new AppConfig(merged, null);
    }

    private static Map<String, String> readClasspathDefaults() {
        Properties properties = new Properties();
        try (var in = AppConfig.class.getResourceAsStream(CLASSPATH_DEFAULTS)) {
            if (in == null) {
                return Map.of();
            }
            properties.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ConfigurationException("Packaged defaults could not be read", e);
        }
        return toMap(properties);
    }

    private static Map<String, String> readExternalFile(Path file) {
        try {
            long size = Files.size(file);
            if (size > MAX_CONFIG_BYTES) {
                throw new ConfigurationException(
                        "Configuration file %s is %d bytes, the limit is %d"
                                .formatted(file, size, MAX_CONFIG_BYTES));
            }
            Properties properties = new Properties();
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
            return toMap(properties);
        } catch (IOException e) {
            throw new ConfigurationException("Configuration file " + file + " could not be read", e);
        }
    }

    /** {@code BAGGAGE_DB_URL} overrides {@code db.url}; this is how secrets are injected. */
    private static Map<String, String> readEnvironment() {
        Map<String, String> result = new TreeMap<>();
        System.getenv().forEach((key, value) -> {
            if (key.startsWith(ENV_PREFIX)) {
                String property = key.substring(ENV_PREFIX.length())
                        .toLowerCase(Locale.ROOT)
                        .replace('_', '.');
                result.put(property, value);
            }
        });
        return result;
    }

    /** Only known keys are taken from system properties, so unrelated -D flags cannot leak in. */
    private static Map<String, String> readSystemProperties(Iterable<String> knownKeys) {
        Map<String, String> result = new TreeMap<>();
        for (String key : knownKeys) {
            String value = System.getProperty(key);
            if (value != null) {
                result.put(key, value);
            }
        }
        return result;
    }

    private static Map<String, String> toMap(Properties properties) {
        Map<String, String> map = new TreeMap<>();
        for (String name : properties.stringPropertyNames()) {
            map.put(name, properties.getProperty(name).trim());
        }
        return map;
    }

    // ------------------------------------------------------------------ accessors

    public Optional<String> find(String key) {
        return Optional.ofNullable(values.get(key)).filter(v -> !v.isBlank());
    }

    public String get(String key, String fallback) {
        return find(key).orElse(fallback);
    }

    /** For values with no sensible default, such as a database password in production. */
    public String require(String key) {
        return find(key).orElseThrow(() -> new ConfigurationException(
                "Required setting '%s' is missing. Set it in %s or as %s%s."
                        .formatted(key, DEFAULT_CONFIG_FILE, ENV_PREFIX,
                                key.toUpperCase(Locale.ROOT).replace('.', '_'))));
    }

    public int getInt(String key, int fallback, int min, int max) {
        int value = find(key).map(raw -> parseInt(key, raw)).orElse(fallback);
        if (value < min || value > max) {
            throw new ConfigurationException(
                    "Setting '%s' is %d but must be between %d and %d".formatted(key, value, min, max));
        }
        return value;
    }

    public boolean getBoolean(String key, boolean fallback) {
        return find(key).map(raw -> switch (raw.toLowerCase(Locale.ROOT)) {
            case "true", "yes", "on", "1" -> true;
            case "false", "no", "off", "0" -> false;
            default -> throw new ConfigurationException(
                    "Setting '%s' is '%s' but must be a boolean".formatted(key, raw));
        }).orElse(fallback);
    }

    /** Accepts ISO-8601 ({@code PT30S}) or a shorthand such as {@code 45s}, {@code 10m}, {@code 2h}. */
    public Duration getDuration(String key, Duration fallback) {
        return find(key).map(raw -> parseDuration(key, raw)).orElse(fallback);
    }

    /** Paths are always resolved relative to the working directory, never hard-coded absolute. */
    public Path getPath(String key, String fallback) {
        return Path.of(get(key, fallback));
    }

    private static int parseInt(String key, String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new ConfigurationException(
                    "Setting '%s' is '%s' but must be a whole number".formatted(key, raw));
        }
    }

    private static Duration parseDuration(String key, String raw) {
        String text = raw.trim().toLowerCase(Locale.ROOT);
        try {
            if (text.startsWith("p")) {
                return Duration.parse(text.toUpperCase(Locale.ROOT));
            }
            long amount = Long.parseLong(text.substring(0, text.length() - 1));
            return switch (text.charAt(text.length() - 1)) {
                case 's' -> Duration.ofSeconds(amount);
                case 'm' -> Duration.ofMinutes(amount);
                case 'h' -> Duration.ofHours(amount);
                case 'd' -> Duration.ofDays(amount);
                default -> throw new IllegalArgumentException("unknown unit");
            };
        } catch (RuntimeException e) {
            throw new ConfigurationException(
                    "Setting '%s' is '%s' but must be a duration such as 30s, 5m, 2h or PT30S"
                            .formatted(key, raw));
        }
    }

    /** Where the external file was read from, absent when only defaults were used. */
    public Optional<Path> sourceFile() {
        return Optional.ofNullable(sourceFile);
    }

    /** Unmodifiable view for the dashboard's configuration panel, with secrets redacted. */
    public Map<String, String> redactedView() {
        Map<String, String> view = new TreeMap<>();
        values.forEach((key, value) -> view.put(key, isSecret(key) ? "********" : value));
        return Map.copyOf(view);
    }

    private static boolean isSecret(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        return lower.contains("password") || lower.contains("secret")
                || lower.contains("token") || lower.contains("key");
    }

    @Override
    public String toString() {
        return "AppConfig[keys=%d, source=%s]".formatted(values.size(),
                sourceFile == null ? "defaults only" : sourceFile);
    }

    /** Raised for any unusable configuration; always fatal at start-up. */
    public static final class ConfigurationException extends RuntimeException {
        public ConfigurationException(String message) {
            super(message);
        }

        public ConfigurationException(String message, IOException cause) {
            super(message, new UncheckedIOException(cause));
        }
    }
}
