// Grab elements from HTML
const form = document.getElementById("login-form");
const password = document.getElementById("password");
const toggle = document.getElementById("toggle");
const eyeOpen = document.getElementById("eye-open");
const eyeClosed = document.getElementById("eye-closed");

// Show/Hide password 
toggle.addEventListener("click", function (){
    if (password.type === "password"){
        password.type = "text"; // Show letters
        eyeOpen.hidden = true;
        eyeClosed.hidden = false; // Show slashed eye
    } else {
        password.type ="password"; // Hide them again
        eyeOpen.hidden = false; // Show open eye
        eyeClosed.hidden = true;
    }
});

// Send credentials to the existing session-based login endpoint.
let submitting = false;
form.addEventListener("submit", async function (event) {
    event.preventDefault();
    if (submitting) return;
    submitting = true;
    const submit = form.querySelector('button[type="submit"]');
    const error = document.getElementById("error");
    const success = document.getElementById("login-success");
    submit.disabled = true;
    error.hidden = true;
    success.hidden = true;
    window.GitHungryConsole?.logCommand("LOGIN");
    try {
        const result = await window.GitHungryApi.post("/api/login", {
            identifier: document.getElementById("identifier").value,
            password: password.value
        });
        if (!result.user || typeof result.user.role !== "string") throw new Error("The server returned an invalid login response.");
        password.value = "";
        window.GitHungryConsole?.logSuccess("LOGIN", "Logged in as " + result.user.role);
        if (result.user.role === "customer") window.location.assign("restaurants.html");
        else if (result.user.role === "restaurant") window.location.assign("restaurant-orders.html");
        else if (result.user.role === "courier") window.location.assign("courier.html");
        else if (result.user.role === "operator") window.location.assign("operator.html");
        else {
            throw new Error("The server returned an unsupported role.");
        }
    } catch (failure) {
        window.GitHungryConsole?.logError("LOGIN", failure.message);
        error.textContent = failure.message;
        error.hidden = false;
    } finally {
        submitting = false;
        submit.disabled = false;
    }
});
