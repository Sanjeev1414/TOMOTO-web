package com.tomato.live.ops;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/ops")
@Tag(name = "Ops")
public class OpsController {

    private final OpsService ops;

    public OpsController(OpsService ops) {
        this.ops = ops;
    }

    @GetMapping("/invariants")
    @Operation(summary = "Public: live counts of double assignments and capacity violations (all must be 0)")
    public Map<String, Object> invariants() {
        return ops.invariants();
    }

    @GetMapping("/delays")
    @Operation(summary = "Admin: orders counted by delay reason")
    public Map<String, Object> delays() {
        return ops.delays();
    }

    @GetMapping("/decisions")
    @Operation(summary = "Admin: dispatch decision log ('why this rider?'), for one order or the latest 50")
    public Map<String, List<Map<String, Object>>> decisions(@RequestParam(name = "order_id", required = false) UUID orderId) {
        return Map.of("decisions", ops.decisions(orderId));
    }

    @GetMapping("/map")
    @Operation(summary = "Admin: online rider positions and open orders for the live map")
    public Map<String, Object> map() {
        return ops.map();
    }
}
