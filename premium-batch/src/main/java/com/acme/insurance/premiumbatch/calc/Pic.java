package com.acme.insurance.premiumbatch.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A COBOL numeric PICTURE such as {@code S9(09)V99}: {@code integerDigits} before the implied
 * decimal point, {@code scale} after it. Storing a value applies COBOL receiving-field rules:
 * excess decimals are truncated (or rounded HALF_UP for ROUNDED), excess leading digits are
 * silently lost (no ON SIZE ERROR), and unsigned fields drop the sign.
 */
public record Pic(int integerDigits, int scale, boolean signed) {

    public static final Pic S9_09V99 = new Pic(9, 2, true);
    public static final Pic S9_07V99 = new Pic(7, 2, true);
    public static final Pic S9_01V9999 = new Pic(1, 4, true);
    public static final Pic S9_03V9999 = new Pic(3, 4, true);
    public static final Pic S9_07V9999 = new Pic(7, 4, true);
    public static final Pic S9_03V99 = new Pic(3, 2, true);
    public static final Pic U9_07 = new Pic(7, 0, false);
    public static final Pic U9_09V99 = new Pic(9, 2, false);

    /** COMPUTE / MOVE without ROUNDED: truncate to the PIC scale. */
    public BigDecimal store(BigDecimal value) {
        return fit(value, RoundingMode.DOWN);
    }

    /** COMPUTE ... ROUNDED: round half away from zero to the PIC scale. */
    public BigDecimal storeRounded(BigDecimal value) {
        return fit(value, RoundingMode.HALF_UP);
    }

    /** Bytes the field occupies as USAGE COMP-3 (packed decimal). */
    public int packedBytes() {
        return (integerDigits + scale) / 2 + 1;
    }

    private BigDecimal fit(BigDecimal value, RoundingMode mode) {
        BigDecimal v = value.setScale(scale, mode).remainder(BigDecimal.TEN.pow(integerDigits));
        if (!signed) {
            v = v.abs();
        }
        return v.setScale(scale);
    }
}
