package com.tomato.live.support;

import com.tomato.live.auth.CurrentUser;
import com.tomato.live.auth.Role;
import com.tomato.live.common.ApiException;
import com.tomato.live.common.AppProperties;
import com.tomato.live.order.Order;
import com.tomato.live.order.OrderDtos.Eta;
import com.tomato.live.order.OrderRepository;
import com.tomato.live.support.DelayClassifier.Assessment;
import com.tomato.live.support.SupportDtos.AskRequest;
import com.tomato.live.support.SupportDtos.AskResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * POST /api/support/ask. order_id, status, delay_reason and eta in the response come from the DATABASE;
 * only the sentence in "answer" may come from the LLM, and only if AnswerGuard accepts it.
 * Slow, failing, or inconsistent LLM -> fixed template answer built from the same facts.
 */
@Service
public class SupportService {

    private static final Logger log = LoggerFactory.getLogger(SupportService.class);

    private final SupportTools tools;
    private final SupportLlm llm;
    private final OrderRepository orders;
    private final long timeoutMs;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public SupportService(SupportTools tools, SupportLlm llm, OrderRepository orders, AppProperties props) {
        this.tools = tools;
        this.llm = llm;
        this.orders = orders;
        this.timeoutMs = props.llm().timeoutMs();
    }

    public AskResponse ask(CurrentUser user, AskRequest req) {
        Order order = tools.authorizedOrder(user, resolveOrderId(user, req));
        Assessment delay = tools.assess(order);
        Eta eta = tools.eta(order);
        String template = Templates.answer(order, delay, eta);

        String answer = template;
        String source = "template";
        Optional<String> fromLlm = askLlm(user, order, req.question());
        if (fromLlm.isPresent()) {
            if (AnswerGuard.isConsistent(fromLlm.get(), order.status())) {
                answer = fromLlm.get();
                source = "llm";
            } else {
                log.warn("LLM answer contradicted the real status {} for order {}; using template", order.status(), order.id());
            }
        }
        return new AskResponse(answer, order.id(), order.status().name(), delay.reason().name(),
                eta == null ? null : eta.seconds(), delay.explanation(), source);
    }

    private Optional<String> askLlm(CurrentUser user, Order order, String question) {
        if (!llm.enabled()) {
            return Optional.empty();
        }
        SupportLlm.ToolRunner runner = (toolName, orderId) -> tools.run(user, toolName, orderId);
        CompletableFuture<Optional<String>> future =
                CompletableFuture.supplyAsync(() -> llm.answer(order.id(), question, runner), executor);
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn("LLM timed out after {} ms; using template", timeoutMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("LLM failed ({}); using template", e.getMessage());
        }
        return Optional.empty();
    }

    /** No order_id given: a customer means their most recent order. */
    private UUID resolveOrderId(CurrentUser user, AskRequest req) {
        if (req.orderId() != null) {
            return req.orderId();
        }
        if (user.is(Role.CUSTOMER)) {
            return orders.latestForCustomer(user.id()).map(Order::id)
                    .orElseThrow(() -> ApiException.notFound("ORDER_NOT_FOUND", "You have no orders yet"));
        }
        throw ApiException.badRequest("VALIDATION_ERROR", "order_id is required");
    }
}
