package com.acme.insurance.premiumbatch.calc;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Characterization of COMP-3 / DISPLAY numeric storage as PREMBAT uses it. */
class PicTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @Test
    void storeWithoutRoundedTruncatesLowOrderDigits() {
        // COMPUTE without ROUNDED: excess decimal places are dropped, never rounded.
        assertThat(Pic.S9_07V99.store(d("4.32075"))).isEqualTo(d("4.32"));
        assertThat(Pic.S9_07V99.store(d("0.0455"))).isEqualTo(d("0.04"));
        assertThat(Pic.S9_07V99.store(d("0.0499999"))).isEqualTo(d("0.04"));
        assertThat(Pic.S9_07V99.store(d("-0.0455"))).isEqualTo(d("-0.04"));
    }

    @Test
    void storeRoundedIsHalfUp() {
        // COMPUTE ... ROUNDED: half away from zero (HALF_UP); PREMBAT itself never uses it.
        assertThat(Pic.S9_07V99.storeRounded(d("0.0455"))).isEqualTo(d("0.05"));
        assertThat(Pic.S9_07V99.storeRounded(d("0.0449"))).isEqualTo(d("0.04"));
        assertThat(Pic.S9_07V99.storeRounded(d("0.045"))).isEqualTo(d("0.05"));
        assertThat(Pic.S9_07V99.storeRounded(d("-0.045"))).isEqualTo(d("-0.05"));
    }

    @Test
    void storeTruncatesHighOrderDigitsOnOverflow() {
        // No ON SIZE ERROR clause: leading digits that do not fit are silently lost.
        assertThat(Pic.S9_09V99.store(d("1234567890.12"))).isEqualTo(d("234567890.12"));
        assertThat(Pic.S9_07V99.store(d("98765432.10"))).isEqualTo(d("8765432.10"));
        assertThat(Pic.S9_09V99.store(d("-1234567890.129"))).isEqualTo(d("-234567890.12"));
        assertThat(Pic.S9_09V99.store(d("1000000000.00"))).isEqualTo(d("0.00"));
    }

    @Test
    void storeKeepsPicScale() {
        assertThat(Pic.S9_09V99.store(d("1200")).scale()).isEqualTo(2);
        assertThat(Pic.S9_07V9999.store(d("1200.00"))).isEqualTo(d("1200.0000"));
        assertThat(Pic.S9_01V9999.store(d("0.035"))).isEqualTo(d("0.0350"));
    }

    @Test
    void unsignedPicDropsSign() {
        assertThat(Pic.U9_07.store(d("-3"))).isEqualTo(d("3"));
        assertThat(Pic.U9_07.store(d("12345678"))).isEqualTo(d("2345678"));
    }

    @Test
    void packedSizeMatchesComp3Bytes() {
        // COMP-3: two digits per byte plus a sign nibble.
        assertThat(Pic.S9_09V99.packedBytes()).isEqualTo(6);
        assertThat(Pic.S9_07V99.packedBytes()).isEqualTo(5);
        assertThat(Pic.S9_01V9999.packedBytes()).isEqualTo(3);
    }
}
