package com.tomato.live.support;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.support.SupportDtos.AskRequest;
import com.tomato.live.support.SupportDtos.AskResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "AI support")
public class SupportController {

    private final SupportService support;

    public SupportController(SupportService support) {
        this.support = support;
    }

    @PostMapping("/api/support/ask")
    @Operation(summary = "Ask 'where is my order?' or 'why is it late?'. Body: {\"order_id\": \"...\", \"question\": \"...\"}. "
            + "status, delay_reason and eta come from the database; only 'answer' is written by the LLM (with a template fallback).")
    public AskResponse ask(@Valid @RequestBody AskRequest body, CurrentUser user) {
        return support.ask(user, body);
    }
}
