package by.ipprpo.musicservice;

import by.ipprpo.musicservice.config.ApplicationConfig;
import by.ipprpo.musicservice.model.Playlist;
import by.ipprpo.musicservice.model.Track;
import by.ipprpo.musicservice.model.User;
import by.ipprpo.musicservice.repository.InMemoryPlaylistRepository;
import by.ipprpo.musicservice.repository.PlaylistRepository;
import by.ipprpo.musicservice.service.PlaylistService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PlaylistServiceConfigTest {

    @Test
    @DisplayName("Поведение добавления треков зависит от выбранного окружения (dev vs test)")
    void testPlaylistLimitDiffersBetweenDevAndTest() {
        ApplicationConfig devConfig = ApplicationConfig.loadFromFile(Paths.get("config", "dev.properties"), null);
        PlaylistRepository devRepo = new InMemoryPlaylistRepository();
        PlaylistService devService = new PlaylistService(devRepo, devConfig);
        devRepo.save(new Playlist(1, "Dev Playlist", new User(1, "Дарья")));

        for (int i = 1; i <= 3; i++) {
            devService.addTrackToPlaylist(1, new Track(i, "Track " + i, "Artist", 100));
        }
        IllegalArgumentException devEx = assertThrows(
                IllegalArgumentException.class,
                () -> devService.addTrackToPlaylist(1, new Track(4, "Track 4", "Artist", 100))
        );
        assertTrue(devEx.getMessage().contains("Превышен лимит треков"));

        ApplicationConfig testConfig = ApplicationConfig.loadFromFile(Paths.get("config", "test.properties"), null);
        PlaylistRepository testRepo = new InMemoryPlaylistRepository();
        PlaylistService testService = new PlaylistService(testRepo, testConfig);
        testRepo.save(new Playlist(1, "Test Playlist", new User(1, "Дарья")));

        for (int i = 1; i <= 5; i++) {
            testService.addTrackToPlaylist(1, new Track(i, "Track " + i, "Artist", 100));
        }
        assertEquals(5, testService.getPlaylist(1).getTracks().size());
    }

    @Test
    @DisplayName("Лимит времени демо-прослушивания ограничивает воспроизведение в dev и разрешает в test")
    void testDemoListeningLimitDiffersBetweenDevAndTest() {
        Track track1 = new Track(1, "Song 1", "Band", 180);
        Track track2 = new Track(2, "Song 2", "Band", 180);

        ApplicationConfig devConfig = ApplicationConfig.loadFromFile(Paths.get("config", "dev.properties"), null);
        PlaylistRepository devRepo = new InMemoryPlaylistRepository();
        PlaylistService devService = new PlaylistService(devRepo, devConfig);
        devRepo.save(new Playlist(1, "Demo", new User(1, "Дарья")));
        devService.addTrackToPlaylist(1, track1);
        devService.addTrackToPlaylist(1, track2);

        devService.playTrackInDemo(1, 1);
        assertEquals(180, devService.getDemoListenedSeconds());
        assertThrows(IllegalStateException.class, () -> devService.playTrackInDemo(1, 2));

        ApplicationConfig testConfig = ApplicationConfig.loadFromFile(Paths.get("config", "test.properties"), null);
        PlaylistRepository testRepo = new InMemoryPlaylistRepository();
        PlaylistService testService = new PlaylistService(testRepo, testConfig);
        testRepo.save(new Playlist(1, "Demo", new User(1, "Дарья")));
        testService.addTrackToPlaylist(1, track1);
        testService.addTrackToPlaylist(1, track2);

        testService.playTrackInDemo(1, 1);
        testService.playTrackInDemo(1, 2);
        assertEquals(360, testService.getDemoListenedSeconds());
    }

    @Test
    @DisplayName("Изменение настроек учетной записи требует корректный секретный токен")
    void testAccountSettingsUpdateRequiresValidSecret() {
        ApplicationConfig config = ApplicationConfig.loadFromFile(
                Paths.get("config", "dev.properties"), "test-token-123"
        );
        PlaylistRepository repo = new InMemoryPlaylistRepository();
        PlaylistService service = new PlaylistService(repo, config);
        User user = new User(1, "Дарья");

        assertThrows(
                SecurityException.class,
                () -> service.updateUserAccountSettings(user, "Новое имя", "HIGH", "invalid-token")
        );
        assertEquals("Дарья", user.getName());

        service.updateUserAccountSettings(user, "Дарья (Pro)", "HIGH", "test-token-123");
        assertEquals("Дарья (Pro)", user.getName());
        assertEquals("HIGH", user.getQualityPreference());
    }
}
