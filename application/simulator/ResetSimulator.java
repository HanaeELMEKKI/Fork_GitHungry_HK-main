package application.simulator;

import application.security.AuthorizationResult;
import application.security.PermissionService;
import domain.reg.Action;
import technicalservices.persistence.Database;

import java.util.Objects;

// Operator command that restores the initial state, so every demo starts from the same accounts,
// restaurants and menus, with no orders or queued work left over.
public final class ResetSimulator {

    private final PermissionService permissions;
    private final Database database;

    public ResetSimulator(PermissionService permissions, Database database) {
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.database = Objects.requireNonNull(database, "database");
    }

    public static ResetSimulator shared() {
        return new ResetSimulator(PermissionService.shared(), Database.getInstance());
    }

    // The refusal when the caller may not reset, otherwise null once the reset is done
    public AuthorizationResult reset(String email) {
        AuthorizationResult result = permissions.authorize(email, Action.RESET_SYSTEM, null);
        if (!result.allowed()) return result;
        database.reset();
        return null;
    }
}
