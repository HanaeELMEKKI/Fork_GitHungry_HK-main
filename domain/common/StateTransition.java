package domain.common;

import java.time.Instant;
import java.util.UUID;

public record StateTransition(UUID eventId, Instant occurredAt, String fromState, String toState) {

    public static StateTransition create(String fromState, String toState) {
        return new StateTransition(UUID.randomUUID(), Instant.now(), fromState, toState);
    }
}
