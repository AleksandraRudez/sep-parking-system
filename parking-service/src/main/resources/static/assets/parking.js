const form = document.querySelector("#startParkingForm");

if (form) {
    const zone = form.querySelector("#zoneCode");
    const duration = form.querySelector("#durationMinutes");
    const estimate = form.querySelector("#priceEstimate");
    const submit = form.querySelector("#submitParking");
    let requestNumber = 0;

    async function updateEstimate() {
        const currentRequest = ++requestNumber;
        const minutes = Number(duration.value);
        const maximum = Number(zone.selectedOptions[0].dataset.maxDuration);
        if (!Number.isInteger(minutes) || minutes < 15 || minutes > maximum) {
            estimate.textContent = `Trajanje mora biti između 15 i ${maximum} minuta za izabranu zonu.`;
            submit.disabled = true;
            return;
        }
        // Isto pravilo proverava i server (ParkingPricing)
        if (minutes % 15 !== 0) {
            estimate.textContent = "Trajanje mora biti u koracima od 15 minuta (15, 30, 45, ...).";
            submit.disabled = true;
            return;
        }

        submit.disabled = true;
        estimate.textContent = "Računanje cene...";
        const query = new URLSearchParams({ zoneCode: zone.value, durationMinutes: String(minutes) });
        try {
            const response = await fetch(`/api/parking/quote?${query}`, { headers: { Accept: "application/json" } });
            if (!response.ok) {
                throw new Error("Cena trenutno nije dostupna.");
            }
            const quote = await response.json();
            if (currentRequest === requestNumber) {
                estimate.textContent = `Cena za ${minutes} min: ${quote.amount} ${quote.currency}`;
                submit.disabled = false;
            }
        } catch (error) {
            if (currentRequest === requestNumber) {
                estimate.textContent = error.message;
            }
        }
    }

    zone.addEventListener("change", updateEstimate);
    duration.addEventListener("input", updateEstimate);
    updateEstimate();
}

// Vreme preostalo do isteka aktivne parking sesije; osvezava se na svakih 15 s bez ponovnog ucitavanja stranice.
const remainingLabels = document.querySelectorAll(".remaining[data-expires-at]");

function formatRemaining(milliseconds) {
    const totalMinutes = Math.ceil(milliseconds / 60000);
    if (totalMinutes <= 1) return "ističe za manje od minut";
    const hours = Math.floor(totalMinutes / 60);
    const minutes = totalMinutes % 60;
    if (hours === 0) return `ističe za ${minutes} min`;
    return minutes === 0 ? `ističe za ${hours} h` : `ističe za ${hours} h ${minutes} min`;
}

function updateRemaining() {
    const now = Date.now();
    remainingLabels.forEach((label) => {
        const left = Number(label.dataset.expiresAt) - now;
        label.textContent = left > 0 ? `(${formatRemaining(left)})` : "(istekla, osvežite stranicu)";
        label.classList.toggle("soon", left > 0 && left <= 5 * 60000);
    });
}

if (remainingLabels.length > 0) {
    updateRemaining();
    setInterval(updateRemaining, 15000);
}
