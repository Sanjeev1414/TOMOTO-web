package com.tomato.live.unit;

import com.tomato.live.common.ApiException;
import com.tomato.live.common.AppProperties;
import com.tomato.live.common.DatabaseUrl;
import com.tomato.live.eval.EvalController;
import com.tomato.live.eval.EvalDtos.ActorsRequest;
import com.tomato.live.order.OrderDtos.ItemLine;
import com.tomato.live.order.OrderDtos.ItemRequest;
import com.tomato.live.order.OrderDtos.LatLng;
import com.tomato.live.order.OrderPricing;
import com.tomato.live.payment.SignatureVerifier;
import com.tomato.live.restaurant.MenuItem;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SmallUnitsTest {

    private static AppProperties props(boolean evalEnabled) {
        return new AppProperties("postgresql://x@h/db", 4, "x".repeat(40), "whsec_aiopen_r2_test", evalEnabled,
                "a@b.c", "", new AppProperties.Dispatch(4, 30, 3000, 20000, 2000, 100),
                new AppProperties.Location(60), new AppProperties.RateLimit(1200, 20, 30, 300),
                new AppProperties.Llm("auto", "", "m", 1000), new AppProperties.Otp(true, 300, 30, 5));
    }

    @Test
    void databaseUrlConvertsNeonStyleUrls() {
        DatabaseUrl url = DatabaseUrl.parse("postgresql://user:p%40ss@ep-x.aws.neon.tech/neondb?sslmode=require&channel_binding=require");
        assertThat(url.jdbcUrl()).isEqualTo("jdbc:postgresql://ep-x.aws.neon.tech:5432/neondb?sslmode=require");
        assertThat(url.username()).isEqualTo("user");
        assertThat(url.password()).isEqualTo("p@ss");
    }

    @Test
    void evalEndpointIsHiddenWhenFlagIsOff() {
        EvalController controller = new EvalController(null, props(false));
        ActorsRequest req = new ActorsRequest(1, 1, 1, new LatLng(12.9, 77.5), 2);
        assertThatThrownBy(() -> controller.actors(req))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(404));
    }

    @Test
    void pricingIgnoresClientPricesAndUsesTheMenu() {
        UUID dosa = UUID.randomUUID();
        List<MenuItem> menu = List.of(new MenuItem(dosa, "Masala Dosa", new BigDecimal("129.00")));
        List<ItemLine> lines = OrderPricing.price(List.of(
                new ItemRequest(dosa, null, 2),
                new ItemRequest(null, "masala dosa", 1),
                new ItemRequest(null, "Unknown thing", 1)), menu);
        assertThat(OrderPricing.total(lines)).isEqualByComparingTo("536.00"); // 258 + 129 + 149
    }

    @Test
    void signatureVerifierAcceptsValidAndRejectsTamperedOrOld() throws Exception {
        Instant now = Instant.parse("2026-12-21T12:00:00Z");
        SignatureVerifier verifier = new SignatureVerifier(props(true), Clock.fixed(now, ZoneOffset.UTC));
        byte[] body = "{\"id\":\"evt_1\"}".getBytes(StandardCharsets.UTF_8);
        long t = now.getEpochSecond();
        verifier.verify("t=" + t + ",v1=" + sign(t, body), body);

        byte[] tampered = "{\"id\":\"evt_2\"}".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> verifier.verify("t=" + t + ",v1=" + sign(t, body), tampered))
                .hasMessageContaining("does not match");
        long old = t - 301;
        assertThatThrownBy(() -> verifier.verify("t=" + old + ",v1=" + sign(old, body), body))
                .hasMessageContaining("5 minute");
        assertThatThrownBy(() -> verifier.verify(null, body)).hasMessageContaining("required");
    }

    private static String sign(long t, byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_aiopen_r2_test".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((t + ".").getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(mac.doFinal(body));
    }
}
