package technicalservices.config;

import domain.common.Location;

import java.util.Locale;
import java.util.Map;

/** Immutable seed configuration; customer delivery addresses are not part of the account model. */
public record CustomerLocations(Map<String, Location> byEmail) {
    public CustomerLocations {
        byEmail = Map.copyOf(byEmail);
    }

    /** Returns the configured location, or null for an unseeded customer. */
    public Location findByEmail(String email) {
        return email == null ? null : byEmail.get(email.strip().toLowerCase(Locale.ROOT));
    }
}
