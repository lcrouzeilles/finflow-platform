package com.finflow.transaction_service.lab;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LabBreakpointTest {

    @Test
    void toggleIsFixedWhenOff() {
        LabBreakpoint toggle = LabBreakpoint.toggle("consumer.no-dedup", 2, "Skip dedup");

        assertThat(toggle.isFixed(toggle.normalize(" OFF "))).isTrue();
        assertThat(toggle.isFixed(toggle.normalize("on"))).isFalse();
        assertThatThrownBy(() -> toggle.normalize("maybe"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void selectAcceptsOnlyItsOptions() {
        LabBreakpoint select = LabBreakpoint.select(
                "withdraw.lock-strategy", 5, "Lock strategy",
                "pessimistic", "none", "conditional", "optimistic", "pessimistic");

        assertThat(select.normalize("NONE")).isEqualTo("none");
        assertThat(select.isFixed("pessimistic")).isTrue();
        assertThatThrownBy(() -> select.normalize("table"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void selectRequiresTheFixedValueAmongItsOptions() {
        assertThatThrownBy(() -> LabBreakpoint.select("x", 1, "x", "missing", "a", "b"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sliderAcceptsNumbersInItsRange() {
        LabBreakpoint slider = LabBreakpoint.slider("bank.latency-ms", 7, "Latency", 0, 10_000);

        assertThat(slider.normalize("0250")).isEqualTo("250");
        assertThat(slider.isFixed("0")).isTrue();
        assertThatThrownBy(() -> slider.normalize("10001"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> slider.normalize("fast"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void caseMustBeOneOfTheGuidesTen() {
        assertThatThrownBy(() -> LabBreakpoint.toggle("x", 11, "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
