package by.ipprpo.musicservice;

import by.ipprpo.musicservice.config.ApplicationConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ConfigurationTest {

    @AfterEach
    void clearSystemProperties() {
        System.clearProperty(ApplicationConfig.PROP_APP_CONFIG);
        System.clearProperty(ApplicationConfig.PROP_APP_ENV);
        System.clearProperty(ApplicationConfig.PROP_ACCOUNT_SECRET);
    }

    @Test
    @DisplayName("Загрузка корректной dev-конфигурации из config/dev.properties")
    void testLoadDevConfig() {
        ApplicationConfig config = ApplicationConfig.loadFromFile(Paths.get("config", "dev.properties"), null);

        assertEquals("dev", config.getEnvironment());
        assertEquals(3, config.getMaxTracksPerPlaylist());
        assertEquals(5, config.getDemoMaxListeningMinutes());
        assertEquals(300, config.getDemoMaxListeningSeconds());
    }

    @Test
    @DisplayName("Загрузка корректной test-конфигурации из config/test.properties")
    void testLoadTestConfig() {
        ApplicationConfig config = ApplicationConfig.loadFromFile(Paths.get("config", "test.properties"), null);

        assertEquals("test", config.getEnvironment());
        assertEquals(10, config.getMaxTracksPerPlaylist());
        assertEquals(15, config.getDemoMaxListeningMinutes());
        assertEquals(900, config.getDemoMaxListeningSeconds());
    }

    @Test
    @DisplayName("Выбор конфигурации через системное свойство -Dapp.config")
    void testResolveBySystemProperty() {
        System.setProperty(ApplicationConfig.PROP_APP_CONFIG, "config/test.properties");

        ApplicationConfig config = ApplicationConfig.load();
        assertEquals("test", config.getEnvironment());
        assertEquals(10, config.getMaxTracksPerPlaylist());
    }

    @Test
    @DisplayName("Использование значений по умолчанию для необязательных параметров")
    void testOptionalDefaults() {
        Properties props = validProperties();
        props.remove("app.name");
        props.remove("logging.level");

        ApplicationConfig config = ApplicationConfig.fromProperties(props, null);
        assertEquals(ApplicationConfig.DEFAULT_APP_NAME, config.getAppName());
        assertEquals(ApplicationConfig.DEFAULT_LOGGING_LEVEL, config.getLoggingLevel());
    }

    @Test
    @DisplayName("Ошибка при отсутствии файла конфигурации")
    void testMissingFileThrowsException(@TempDir Path tempDir) {
        Path missing = tempDir.resolve("nonexistent.properties");
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> ApplicationConfig.loadFromFile(missing, null)
        );
        assertTrue(ex.getMessage().contains("не найден"));
    }

    @Test
    @DisplayName("Ошибка при отсутствии обязательного параметра playlist.max.tracks")
    void testMissingRequiredPropertyThrowsException() {
        Properties props = validProperties();
        props.remove("playlist.max.tracks");

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> ApplicationConfig.fromProperties(props, null)
        );
        assertTrue(ex.getMessage().contains("playlist.max.tracks"));
    }

    @Test
    @DisplayName("Ошибка при нечисловом значении числового параметра")
    void testNonNumericPropertyThrowsException() {
        Properties props = validProperties();
        props.setProperty("demo.max.listening.minutes", "abc");

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> ApplicationConfig.fromProperties(props, null)
        );
        assertTrue(ex.getMessage().contains("целым числом"));
    }

    @Test
    @DisplayName("Ошибка при нулевом или отрицательном ограничении")
    void testZeroOrNegativeLimitThrowsException() {
        Properties propsZero = validProperties();
        propsZero.setProperty("playlist.max.tracks", "0");
        assertThrows(IllegalArgumentException.class, () -> ApplicationConfig.fromProperties(propsZero, null));

        Properties propsNegative = validProperties();
        propsNegative.setProperty("demo.max.listening.minutes", "-5");
        assertThrows(IllegalArgumentException.class, () -> ApplicationConfig.fromProperties(propsNegative, null));
    }

    @Test
    @DisplayName("Ошибка при указании неподдерживаемого окружения")
    void testUnsupportedEnvironmentThrowsException() {
        Properties props = validProperties();
        props.setProperty("app.environment", "staging");

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> ApplicationConfig.fromProperties(props, null)
        );
        assertTrue(ex.getMessage().contains("Неподдерживаемое окружение"));
    }

    @Test
    @DisplayName("Проверка верификации секрета без раскрытия значения")
    void testSecretVerification() {
        ApplicationConfig config = ApplicationConfig.fromProperties(validProperties(), "dummy-secret-value");
        assertTrue(config.hasAccountSecret());
        assertTrue(config.verifyAccountSecret("dummy-secret-value"));
        assertFalse(config.verifyAccountSecret("wrong-secret"));
        assertFalse(config.verifyAccountSecret(""));
    }

    private Properties validProperties() {
        Properties props = new Properties();
        props.setProperty("app.environment", "dev");
        props.setProperty("app.name", "MusicService-Dev");
        props.setProperty("logging.level", "INFO");
        props.setProperty("playlist.max.tracks", "3");
        props.setProperty("demo.max.listening.minutes", "5");
        return props;
    }
}
