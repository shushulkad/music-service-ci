package by.ipprpo.musicservice.service;

import by.ipprpo.musicservice.model.Track;

/**
 * Провайдер расширенной информации о треке (внешняя зависимость для ЛР №9).
 */
public interface TrackInfoProvider {
    String getTrackInfo(Track track);
}
