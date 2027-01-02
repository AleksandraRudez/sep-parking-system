package rs.sep.psp.plugin.crypto;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import rs.sep.psp.payment.PaymentService;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Prati uplate na mrezi. Cita redom sve blokove koji imaju dovoljno potvrda, od bloka u kome je placanje napravljeno.
 * <p>
 * Pozicija se cuva u bazi, pa PSP posle pada nastavlja gde je stao. I istek se odredjuje po vremenu blokova, a ne po
 * satu PSP-a: dok mreza nije procitana do roka, placanje se ne proglasava neuspelim.
 */
@Component
public class CryptoPaymentWatcher {

    private static final Logger log = LoggerFactory.getLogger(CryptoPaymentWatcher.class);
    /** Najvise blokova u jednom prolazu (posle duzeg prekida ostatak se cita u sledecim). */
    private static final int MAX_BLOCKS_PER_RUN = 25;

    private final CryptoPaymentRepository payments;
    private final EthereumClient ethereum;
    private final PaymentService paymentService;
    private final CryptoProperties props;

    public CryptoPaymentWatcher(CryptoPaymentRepository payments, EthereumClient ethereum,
                                PaymentService paymentService, CryptoProperties props) {
        this.payments = payments;
        this.ethereum = ethereum;
        this.paymentService = paymentService;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "${psp.crypto.scan-interval:5s}", initialDelayString = "5s")
    public void run() {
        try {
            scan();
        } catch (RuntimeException e) {
            log.warn("Pregled kripto uplata nije uspeo, nastavlja se u sledecem prolazu: {}", e.getMessage());
        }
    }

    void scan() {
        List<CryptoPayment> waiting = new ArrayList<>(payments.findByStatus(CryptoPaymentStatus.WAITING));
        if (waiting.isEmpty()) {
            return;
        }
        // Poslednji blok koji vec ima trazeni broj potvrda (i sam blok se racuna kao jedna)
        long confirmed = ethereum.latestBlockNumber() - props.confirmations() + 1;
        long from = waiting.stream().mapToLong(CryptoPayment::getNextBlock).min().orElseThrow();
        long to = Math.min(confirmed, from + MAX_BLOCKS_PER_RUN - 1);
        for (long number = from; number <= to && !waiting.isEmpty(); number++) {
            Optional<EthereumClient.Block> block = ethereum.block(number);
            if (block.isEmpty()) {
                return;
            }
            process(block.get(), waiting);
        }
    }

    private void process(EthereumClient.Block block, List<CryptoPayment> waiting) {
        List<UUID> stillWaiting = new ArrayList<>();
        for (CryptoPayment payment : List.copyOf(waiting)) {
            if (payment.getNextBlock() > block.number()) {
                continue;
            }
            boolean late = block.timestamp().isAfter(payment.getExpiresAt().plus(props.lateGrace()));
            Optional<EthereumClient.Transfer> transfer = late ? Optional.empty() : find(block, payment);
            if (transfer.isPresent()) {
                EthereumClient.Transfer t = transfer.get();
                if (payments.confirm(payment.getId(), t.hash(), t.from(), block.number(), block.timestamp()) == 1) {
                    log.info("Kripto uplata {} ETH za transakciju {} potvrdjena: {} (blok {})", payment.amountEth(),
                            payment.getId(), t.hash(), block.number());
                }
                waiting.remove(payment);
                complete(payment.getId());
            } else if (late) {
                if (payments.expire(payment.getId()) == 1) {
                    log.info("Kripto placanje {} je isteklo bez uplate", payment.getId());
                }
                waiting.remove(payment);
                complete(payment.getId());
            } else {
                stillWaiting.add(payment.getId());
            }
        }
        if (!stillWaiting.isEmpty()) {
            payments.advance(stillWaiting, block.number() + 1);
        }
    }

    private Optional<EthereumClient.Transfer> find(EthereumClient.Block block, CryptoPayment payment) {
        return block.transfers().stream()
                .filter(t -> t.valueWei().equals(payment.getAmountWei())
                        && t.to().equalsIgnoreCase(payment.getWalletAddress()))
                .filter(t -> ethereum.succeeded(t.hash()))
                .findFirst();
    }

    /** Ako ovo ne uspe, ishod ostaje upisan, a PSP transakciju zavrsava redovna rekoncilijacija (checkStatus). */
    private void complete(UUID id) {
        try {
            payments.findById(id).flatMap(CryptoPaymentPlugin::outcome).ifPresent(outcome ->
                    paymentService.complete(CryptoPaymentPlugin.CODE, id.toString(), null, outcome));
        } catch (RuntimeException e) {
            log.warn("Ishod kripto placanja {} ce upisati rekoncilijacija: {}", id, e.getMessage());
        }
    }
}
