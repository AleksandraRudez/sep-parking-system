package rs.sep.psp.merchant.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CryptoWalletRequest(
        @NotNull @Pattern(regexp = "(?!0x0{40})0x[0-9a-fA-F]{40}",
                message = "mora biti Ethereum adresa (0x i 40 heksadecimalnih znakova)") String cryptoWalletAddress) {
}
