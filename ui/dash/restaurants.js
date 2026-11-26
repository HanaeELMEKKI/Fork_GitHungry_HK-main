(async function () {
    const page = window.GitHungryPage;
    if (!await page.requireSession("customer")) return;
    try {
        const result = await window.GitHungryApi.get("/api/restaurants");
        if (!Array.isArray(result.restaurants)) throw new Error("The server returned an invalid restaurant list.");
        const cards = result.restaurants.map(function (restaurant) {
            const card = page.element("article", "restaurant-card");
            const cover = page.element("div", "card-cover");
            if (restaurant.name === "Boustan") {
                const photo = page.element("img", "cover-img");
                photo.src = "Images/boustan-photo.jpg";
                photo.alt = "Boustan";
                const logo = page.element("div", "card-logo");
                const image = page.element("img");
                image.src = "Images/boustan-logo.png";
                image.alt = "Boustan logo";
                logo.appendChild(image);
                cover.append(photo, logo);
            } else {
                cover.classList.add("neutral-cover");
                cover.textContent = restaurant.name;
            }
            const body = page.element("div", "card-body");
            const actions = page.element("div", "card-actions");
            const link = page.element("a", "view-btn", "View menu");
            link.href = "menus.html?restaurant-name=" + encodeURIComponent(restaurant.name);
            actions.append(page.element("span", "badge badge-" + restaurant.status, restaurant.status), link);
            body.append(page.element("h3", "", restaurant.name), actions);
            card.append(cover, body);
            return card;
        });
        document.querySelector(".restaurant-grid").replaceChildren(...cards);
        page.message(cards.length ? "" : "There are no open restaurants right now.");
    } catch (failure) {
        page.error("BROWSE_RESTAURANTS", failure);
    }
})();
