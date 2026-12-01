package by.ipprpo.musicservice;

import by.ipprpo.musicservice.model.Playlist;
import by.ipprpo.musicservice.model.Track;
import by.ipprpo.musicservice.model.User;
import by.ipprpo.musicservice.repository.InMemoryPlaylistRepository;
import by.ipprpo.musicservice.repository.PlaylistRepository;
import by.ipprpo.musicservice.service.PlaylistService;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MetricsPlaylistServiceTest {

    private PlaylistRepository repository;
    private PrometheusMeterRegistry meterRegistry;
    private PlaylistService service;

    @BeforeEach
    void setUp() {
        repository = new InMemoryPlaylistRepository();
        meterRegistry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        service = new PlaylistService(repository, meterRegistry);

        User user = new User(1, "Дарья");
        Playlist playlist = new Playlist(1, "Избранное", user);
        repository.save(playlist);
    }

    @Test
    @DisplayName("Метрики увеличиваются при успешном добавлении и воспроизведении трека")
    void testMetricsUpdatedOnSuccessOperations() {
        Track track = new Track(1, "Yesterday", "The Beatles", 125);
        service.addTrackToPlaylist(1, track);
        Track played = service.playTrack(1, 1);

        assertEquals("Yesterday", played.getTitle());
        assertEquals(2.0, meterRegistry.counter("application_operations_total").count());
        assertEquals(2.0, meterRegistry.counter("application_operations_success_total").count());
        assertEquals(0.0, meterRegistry.counter("application_operations_error_total").count());
        assertEquals(1.0, meterRegistry.counter("music_track_plays_total").count());
        assertEquals(1.0, meterRegistry.counter("music_track_plays_success_total").count());
        assertEquals(0.0, meterRegistry.counter("music_track_plays_unavailable_total").count());
    }

    @Test
    @DisplayName("Метрика ошибок и недоступных треков увеличивается при попытке воспроизвести отсутствующий трек")
    void testMetricsUpdatedOnUnavailableTrack() {
        assertThrows(IllegalArgumentException.class, () -> service.playTrack(1, 999));

        assertEquals(1.0, meterRegistry.counter("application_operations_total").count());
        assertEquals(0.0, meterRegistry.counter("application_operations_success_total").count());
        assertEquals(1.0, meterRegistry.counter("application_operations_error_total").count());
        assertEquals(1.0, meterRegistry.counter("music_track_plays_total").count());
        assertEquals(0.0, meterRegistry.counter("music_track_plays_success_total").count());
        assertEquals(1.0, meterRegistry.counter("music_track_plays_unavailable_total").count());
    }

    @Test
    @DisplayName("Prometheus scrape содержит зарегистрированные метрики приложения")
    void testPrometheusScrapeContainsMetrics() {
        service.addTrackToPlaylist(1, new Track(1, "Bohemian Rhapsody", "Queen", 354));
        service.playTrack(1, 1);

        String scrapeOutput = meterRegistry.scrape();
        assertTrue(scrapeOutput.contains("application_operations_total"));
        assertTrue(scrapeOutput.contains("application_operations_success_total"));
        assertTrue(scrapeOutput.contains("music_track_plays_total"));
        assertTrue(scrapeOutput.contains("music_track_plays_success_total"));
    }
}
