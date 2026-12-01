package by.ipprpo.musicservice.service;

import by.ipprpo.musicservice.model.Playlist;
import by.ipprpo.musicservice.model.Track;
import by.ipprpo.musicservice.repository.PlaylistRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PlaylistService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PlaylistService.class);
    private static final int RECOMMENDED_MIN_TRACKS = 2;

    private final PlaylistRepository repository;
    private final MeterRegistry meterRegistry;

    private final Counter operationsTotal;
    private final Counter operationsSuccessTotal;
    private final Counter operationsErrorTotal;
    private final Timer operationDuration;

    private final Counter trackPlaysTotal;
    private final Counter trackPlaysSuccessTotal;
    private final Counter trackPlaysUnavailableTotal;

    public PlaylistService(PlaylistRepository repository) {
        this(repository, new SimpleMeterRegistry());
    }

    public PlaylistService(PlaylistRepository repository, MeterRegistry meterRegistry) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;

        this.operationsTotal = Counter.builder("application_operations_total")
                .description("Общее количество операций музыкального сервиса")
                .register(meterRegistry);
        this.operationsSuccessTotal = Counter.builder("application_operations_success_total")
                .description("Количество успешных операций музыкального сервиса")
                .register(meterRegistry);
        this.operationsErrorTotal = Counter.builder("application_operations_error_total")
                .description("Количество ошибочных операций музыкального сервиса")
                .register(meterRegistry);
        this.operationDuration = Timer.builder("application_operation_duration_seconds")
                .description("Длительность выполнения операций музыкального сервиса")
                .register(meterRegistry);

        this.trackPlaysTotal = Counter.builder("music_track_plays_total")
                .description("Общее количество попыток воспроизведения треков")
                .register(meterRegistry);
        this.trackPlaysSuccessTotal = Counter.builder("music_track_plays_success_total")
                .description("Количество успешных воспроизведений треков")
                .register(meterRegistry);
        this.trackPlaysUnavailableTotal = Counter.builder("music_track_plays_unavailable_total")
                .description("Количество попыток воспроизвести недоступный трек")
                .register(meterRegistry);
    }

    public void addTrackToPlaylist(int playlistId, Track track) {
        Timer.Sample sample = Timer.start(meterRegistry);
        operationsTotal.increment();
        try {
            Playlist playlist = repository.findById(playlistId);
            if (playlist == null) {
                LOGGER.error("Не удалось добавить трек {}: плейлист {} не найден", track.getId(), playlistId);
                throw new IllegalArgumentException("Ошибка: Плейлист с ID " + playlistId + " не найден!");
            }

            for (Track existing : playlist.getTracks()) {
                if (existing.equals(track)) {
                    LOGGER.warn("Трек «{}» уже есть в плейлисте {}", track.getTitle(), playlistId);
                    throw new IllegalArgumentException(
                            "Композиция '" + track.getTitle()
                            + "' исполнителя '" + track.getArtist() + "' уже есть в плейлисте!"
                    );
                }
            }

            playlist.addTrack(track);
            repository.save(playlist);
            operationsSuccessTotal.increment();

            int trackCount = playlist.getTracks().size();
            LOGGER.info("Трек «{}» добавлен в плейлист {}; всего треков: {}",
                    track.getTitle(), playlistId, trackCount);
            if (trackCount < RECOMMENDED_MIN_TRACKS) {
                LOGGER.warn("В плейлисте {} пока {} трек(ов); рекомендуемый минимум — {}",
                        playlistId, trackCount, RECOMMENDED_MIN_TRACKS);
            }
        } catch (RuntimeException ex) {
            operationsErrorTotal.increment();
            throw ex;
        } finally {
            sample.stop(operationDuration);
        }
    }

    public Track playTrack(int playlistId, int trackId) {
        Timer.Sample sample = Timer.start(meterRegistry);
        operationsTotal.increment();
        trackPlaysTotal.increment();
        try {
            Playlist playlist = repository.findById(playlistId);
            if (playlist == null) {
                LOGGER.error("Не удалось воспроизвести трек {}: плейлист {} не найден", trackId, playlistId);
                trackPlaysUnavailableTotal.increment();
                throw new IllegalArgumentException("Ошибка: Плейлист с ID " + playlistId + " не найден!");
            }

            Track target = null;
            for (Track track : playlist.getTracks()) {
                if (track.getId() == trackId) {
                    target = track;
                    break;
                }
            }

            if (target == null || target.getDurationSeconds() <= 0) {
                LOGGER.warn("Трек {} недоступен для воспроизведения в плейлисте {}", trackId, playlistId);
                trackPlaysUnavailableTotal.increment();
                throw new IllegalArgumentException(
                        "Трек с ID " + trackId + " недоступен в плейлисте " + playlistId + "!"
                );
            }

            operationsSuccessTotal.increment();
            trackPlaysSuccessTotal.increment();
            LOGGER.info("Воспроизведение трека: {} — {} ({} сек.)",
                    target.getArtist(), target.getTitle(), target.getDurationSeconds());
            return target;
        } catch (RuntimeException ex) {
            operationsErrorTotal.increment();
            throw ex;
        } finally {
            sample.stop(operationDuration);
        }
    }

    public Playlist getPlaylist(int playlistId) {
        return repository.findById(playlistId);
    }
}
