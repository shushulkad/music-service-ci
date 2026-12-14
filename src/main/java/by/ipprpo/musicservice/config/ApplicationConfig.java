package by.ipprpo.musicservice.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;
import java.util.Set;

public class ApplicationConfig {

    public static final String PROP_APP_CONFIG = "app.config";
    public static final String ENV_APP_CONFIG = "APP_CONFIG";
    public static final String PROP_APP_ENV = "app.env";
    public static final String ENV_APP_ENV = "APP_ENV";
    public static final String ENV_ACCOUNT_SECRET = "ACCOUNT_SECRET_TOKEN";
    public static final String PROP_ACCOUNT_SECRET = "account.secret";

    public static final String DEFAULT_APP_NAME = "MusicService";
    public static final String DEFAULT_LOGGING_LEVEL = "INFO";

    private static final Path LOCAL_SECRETS_PATH = Paths.get("config", "secrets.local.properties");
    private static final Set<String> SUPPORTED_ENVIRONMENTS = Set.of("dev", "test");
    private static final Logger LOGGER = LoggerFactory.getLogger(ApplicationConfig.class);

    private final String environment;
    private final String appName;
    private final String loggingLevel;
    private final int maxTracksPerPlaylist;
    private final int demoMaxListeningMinutes;
    private final String accountSecretToken;

    public ApplicationConfig(
            String environment,
            String appName,
            String loggingLevel,
            int maxTracksPerPlaylist,
            int demoMaxListeningMinutes,
            String accountSecretToken) {
        this.environment = validateEnvironment(environment);
        this.appName = (appName == null || appName.isBlank()) ? DEFAULT_APP_NAME : appName.trim();
        this.loggingLevel = (loggingLevel == null || loggingLevel.isBlank())
                ? DEFAULT_LOGGING_LEVEL
                : loggingLevel.trim();
        this.maxTracksPerPlaylist = validatePositiveInt("playlist.max.tracks", maxTracksPerPlaylist);
        this.demoMaxListeningMinutes = validatePositiveInt("demo.max.listening.minutes", demoMaxListeningMinutes);
        this.accountSecretToken = (accountSecretToken == null || accountSecretToken.isBlank())
                ? null
                : accountSecretToken.trim();
    }

    public static ApplicationConfig defaultTestConfig() {
        return new ApplicationConfig("test", DEFAULT_APP_NAME, DEFAULT_LOGGING_LEVEL, 100, 60, null);
    }

    public static ApplicationConfig load() {
        String configPath = resolveConfigPath();
        String secret = resolveAccountSecret(LOCAL_SECRETS_PATH);
        return loadFromFile(Paths.get(configPath), secret);
    }

    public static ApplicationConfig loadFromFile(Path path) {
        return loadFromFile(path, resolveAccountSecret(LOCAL_SECRETS_PATH));
    }

    public static ApplicationConfig loadFromFile(Path path, String accountSecretToken) {
        if (path == null || path.toString().isBlank()) {
            LOGGER.error("Configuration rejected: file path is null or blank");
            throw new IllegalArgumentException("Путь к файлу конфигурации не может быть пустым!");
        }
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            LOGGER.error("Configuration rejected: file not found at '{}'", path);
            throw new IllegalArgumentException("Файл конфигурации не найден: " + path);
        }

        Properties properties = new Properties();
        try (InputStreamReader reader = new InputStreamReader(Files.newInputStream(path), StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ex) {
            LOGGER.error("Configuration rejected: failed to read '{}': {}", path, ex.getMessage());
            throw new IllegalStateException("Ошибка чтения файла конфигурации: " + path, ex);
        }

        LOGGER.info("Loading configuration from '{}'", path);
        return fromProperties(properties, accountSecretToken);
    }

    public static ApplicationConfig fromProperties(Properties properties, String accountSecretToken) {
        if (properties == null) {
            LOGGER.error("Configuration rejected: properties object is null");
            throw new IllegalArgumentException("Набор свойств конфигурации не может быть null!");
        }

        String env = requireNonBlank(properties, "app.environment");
        validateEnvironment(env);

        String appName = getOptionalWithDefault(properties, "app.name", DEFAULT_APP_NAME);
        String loggingLevel = getOptionalWithDefault(properties, "logging.level", DEFAULT_LOGGING_LEVEL);

        int maxTracks = parseRequiredPositiveInt(properties, "playlist.max.tracks");
        int demoMinutes = parseRequiredPositiveInt(properties, "demo.max.listening.minutes");

        ApplicationConfig config = new ApplicationConfig(
                env, appName, loggingLevel, maxTracks, demoMinutes, accountSecretToken
        );

        LOGGER.info(
                "Configuration loaded successfully: env={}, appName={}, loggingLevel={}, "
                        + "maxTracksPerPlaylist={}, demoMaxListeningMinutes={}, secretConfigured={}",
                config.environment,
                config.appName,
                config.loggingLevel,
                config.maxTracksPerPlaylist,
                config.demoMaxListeningMinutes,
                config.hasAccountSecret()
        );
        return config;
    }

