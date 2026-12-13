package rs.sep.parking.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.time.ZoneId;

/**
 * Vremena se u bazi cuvaju u UTC-u, a korisniku se prikazuju u lokalnoj vremenskoj zoni parkinga
 * (inace bi "vazi do 22:37" bilo sat vremena manje od stvarnog vremena u Srbiji).
 */
@ControllerAdvice
public class TimeZoneAdvice {

    private final ZoneId zone;

    public TimeZoneAdvice(@Value("${parking.time-zone:Europe/Belgrade}") String zone) {
        this.zone = ZoneId.of(zone);
    }

    @ModelAttribute("timeZone")
    public ZoneId timeZone() {
        return zone;
    }
}
