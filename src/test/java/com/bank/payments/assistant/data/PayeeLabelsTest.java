package com.bank.payments.assistant.data;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PayeeLabelsTest {

    @Test
    void labelsAreGivenInOrderOfFirstAppearance() {
        PayeeLabels labels = new PayeeLabels();

        assertThat(labels.labelFor("100000005173")).isEqualTo("Payee 1");
        assertThat(labels.labelFor("100000002958")).isEqualTo("Payee 2");
        assertThat(labels.labelFor("100000005173")).isEqualTo("Payee 1");
    }

    @Test
    void labelLookupAcceptsDifferentSpellings() {
        PayeeLabels labels = new PayeeLabels();
        labels.labelFor("100000005173");

        assertThat(labels.accountNumberFor("Payee 1")).contains("100000005173");
        assertThat(labels.accountNumberFor("payee1")).contains("100000005173");
        assertThat(labels.accountNumberFor(" PAYEE 01 ")).contains("100000005173");
        assertThat(labels.accountNumberFor("Payee 2")).isEmpty();
        assertThat(labels.accountNumberFor("100000005173")).isEmpty();
        assertThat(labels.accountNumberFor(null)).isEmpty();
    }

    @Test
    void labelFromAnotherQuestionDoesNotResolve() {
        PayeeLabels first = new PayeeLabels();
        first.labelFor("100000005173");

        PayeeLabels second = new PayeeLabels();
        assertThat(second.accountNumberFor("Payee 1")).isEmpty();
        assertThat(second.detokenize("You paid Payee 1.")).isEqualTo("You paid Payee 1.");
    }

    @Test
    void answerGetsTheMaskedNumberTheDashboardShows() {
        PayeeLabels labels = new PayeeLabels();
        labels.labelFor("100000005173");

        assertThat(labels.detokenize("Yes, you paid Payee 1 twice. Payee 9 and Payee 10 are unknown."))
                .isEqualTo("Yes, you paid account ••5173 twice. Payee 9 and Payee 10 are unknown.");
    }

    @Test
    void toStringShowsNoAccountNumbers() {
        PayeeLabels labels = new PayeeLabels();
        labels.labelFor("100000005173");

        assertThat(labels.toString()).doesNotContain("5173").contains("1 labels");
    }
}