    public static String resolveConfigPath() {
        String sysPath = System.getProperty(PROP_APP_CONFIG);
        if (sysPath != null && !sysPath.isBlank()) {
            LOGGER.info("Selected configuration path via -D{}: {}", PROP_APP_CONFIG, sysPath.trim());
            return sysPath.trim();
        }

        String envPath = System.getenv(ENV_APP_CONFIG);
        if (envPath != null && !envPath.isBlank()) {
            LOGGER.info("Selected configuration path via {}: {}", ENV_APP_CONFIG, envPath.trim());
            return envPath.trim();
        }

        String sysEnv = System.getProperty(PROP_APP_ENV);
        if (sysEnv != null && !sysEnv.isBlank()) {
            String normalized = validateEnvironment(sysEnv);
            String resolved = Paths.get("config", normalized + ".properties").toString();
            LOGGER.info("Selected environment '{}' via -D{} -> {}", normalized, PROP_APP_ENV, resolved);
            return resolved;
        }

        String envName = System.getenv(ENV_APP_ENV);
        if (envName != null && !envName.isBlank()) {
            String normalized = validateEnvironment(envName);
            String resolved = Paths.get("config", normalized + ".properties").toString();
            LOGGER.info("Selected environment '{}' via {} -> {}", normalized, ENV_APP_ENV, resolved);
            return resolved;
        }

        LOGGER.error("Configuration rejected: neither -D{}, {}, -D{}, nor {} is set",
                PROP_APP_CONFIG, ENV_APP_CONFIG, PROP_APP_ENV, ENV_APP_ENV);
        throw new IllegalStateException(
                "Не задан путь к конфигурации! Передайте -Dapp.config=config/dev.properties "
                        + "или переменную окружения APP_CONFIG / APP_ENV."
        );
    }

    static String resolveAccountSecret(Path localSecretsPath) {
        String envSecret = System.getenv(ENV_ACCOUNT_SECRET);
        if (envSecret != null && !envSecret.isBlank()) {
            LOGGER.info("Account secret loaded from environment variable {}", ENV_ACCOUNT_SECRET);
            return envSecret.trim();
        }

        String sysSecret = System.getProperty(PROP_ACCOUNT_SECRET);
        if (sysSecret != null && !sysSecret.isBlank()) {
            LOGGER.info("Account secret loaded from system property -D{}", PROP_ACCOUNT_SECRET);
            return sysSecret.trim();
        }

        if (localSecretsPath != null && Files.exists(localSecretsPath) && Files.isRegularFile(localSecretsPath)) {
            Properties props = new Properties();
            try (InputStreamReader reader = new InputStreamReader(
                    Files.newInputStream(localSecretsPath), StandardCharsets.UTF_8)) {
                props.load(reader);
                String localSecret = props.getProperty("account.secret.token");
                if (localSecret != null && !localSecret.isBlank()) {
                    LOGGER.info("Account secret loaded from local ignored file '{}'", localSecretsPath);
                    return localSecret.trim();
                }
            } catch (IOException ex) {
                LOGGER.warn("Unable to read local secrets file '{}': {}", localSecretsPath, ex.getMessage());
            }
        }

        LOGGER.info("Account secret is not provided (protected account operations will require an explicit token)");
        return null;
    }

    private static String requireNonBlank(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            LOGGER.error("Configuration rejected: required property '{}' is missing or blank", key);
            throw new IllegalArgumentException("Отсутствует обязательный параметр конфигурации: " + key);
        }
        return value.trim();
    }

    private static String getOptionalWithDefault(Properties properties, String key, String defaultValue) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            LOGGER.info("Optional property '{}' is not set; using default value '{}'", key, defaultValue);
            return defaultValue;
        }
        return value.trim();
    }

    private static int parseRequiredPositiveInt(Properties properties, String key) {
        String raw = requireNonBlank(properties, key);
        int parsed;
        try {
            parsed = Integer.parseInt(raw);
        } catch (NumberFormatException ex) {
            LOGGER.error("Configuration rejected: property '{}' has non-numeric value '{}'", key, raw);
            throw new IllegalArgumentException(
                    "Параметр '" + key + "' должен быть целым числом, получено: '" + raw + "'"
            );
        }
        return validatePositiveInt(key, parsed);
    }

    private static int validatePositiveInt(String key, int value) {
        if (value <= 0) {
            LOGGER.error("Configuration rejected: property '{}' must be > 0, got {}", key, value);
            throw new IllegalArgumentException(
                    "Параметр '" + key + "' должен быть положительным числом (> 0), получено: " + value
            );
        }
        return value;
    }

    private static String validateEnvironment(String environment) {
        if (environment == null || environment.isBlank()) {
            LOGGER.error("Configuration rejected: 'app.environment' is missing or blank");
            throw new IllegalArgumentException("Обязательный параметр 'app.environment' не задан!");
        }
        String normalized = environment.trim().toLowerCase();
        if (!SUPPORTED_ENVIRONMENTS.contains(normalized)) {
            LOGGER.error("Configuration rejected: unsupported environment '{}'. Allowed: {}",
                    environment, SUPPORTED_ENVIRONMENTS);
            throw new IllegalArgumentException(
                    "Неподдерживаемое окружение '" + environment + "'. Допустимые значения: dev, test"
            );
        }
        return normalized;
    }

    public String getEnvironment() {
        return environment;
    }

    public String getAppName() {
        return appName;
    }

    public String getLoggingLevel() {
        return loggingLevel;
    }

    public int getMaxTracksPerPlaylist() {
        return maxTracksPerPlaylist;
    }

    public int getDemoMaxListeningMinutes() {
        return demoMaxListeningMinutes;
    }

    public int getDemoMaxListeningSeconds() {
        return demoMaxListeningMinutes * 60;
    }

    public boolean hasAccountSecret() {
        return accountSecretToken != null && !accountSecretToken.isBlank();
    }

    public boolean verifyAccountSecret(String providedToken) {
        return hasAccountSecret()
                && providedToken != null
                && !providedToken.isBlank()
                && accountSecretToken.equals(providedToken.trim());
    }

    public String getAccountSecretToken() {
        return accountSecretToken;
    }
}
