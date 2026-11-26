package technicalservices.web;

import domain.reg.FieldError;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Checks that a registration request carries exactly one role.
class RegistrationControllerTest {

    private static final String DETAILS =
            "first-name=Ada&last-name=Lovelace&email=ada%40example.com&password=correct-horse&confirm=correct-horse";

    @Test
    void oneValidRoleIsAccepted() {
        List<FieldError> errors = RegistrationController.registerForm("role=customer&" + DETAILS);
        assertEquals(List.of(), errors);
    }

    @Test
    void missingRoleIsRejectedOnRole() {
        List<FieldError> errors = RegistrationController.registerForm(DETAILS);
        assertSingleRoleError(errors);
    }

    @Test
    void twoRolesAreRejectedOnRole() {
        List<FieldError> errors = RegistrationController.registerForm("role=customer&role=courier&" + DETAILS);
        assertSingleRoleError(errors);
        assertTrue(errors.get(0).message().contains("exactly one role"), errors.toString());
    }

    private static void assertSingleRoleError(List<FieldError> errors) {
        assertEquals(1, errors.size(), errors.toString());
        assertEquals("role", errors.get(0).field(), errors.toString());
    }
}
