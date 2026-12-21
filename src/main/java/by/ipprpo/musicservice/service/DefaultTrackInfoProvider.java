package by.ipprpo.musicservice.service;

import by.ipprpo.musicservice.model.Track;

/**
 * Штатная реализация провайдера информации о треке.
 */
public class DefaultTrackInfoProvider implements TrackInfoProvider {
    @Override
    public String getTrackInfo(Track track) {
        if (track == null) {
            throw new IllegalArgumentException("Трек не может быть null!");
        }
        return String.format("%s - %s (%d sec)", track.getArtist(), track.getTitle(), track.getDurationSeconds());
    }
}
