// Output console shared by every page (R-DASH-06). Pages call these methods with real results;
// this component only displays them. Optional metadata: { orderId, restaurantId, eventId }. Do not pass credentials.
// Entries are kept for the browser tab, so the log continues from page to page until a Reset.
(function () {
    const MAX_ENTRIES = 100;
    const STORAGE_KEY = "githungry-console";

    function text(value) {
        if (typeof value === "string" || typeof value === "number") {
            return String(value);
        }
        return "";
    }

    // The tab's saved entries; empty when storage is unavailable or holds something unexpected
    function saved() {
        try {
            const entries = JSON.parse(window.sessionStorage.getItem(STORAGE_KEY) || "[]");
            return Array.isArray(entries) ? entries.filter(function (entry) {
                return entry && typeof entry.type === "string" && typeof entry.content === "string";
            }) : [];
        } catch (error) {
            return [];
        }
    }

    function save(entries) {
        try {
            window.sessionStorage.setItem(STORAGE_KEY, JSON.stringify(entries.slice(-MAX_ENTRIES)));
        } catch (error) {
            // Without storage the console still works, it just starts empty on the next page
        }
    }

    function show(entry) {
        const output = document.getElementById("output-console");
        if (!output) return;
        const item = document.createElement("li");
        item.className = "console-" + entry.type.toLowerCase();
        item.textContent = entry.content;
        output.appendChild(item);
        while (output.children.length > MAX_ENTRIES) {
            output.removeChild(output.firstElementChild);
        }
        output.scrollTop = output.scrollHeight;
    }

    function append(type, action, message, metadata) {
        const now = new Date();
        const timestamp = [now.getHours(), now.getMinutes(), now.getSeconds()]
            .map(function (part) { return String(part).padStart(2, "0"); }).join(":");
        let content = "[" + timestamp + "] " + type + ": " + text(action);
        if (text(message)) content += " - " + text(message);

        const ids = [];
        if (metadata) {
            // Only these explicitly supported fields are displayed, never a whole response object.
            if (text(metadata.orderId)) ids.push("Order ID: " + text(metadata.orderId));
            if (text(metadata.restaurantId)) ids.push("Restaurant ID: " + text(metadata.restaurantId));
            if (text(metadata.eventId)) ids.push("Event ID: " + text(metadata.eventId));
        }
        if (ids.length) content += " (" + ids.join(", ") + ")";

        const entry = { type: type, content: content };
        save(saved().concat([entry]));
        show(entry);
    }

    function clear() {
        save([]);
        const output = document.getElementById("output-console");
        while (output && output.children.length) {
            output.removeChild(output.firstElementChild);
        }
    }

    saved().forEach(show);

    window.GitHungryConsole = {
        logCommand: function (action, details, metadata) {
            append("COMMAND", action, details, metadata);
        },
        logSuccess: function (action, message, metadata) {
            // A reset starts the simulator over, so the log starts over with it
            if (action === "RESET") clear();
            append("SUCCESS", action, message, metadata);
        },
        logError: function (action, message, metadata) {
            append("ERROR", action, message, metadata);
        },
        clear: clear
    };
})();
