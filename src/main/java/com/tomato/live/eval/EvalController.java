package com.tomato.live.eval;

import com.tomato.live.common.ApiException;
import com.tomato.live.common.AppProperties;
import com.tomato.live.eval.EvalDtos.ActorsRequest;
import com.tomato.live.eval.EvalDtos.ActorsResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Test hook for the graders. Exists only when EVAL_ENABLED=true; otherwise it answers 404 like any unknown URL. */
@RestController
@Tag(name = "Eval (test hooks)")
public class EvalController {

    private final EvalService evalService;
    private final AppProperties props;

    public EvalController(EvalService evalService, AppProperties props) {
        this.evalService = evalService;
        this.props = props;
    }

    @PostMapping("/api/eval/actors")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create test riders, restaurants and customers near a point, with tokens. Needs EVAL_ENABLED=true.")
    public ActorsResponse actors(@Valid @RequestBody ActorsRequest body) {
        if (!props.evalEnabled()) {
            throw ApiException.notFound("NOT_FOUND", "No endpoint POST /api/eval/actors");
        }
        return evalService.create(body);
    }
}
