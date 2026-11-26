package domain.common;

/** Geographic position owned by an existing domain entity, never by the map UI. */
public record Location(double latitude, double longitude) {
    public Location {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                || latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("Location coordinates are invalid.");
        }
    }
}
