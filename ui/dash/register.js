// Grab elements from the HTML 
const form = document.getElementById("register-form");
const password = document.getElementById("password");
const toggle = document.getElementById("toggle");
const eyeOpen = document.getElementById("eye-open");
const eyeClosed = document.getElementById("eye-closed");
const role = document.getElementById("role");
const restaurantField = document.getElementById("restaurant-field");
const error = document.getElementById("error");

// Sent as-is; the server does all validation
const FIELDS = ["role", "restaurant-name", "first-name", "last-name", "email", "password", "confirm"];
let submitting = false;

// Show/hide password
toggle.addEventListener("click", function() {
    if (password.type === "password") {
        password.type = "text"; // Show letters
        eyeOpen.hidden = true;
        eyeClosed.hidden = false; // Show slashed eye
    } else {
        password.type = "password"; // Hide them again
        eyeOpen.hidden = false; // Show open eye
        eyeClosed.hidden = true;
    }
});

// Show each message on its own line, or hide the box when there are none
function showErrors(messages) {
    error.replaceChildren();
    messages.forEach(function (message, i) {
        if (i > 0) {
            error.appendChild(document.createElement("br"));
        }
        error.appendChild(document.createTextNode(message));
    });
    error.hidden = (messages.length === 0);
}

// Stop page from reloading and send the form to the server instead
form.addEventListener("submit", async function (event) {
    event.preventDefault();
    if (submitting) {
        return; // Ignore a second submit while one is in flight
    }
    submitting = true;

    const body = new URLSearchParams();
    FIELDS.forEach(function (id) {
        body.append(id, document.getElementById(id).value);
    });

    const submit = form.querySelector('button[type="submit"]');
    const success = document.getElementById("register-success");
    submit.disabled = true;
    success.hidden = true;
    window.GitHungryConsole?.logCommand("REGISTER");
    try {
        await window.GitHungryApi.post("/api/register", body);
        window.GitHungryConsole?.logSuccess("REGISTER", "Account created");
        showErrors([]);
        success.hidden = false;
        password.value = "";
        document.getElementById("confirm").value = "";
    } catch (failure) {
        window.GitHungryConsole?.logError("REGISTER", failure.message);
        showErrors([failure.message]);
    } finally {
        submitting = false;
        submit.disabled = false;
    }
});

// Show the restaurant name box only when role is "Restaurant"
role.addEventListener("change", function () {
    restaurantField.hidden = (role.value !== "restaurant");
})
