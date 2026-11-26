package application.security;

// Application categories only; Task.25 can map these to HTTP responses.
public record AuthorizationResult(Status status, String reason) {

    public enum Status {
        ALLOWED,
        UNAUTHENTICATED,
        FORBIDDEN,
        NOT_FOUND_OR_INACCESSIBLE,
        INVALID_REQUEST
    }

    public boolean allowed() {
        return status == Status.ALLOWED;
    }
}
