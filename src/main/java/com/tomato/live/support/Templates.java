package com.tomato.live.support;

import com.tomato.live.order.Order;
import com.tomato.live.order.OrderDtos.Eta;
import com.tomato.live.support.DelayClassifier.Assessment;

/** Fixed, always-correct answers built only from database facts. Used when the LLM is off, slow or wrong. */
final class Templates {

    private Templates() {
    }

    static String answer(Order order, Assessment delay, Eta eta) {
        String status = switch (order.status()) {
            case PLACED -> order.paid()
                    ? "Your order is placed and paid, and is waiting for the restaurant to accept it."
                    : "Your order is placed and is waiting for payment confirmation.";
            case ACCEPTED -> "The restaurant has accepted your order and is preparing it.";
            case READY -> order.riderId() == null
                    ? "Your food is ready and we are assigning a rider."
                    : "Your food is ready and a rider is heading to the restaurant to pick it up.";
            case PICKED_UP -> "Your rider has picked up your order and is on the way to you.";
            case DELIVERED -> "Your order has been delivered.";
            case CANCELLED -> "Your order was cancelled.";
        };
        StringBuilder text = new StringBuilder(status);
        if (eta != null) {
            long minutes = Math.max(1, Math.round(eta.seconds() / 60.0));
            text.append(" Estimated arrival: about ").append(minutes).append(minutes == 1 ? " minute." : " minutes.");
        }
        if (delay.late()) {
            text.append(" Reason for the delay: ").append(delay.explanation());
        }
        return text.toString();
    }
}
