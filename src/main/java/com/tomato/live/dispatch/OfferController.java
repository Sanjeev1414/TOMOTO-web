package com.tomato.live.dispatch;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.dispatch.OfferRepository.RiderOffer;
import com.tomato.live.dispatch.OfferService.AcceptResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders/{riderId}/offers")
@Tag(name = "Rider offers")
public class OfferController {

    private final OfferService offerService;

    public OfferController(OfferService offerService) {
        this.offerService = offerService;
    }

    @GetMapping
    @Operation(summary = "Pending, not expired offers for this rider")
    public Map<String, List<RiderOffer>> list(@PathVariable UUID riderId, CurrentUser user) {
        return Map.of("offers", offerService.pendingOffers(user, riderId));
    }

    @PostMapping("/{offerId}/accept")
    @Operation(summary = "Accept an offer within 30 seconds. Late = 409 OFFER_EXPIRED. Repeating a successful accept returns the same success.")
    public AcceptResult accept(@PathVariable UUID riderId, @PathVariable UUID offerId, CurrentUser user) {
        return offerService.accept(user, riderId, offerId);
    }

    @PostMapping("/{offerId}/reject")
    @Operation(summary = "Reject a pending offer; the order is offered to the next rider at once")
    public Map<String, Object> reject(@PathVariable UUID riderId, @PathVariable UUID offerId, CurrentUser user) {
        return offerService.reject(user, riderId, offerId);
    }
}
