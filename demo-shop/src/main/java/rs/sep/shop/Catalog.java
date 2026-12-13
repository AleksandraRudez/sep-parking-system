package rs.sep.shop;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Proizvodi i cene test prodavca. Cena se uvek uzima odavde, na serveru: kupac iz browsera salje samo
 * sifru proizvoda, pa izmena forme (inspect element, Postman) ne moze da promeni iznos koji ide PSP-u.
 * Tri valute pokazuju da PSP i banka rade sa razlicitim valutama.
 */
@Component
public class Catalog {

    public record Product(String code, String name, BigDecimal price, String currency) {
    }

    private final List<Product> products = List.of(
            new Product("PARK-2H", "Parking karta - Zona 1, 2h", new BigDecimal("200.00"), "RSD"),
            new Product("PARK-DAN", "Dnevna parking karta", new BigDecimal("12.50"), "EUR"),
            new Product("PARK-MES", "Mesecna parking karta", new BigDecimal("45.00"), "USD"));

    public List<Product> all() {
        return products;
    }

    public Optional<Product> find(String code) {
        return products.stream().filter(p -> p.code().equals(code)).findFirst();
    }
}
