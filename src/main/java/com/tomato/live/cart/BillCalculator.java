package com.tomato.live.cart;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure money maths for the cart bill (no database, easy to test). All BigDecimal, 2 decimals.
 * total = subtotal - discount + delivery fee + taxes.
 */
public final class BillCalculator {

    static final BigDecimal BASE_FEE = new BigDecimal("25");
    static final BigDecimal FEE_PER_KM = new BigDecimal("6");
    static final BigDecimal MAX_FEE = new BigDecimal("70");
    static final double FREE_KM = 2.0;
    static final BigDecimal TAX_RATE = new BigDecimal("0.05"); // 5% GST on food after discount

    public record Coupon(String code, String title, String kind, BigDecimal value, BigDecimal maxDiscount,
                         BigDecimal minOrder, boolean firstOrderOnly) {
    }

    /** applied=false comes with a reason the app can show ("Add ₹50 more to use FLAT75"). */
    public record CouponResult(String code, String title, boolean applied, String message) {
    }

    public record Bill(BigDecimal subtotal, BigDecimal discount, BigDecimal deliveryFee, BigDecimal taxes,
                       BigDecimal total, CouponResult coupon) {
    }

    private BillCalculator() {
    }

    public static Bill calculate(BigDecimal subtotal, double distanceM, Coupon coupon, boolean hasPreviousOrder) {
        BigDecimal fee = deliveryFee(distanceM);
        BigDecimal discount = BigDecimal.ZERO;
        CouponResult couponResult = null;
        if (coupon != null) {
            String why = whyNot(coupon, subtotal, hasPreviousOrder);
            if (why == null) {
                switch (coupon.kind()) {
                    case "PERCENT" -> discount = min(percent(subtotal, coupon.value()), coupon.maxDiscount());
                    case "FLAT" -> discount = coupon.value().min(subtotal);
                    case "FREE_DELIVERY" -> fee = BigDecimal.ZERO;
                    default -> { }
                }
            }
            couponResult = new CouponResult(coupon.code(), coupon.title(), why == null,
                    why == null ? savedText(coupon, discount, deliveryFee(distanceM)) : why);
        }
        BigDecimal taxable = subtotal.subtract(discount).max(BigDecimal.ZERO);
        BigDecimal taxes = taxable.multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = taxable.add(fee).add(taxes).setScale(2, RoundingMode.HALF_UP);
        return new Bill(money(subtotal), money(discount), money(fee), taxes, total, couponResult);
    }

    /** ₹25 for the first 2 km, then ₹6 per km, at most ₹70. */
    static BigDecimal deliveryFee(double distanceM) {
        double extraKm = Math.max(0, distanceM / 1000 - FREE_KM);
        BigDecimal fee = BASE_FEE.add(FEE_PER_KM.multiply(BigDecimal.valueOf(Math.ceil(extraKm))));
        return money(fee.min(MAX_FEE));
    }

    /** null = the coupon applies; otherwise the reason it does not. */
    static String whyNot(Coupon c, BigDecimal subtotal, boolean hasPreviousOrder) {
        if (c.firstOrderOnly() && hasPreviousOrder) {
            return c.code() + " is only for your first order";
        }
        if (subtotal.compareTo(c.minOrder()) < 0) {
            return "Add ₹" + c.minOrder().subtract(subtotal).setScale(0, RoundingMode.UP) + " more to use " + c.code();
        }
        return null;
    }

    private static String savedText(Coupon c, BigDecimal discount, BigDecimal normalFee) {
        BigDecimal saved = "FREE_DELIVERY".equals(c.kind()) ? normalFee : discount;
        return "You saved ₹" + saved.setScale(0, RoundingMode.HALF_UP) + " with " + c.code();
    }

    private static BigDecimal percent(BigDecimal amount, BigDecimal pct) {
        return amount.multiply(pct).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal min(BigDecimal a, BigDecimal capOrNull) {
        return capOrNull == null ? a : a.min(capOrNull);
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
