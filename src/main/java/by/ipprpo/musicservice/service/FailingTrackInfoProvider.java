package by.ipprpo.musicservice.service;

import by.ipprpo.musicservice.model.Track;

/**
 * Тестовая реализация для моделирования отказа внешней зависимости получения информации о треке.
 */
public class FailingTrackInfoProvider implements TrackInfoProvider {
    @Override
    public String getTrackInfo(Track track) {
        throw new IllegalStateException("Track metadata service is unavailable");
    }
}
