// Placanje iz novcanika. Ova stranica samo salje uplatu i prikazuje stanje; ishod utvrdjuje PSP citanjem mreze.
const root = document.querySelector("#crypto");
const { id, to, value, chainId, network, rpc, explorer, confirmations } = root.dataset;
const expiresAt = Number(root.dataset.expiresAt);
const state = document.querySelector("#state");
const button = document.querySelector("#metamask");
const pay = document.querySelector("#pay");
// Pamti se poslata uplata, da osvezavanje stranice ne bi ponudilo jos jedno placanje
const storageKey = `crypto-${id}`;

function showSent(hash) {
    pay.hidden = true;
    state.textContent = `Uplata je poslata. Čeka se ${confirmations} potvrde mreže (obično do jednog minuta). `;
    const link = document.createElement("a");
    link.href = `${explorer}/tx/${hash}`;
    link.target = "_blank";
    link.rel = "noopener";
    link.textContent = "Prikaži transakciju";
    state.append(link);
}

async function switchNetwork() {
    try {
        await window.ethereum.request({ method: "wallet_switchEthereumChain", params: [{ chainId }] });
    } catch (error) {
        // 4902: novcanik ne poznaje ovu mrezu
        if (error.code !== 4902 && error.data?.originalError?.code !== 4902) throw error;
        await window.ethereum.request({
            method: "wallet_addEthereumChain",
            params: [{
                chainId, chainName: network, rpcUrls: [rpc], blockExplorerUrls: [explorer],
                nativeCurrency: { name: "Ether", symbol: "ETH", decimals: 18 },
            }],
        });
    }
}

button.addEventListener("click", async () => {
    if (!window.ethereum) {
        state.textContent = "MetaMask nije pronađen u ovom browseru. Instalirajte ga ili platite telefonom preko QR koda.";
        return;
    }
    button.disabled = true;
    state.textContent = "Potvrdite plaćanje u MetaMask-u...";
    try {
        const [from] = await window.ethereum.request({ method: "eth_requestAccounts" });
        await switchNetwork();
        const hash = await window.ethereum.request({ method: "eth_sendTransaction", params: [{ from, to, value }] });
        localStorage.setItem(storageKey, hash);
        showSent(hash);
    } catch (error) {
        button.disabled = false;
        state.textContent = error.code === 4001
            ? "Plaćanje je otkazano u MetaMask-u. Možete pokušati ponovo."
            : `Plaćanje nije poslato: ${error.message}`;
    }
});

document.querySelectorAll("[data-copy]").forEach((copy) => copy.addEventListener("click", async () => {
    await navigator.clipboard.writeText(document.getElementById(copy.dataset.copy).textContent);
    copy.textContent = "Kopirano";
}));

const sentHash = localStorage.getItem(storageKey);
if (sentHash) showSent(sentHash);

function tick() {
    const left = Math.max(0, expiresAt - Date.now());
    const seconds = Math.floor(left / 1000);
    document.querySelector("#countdown").textContent =
        `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
    if (left === 0 && !pay.hidden) {
        pay.hidden = true;
        state.textContent = "Rok za plaćanje je istekao, ne šaljite uplatu. Ako ste je već poslali, sačekajte proveru.";
    }
}
tick();
setInterval(tick, 1000);

setInterval(async () => {
    try {
        const response = await fetch(`/checkout/crypto/${id}/status`);
        const { returnUrl } = await response.json();
        if (returnUrl) window.location.href = returnUrl;
    } catch {
        // PSP trenutno nije dostupan; proba se ponovo u sledecem krugu
    }
}, 4000);
