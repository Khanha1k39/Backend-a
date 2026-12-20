package com.cinema.payment.infrastructure.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacSignerTest {

    private final HmacSigner signer = new HmacSigner();

    @Test
    void signAndVerifyValidPayload() {
        String payload = "{\"transactionRef\":\"TXN-123\",\"status\":\"SUCCESS\"}";
        String secret = "super-secret-key";

        String sig = signer.sign(payload, secret);

        assertThat(sig).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(signer.verify(payload, sig, secret)).isTrue();
        assertThat(signer.verify(payload, sig.toUpperCase(), secret)).isTrue();
    }

    @Test
    void verifyRejectsTamperedPayloadOrWrongSecretOrMissingSignature() {
        String payload = "{\"transactionRef\":\"TXN-123\",\"status\":\"SUCCESS\"}";
        String secret = "super-secret-key";
        String sig = signer.sign(payload, secret);

        assertThat(signer.verify(payload + " ", sig, secret)).isFalse();
        assertThat(signer.verify(payload, sig, "wrong-secret")).isFalse();
        assertThat(signer.verify(payload, null, secret)).isFalse();
        assertThat(signer.verify(payload, "   ", secret)).isFalse();
        assertThat(signer.verify(payload, "deadbeef", secret)).isFalse();
    }

    @Test
    void signRejectsNullInputs() {
        assertThatThrownBy(() -> signer.sign(null, "secret"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> signer.sign("payload", null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
