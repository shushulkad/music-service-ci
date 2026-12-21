package by.ipprpo.musicservice.service;

import by.ipprpo.musicservice.config.ApplicationConfig;
import by.ipprpo.musicservice.model.Playlist;
import by.ipprpo.musicservice.model.Track;
import by.ipprpo.musicservice.model.User;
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
    private final ApplicationConfig config;
    private final TrackInfoProvider trackInfoProvider;

    private final Counter operationsTotal;
    private final Counter operationsSuccessTotal;
    private final Counter operationsErrorTotal;
    private final Counter applicationErrorsTotal;
    private final Counter operationsResultSuccessTotal;
    private final Counter operationsResultErrorTotal;
    private final Timer operationDuration;

    private final Counter trackPlaysTotal;
    private final Counter trackPlaysSuccessTotal;
    private final Counter trackPlaysUnavailableTotal;
    private final Counter trackInfoErrorsTotal;

    private int demoListenedSeconds = 0;

    public PlaylistService(PlaylistRepository repository) {
        this(repository, new SimpleMeterRegistry(), ApplicationConfig.defaultTestConfig(),
                new DefaultTrackInfoProvider());
    }

    public PlaylistService(PlaylistRepository repository, MeterRegistry meterRegistry) {
        this(repository, meterRegistry, ApplicationConfig.defaultTestConfig(), new DefaultTrackInfoProvider());
    }

    public PlaylistService(PlaylistRepository repository, ApplicationConfig config) {
        this(repository, new SimpleMeterRegistry(), config, new DefaultTrackInfoProvider());
    }

    public PlaylistService(
            PlaylistRepository repository,
            MeterRegistry meterRegistry,
            ApplicationConfig config) {
        this(repository, meterRegistry, config, new DefaultTrackInfoProvider());
    }

    public PlaylistService(
            PlaylistRepository repository,
            MeterRegistry meterRegistry,
            ApplicationConfig config,
            TrackInfoProvider trackInfoProvider) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;
        this.config = config;
        this.trackInfoProvider = trackInfoProvider;

        this.operationsTotal = Counter.builder("application_operations_total")
                .description("Общее количество операций музыкального сервиса")
                .register(meterRegistry);
        this.operationsSuccessTotal = Counter.builder("application_operations_success_total")
                .description("Количество успешных операций музыкального сервиса")
                .register(meterRegistry);
        this.operationsErrorTotal = Counter.builder("application_operations_error_total")
                .description("Количество ошибочных операций музыкального сервиса")
                .register(meterRegistry);
        this.applicationErrorsTotal = Counter.builder("application_errors_total")
                .description("Общее количество зарегистрированных ошибок приложения")
                .register(meterRegistry);
        this.operationsResultSuccessTotal = Counter.builder("application_operations_result_total")
                .tag("result", "success")
                .description("Операции с результатом success")
                .register(meterRegistry);
        this.operationsResultErrorTotal = Counter.builder("application_operations_result_total")
                .tag("result", "error")
                .description("Операции с результатом error")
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
        this.trackInfoErrorsTotal = Counter.builder("music_track_info_errors_total")
                .description("Количество ошибок при получении информации о треке")
                .register(meterRegistry);
    }

    public void addTrackToPlaylist(int playlistId, Track track) {
        Timer.Sample sample = Timer.start(meterRegistry);
        operationsTotal.increment();
        LOGGER.info("Starting addTrackToPlaylist: playlistId={}", playlistId);
        try {
            validateTrackInput(playlistId, track);

            Playlist playlist = repository.findById(playlistId);
            if (playlist == null) {
                LOGGER.error("Failed to add track {}: playlist {} not found", track.getId(), playlistId);
                throw new IllegalArgumentException("Ошибка: Плейлист с ID " + playlistId + " не найден!");
            }

            if (playlist.getTracks().size() >= config.getMaxTracksPerPlaylist()) {
                LOGGER.warn("Playlist {} reached max tracks limit ({}) in environment '{}'",
                        playlistId, config.getMaxTracksPerPlaylist(), config.getEnvironment());
                throw new IllegalArgumentException(
                        "Превышен лимит треков в плейлисте (" + config.getMaxTracksPerPlaylist()
                                + ") для окружения '" + config.getEnvironment() + "'!"
                );
            }

            for (Track existing : playlist.getTracks()) {
                if (existing.equals(track)) {
                    LOGGER.warn("Track '{}' is already in playlist {}", track.getTitle(), playlistId);
                    throw new IllegalArgumentException(
                            "Композиция '" + track.getTitle()
                                    + "' исполнителя '" + track.getArtist() + "' уже есть в плейлисте!"
                    );
                }
            }

            playlist.addTrack(track);
            repository.save(playlist);
            recordSuccess();

            int trackCount = playlist.getTracks().size();
            LOGGER.info("Track '{}' added to playlist {}; total tracks: {}/{}",
                    track.getTitle(), playlistId, trackCount, config.getMaxTracksPerPlaylist());
            if (trackCount < RECOMMENDED_MIN_TRACKS) {
                LOGGER.warn("Playlist {} has {} track(s); recommended minimum is {}",
                        playlistId, trackCount, RECOMMENDED_MIN_TRACKS);
            }
        } catch (RuntimeException ex) {
            recordError();
            throw ex;
        } finally {
            sample.stop(operationDuration);
        }
    }

    public Track playTrack(int playlistId, int trackId) {
        Timer.Sample sample = Timer.start(meterRegistry);
        operationsTotal.increment();
        trackPlaysTotal.increment();
        LOGGER.info("Starting playTrack: playlistId={}, trackId={}", playlistId, trackId);
        try {
            validateIds(playlistId, trackId);
            Track target = findPlayableTrack(playlistId, trackId);
            recordSuccess();
            trackPlaysSuccessTotal.increment();
            LOGGER.info("Playing track completed: {} - {} ({} sec)",
                    target.getArtist(), target.getTitle(), target.getDurationSeconds());
            return target;
        } catch (RuntimeException ex) {
            recordError();
            throw ex;
        } finally {
            sample.stop(operationDuration);
        }
    }

    /**
     * Воспроизведение трека в демонстрационном режиме с проверкой лимита времени из конфигурации.
     */
    public Track playTrackInDemo(int playlistId, int trackId) {
        Timer.Sample sample = Timer.start(meterRegistry);
        operationsTotal.increment();
        trackPlaysTotal.increment();
        LOGGER.info("Starting playTrackInDemo: playlistId={}, trackId={}", playlistId, trackId);
        try {
            validateIds(playlistId, trackId);
            Track target = findPlayableTrack(playlistId, trackId);
            int limitSeconds = config.getDemoMaxListeningSeconds();
            int projectedSeconds = demoListenedSeconds + target.getDurationSeconds();

            if (projectedSeconds > limitSeconds) {
                LOGGER.warn(
                        "Demo listening limit exceeded in env '{}': current={}s, track={}s, limit={}s",
                        config.getEnvironment(), demoListenedSeconds, target.getDurationSeconds(), limitSeconds
                );
                trackPlaysUnavailableTotal.increment();
                throw new IllegalStateException(
                        "Превышен лимит демонстрационного прослушивания ("
                                + config.getDemoMaxListeningMinutes() + " мин / " + limitSeconds
                                + " сек) для окружения '" + config.getEnvironment() + "'!"
                );
            }

            demoListenedSeconds = projectedSeconds;
            recordSuccess();
            trackPlaysSuccessTotal.increment();
            LOGGER.info("Demo playback: {} - {} ({} sec). Total demo listened: {}/{} sec",
                    target.getArtist(), target.getTitle(), target.getDurationSeconds(),
                    demoListenedSeconds, limitSeconds);
            return target;
        } catch (RuntimeException ex) {
            recordError();
            throw ex;
        } finally {
            sample.stop(operationDuration);
        }
    }

    /**
     * Получение информации о треке через внешнюю зависимость TrackInfoProvider.
     */
    public String getTrackDetails(int playlistId, int trackId) {
        Timer.Sample sample = Timer.start(meterRegistry);
        operationsTotal.increment();
        LOGGER.info("Fetching track details: playlistId={}, trackId={}", playlistId, trackId);
        try {
            validateIds(playlistId, trackId);
            Track target = findTrackById(playlistId, trackId);
            String info;
            try {
                info = trackInfoProvider.getTrackInfo(target);
            } catch (RuntimeException providerEx) {
                trackInfoErrorsTotal.increment();
                LOGGER.error("External TrackInfoProvider failed for track {}: {}",
                        trackId, providerEx.getMessage());
                throw new IllegalStateException(
                        "Не удалось получить информацию о треке " + trackId + ": " + providerEx.getMessage(),
                        providerEx
                );
            }
            recordSuccess();
            LOGGER.info("Track details retrieved successfully: {}", info);
            return info;
        } catch (RuntimeException ex) {
            recordError();
            throw ex;
        } finally {
            sample.stop(operationDuration);
        }
    }

    /**
     * Тестовая операция изменения настроек учетной записи с проверкой секретного токена.
     */
    public void updateUserAccountSettings(
            User user,
            String newName,
            String newQuality,
            String providedSecretToken) {
        Timer.Sample sample = Timer.start(meterRegistry);
        operationsTotal.increment();
        try {
            if (user == null) {
                throw new IllegalArgumentException("Пользователь не может быть null!");
            }
            if (!config.hasAccountSecret()) {
                LOGGER.error("Account settings update rejected for user {}: secret token is not configured",
                        user.getId());
                throw new SecurityException("Секретный токен учетной записи не настроен в окружении!");
            }
            if (!config.verifyAccountSecret(providedSecretToken)) {
                LOGGER.warn("Unauthorized attempt to update account settings for user ID {}", user.getId());
                throw new SecurityException("Неверный секретный токен доступа к настройкам учетной записи!");
            }

            if (newName != null && !newName.isBlank()) {
                user.setName(newName.trim());
            }
            if (newQuality != null && !newQuality.isBlank()) {
                user.setQualityPreference(newQuality.trim().toUpperCase());
            }

            recordSuccess();
            LOGGER.info(
                    "Account settings updated for user ID {} in env '{}': name='{}', quality='{}' [secret verified]",
                    user.getId(), config.getEnvironment(), user.getName(), user.getQualityPreference()
            );
        } catch (RuntimeException ex) {
            recordError();
            throw ex;
        } finally {
            sample.stop(operationDuration);
        }
    }

    private void validateTrackInput(int playlistId, Track track) {
        if (playlistId <= 0) {
            LOGGER.warn("Invalid playlistId: {}", playlistId);
            throw new IllegalArgumentException("ID плейлиста должен быть положительным числом!");
        }
        if (track == null) {
            LOGGER.warn("Invalid track input: track is null");
            throw new IllegalArgumentException("Трек не может быть null!");
        }
        if (track.getId() <= 0) {
            LOGGER.warn("Invalid track ID: {}", track.getId());
            throw new IllegalArgumentException("ID трека должен быть положительным числом!");
        }
        if (track.getTitle() == null || track.getTitle().isBlank()) {
            LOGGER.warn("Invalid track title for track ID {}", track.getId());
            throw new IllegalArgumentException("Название трека не может быть пустым!");
        }
        if (track.getArtist() == null || track.getArtist().isBlank()) {
            LOGGER.warn("Invalid track artist for track ID {}", track.getId());
            throw new IllegalArgumentException("Исполнитель трека не может быть пустым!");
        }
        if (track.getDurationSeconds() <= 0) {
            LOGGER.warn("Invalid track duration ({} sec) for track ID {}",
                    track.getDurationSeconds(), track.getId());
            throw new IllegalArgumentException(
                    "Длительность трека должна быть положительной (> 0 сек), получено: "
                            + track.getDurationSeconds()
            );
        }
    }

    private void validateIds(int playlistId, int trackId) {
        if (playlistId <= 0) {
            LOGGER.warn("Invalid playlistId: {}", playlistId);
            throw new IllegalArgumentException("ID плейлиста должен быть положительным числом!");
        }
        if (trackId <= 0) {
            LOGGER.warn("Invalid trackId: {}", trackId);
            trackPlaysUnavailableTotal.increment();
            throw new IllegalArgumentException("ID трека должен быть положительным числом!");
        }
    }

    private Track findTrackById(int playlistId, int trackId) {
        Playlist playlist = repository.findById(playlistId);
        if (playlist == null) {
            LOGGER.error("Playlist {} not found while looking for track {}", playlistId, trackId);
            throw new IllegalArgumentException("Ошибка: Плейлист с ID " + playlistId + " не найден!");
        }
        for (Track track : playlist.getTracks()) {
            if (track.getId() == trackId) {
                return track;
            }
        }
        LOGGER.warn("Track {} not found in playlist {}", trackId, playlistId);
        throw new IllegalArgumentException("Трек с ID " + trackId + " не найден в плейлисте " + playlistId + "!");
    }

    private Track findPlayableTrack(int playlistId, int trackId) {
        Playlist playlist = repository.findById(playlistId);
        if (playlist == null) {
            LOGGER.error("Failed to play track {}: playlist {} not found", trackId, playlistId);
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
            LOGGER.warn("Track {} is unavailable in playlist {}", trackId, playlistId);
            trackPlaysUnavailableTotal.increment();
            throw new IllegalArgumentException(
                    "Трек с ID " + trackId + " недоступен в плейлисте " + playlistId + "!"
            );
        }
        return target;
    }

    private void recordSuccess() {
        operationsSuccessTotal.increment();
        operationsResultSuccessTotal.increment();
    }

    private void recordError() {
        operationsErrorTotal.increment();
        applicationErrorsTotal.increment();
        operationsResultErrorTotal.increment();
    }

    public int getDemoListenedSeconds() {
        return demoListenedSeconds;
    }

    public void resetDemoSession() {
        demoListenedSeconds = 0;
    }

    public Playlist getPlaylist(int playlistId) {
        return repository.findById(playlistId);
    }

    public ApplicationConfig getConfig() {
        return config;
    }
}
