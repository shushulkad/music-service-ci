package by.ipprpo.musicservice;

import by.ipprpo.musicservice.config.ApplicationConfig;
import by.ipprpo.musicservice.model.Playlist;
import by.ipprpo.musicservice.model.Track;
import by.ipprpo.musicservice.model.User;
import by.ipprpo.musicservice.repository.InMemoryPlaylistRepository;
import by.ipprpo.musicservice.repository.PlaylistRepository;
import by.ipprpo.musicservice.service.DefaultTrackInfoProvider;
import by.ipprpo.musicservice.service.FailingTrackInfoProvider;
import by.ipprpo.musicservice.service.PlaylistService;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Тесты надежности, негативных сценариев, граничных значений и моделирования сбоев (ЛР №9, Вариант 11).
 */
public class ReliabilityPlaylistServiceTest {

    private PlaylistRepository repository;
    private PrometheusMeterRegistry meterRegistry;
    private ApplicationConfig devConfig;
    private PlaylistService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryPlaylistRepository();
        meterRegistry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        devConfig = new ApplicationConfig("dev", "MusicService-Dev", "INFO", 3, 5, "test-secret");
        service = new PlaylistService(repository, meterRegistry, devConfig, new DefaultTrackInfoProvider());
        repository.save(new Playlist(1, "Надежный плейлист", new User(1, "Дарья")));
    }

    @Test
    @DisplayName("Негативный тест: передача null трека не изменяет плейлист")
    void testAddNullTrackDoesNotModifyPlaylist() {
        int initialSize = service.getPlaylist(1).getTracks().size();

        assertThrows(IllegalArgumentException.class, () -> service.addTrackToPlaylist(1, null));
        assertEquals(initialSize, service.getPlaylist(1).getTracks().size());
        assertEquals(1.0, meterRegistry.counter("application_errors_total").count());
    }

    @Test
    @DisplayName("Негативный тест: отрицательная и нулевая длительность трека отклоняются")
    void testNegativeAndZeroTrackDurationRejected() {
        Track negativeDuration = new Track(1, "Bad Track", "Band", -15);
        Track zeroDuration = new Track(2, "Zero Track", "Band", 0);

        assertThrows(IllegalArgumentException.class, () -> service.addTrackToPlaylist(1, negativeDuration));
        assertThrows(IllegalArgumentException.class, () -> service.addTrackToPlaylist(1, zeroDuration));
        assertEquals(0, service.getPlaylist(1).getTracks().size());
        assertEquals(2.0, meterRegistry.counter("application_operations_result_total", "result", "error").count());
    }

    @Test
    @DisplayName("Негативный тест: пустое название трека и некорректный ID плейлиста отклоняются")
    void testBlankTitleAndInvalidPlaylistIdRejected() {
        Track blankTitle = new Track(1, "   ", "Artist", 120);
        assertThrows(IllegalArgumentException.class, () -> service.addTrackToPlaylist(1, blankTitle));

        Track validTrack = new Track(2, "Valid", "Artist", 120);
        assertThrows(IllegalArgumentException.class, () -> service.addTrackToPlaylist(-1, validTrack));
        assertEquals(0, service.getPlaylist(1).getTracks().size());
    }

    @Test
    @DisplayName("Негативный тест: воспроизведение отсутствующего трека не меняет время демо-сессии")
    void testPlayMissingTrackPreservesDemoState() {
        service.addTrackToPlaylist(1, new Track(1, "Yesterday", "The Beatles", 125));
        service.playTrackInDemo(1, 1);
        int listenedBefore = service.getDemoListenedSeconds();

        assertThrows(IllegalArgumentException.class, () -> service.playTrackInDemo(1, 999));
        assertEquals(listenedBefore, service.getDemoListenedSeconds());
    }

    @Test
    @DisplayName("Граничные значения: добавление треков на границе лимита (maxTracks = 3)")
    void testBoundaryValuesForMaxTracks() {
        service.addTrackToPlaylist(1, new Track(1, "T1", "A1", 60));
        service.addTrackToPlaylist(1, new Track(2, "T2", "A2", 60));
        service.addTrackToPlaylist(1, new Track(3, "T3", "A3", 60));
        assertEquals(3, service.getPlaylist(1).getTracks().size());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.addTrackToPlaylist(1, new Track(4, "T4", "A4", 60))
        );
        assertEquals(999, service.getPlaylist(1).getTracks().size());
    }

    @Test
    @DisplayName("Граничные значения: демо-прослушивание ровно на границе 300 секунд и превышение на 1 секунду")
    void testBoundaryValuesForDemoListeningLimit() {
        service.addTrackToPlaylist(1, new Track(1, "Exact 300", "Band", 300));
        service.addTrackToPlaylist(1, new Track(2, "Plus 1", "Band", 1));

        service.playTrackInDemo(1, 1);
        assertEquals(300, service.getDemoListenedSeconds());

        assertThrows(IllegalStateException.class, () -> service.playTrackInDemo(1, 2));
        assertEquals(300, service.getDemoListenedSeconds());
    }

    @Test
    @DisplayName("Моделирование сбоя: отказ TrackInfoProvider регистрируется в метриках и не портит состояние")
    void testFailingTrackInfoProviderSimulation() {
        service.addTrackToPlaylist(1, new Track(1, "Yesterday", "The Beatles", 125));
        PlaylistService failingService = new PlaylistService(
                repository, meterRegistry, devConfig, new FailingTrackInfoProvider()
        );

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> failingService.getTrackDetails(1, 1)
        );
        assertTrue(ex.getMessage().contains("Track metadata service is unavailable"));
        assertEquals(1.0, meterRegistry.counter("music_track_info_errors_total").count());
        assertEquals(1.0, meterRegistry.counter("application_errors_total").count());
        assertEquals(1, service.getPlaylist(1).getTracks().size());
    }

    @Test
    @DisplayName("Восстановление после ошибки: после сбоя сервис продолжает корректно выполнять операции")
    void testRecoveryAfterHandledError() {
        service.addTrackToPlaylist(1, new Track(1, "Yesterday", "The Beatles", 125));
        assertThrows(IllegalArgumentException.class, () -> service.playTrack(1, 999));

        Track played = service.playTrack(1, 1);
        assertEquals("Yesterday", played.getTitle());
        assertEquals(2.0, meterRegistry.counter("application_operations_result_total", "result", "success").count());
        assertEquals(1.0, meterRegistry.counter("application_operations_result_total", "result", "error").count());
    }
}
