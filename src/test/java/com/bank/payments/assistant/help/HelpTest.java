package com.bank.payments.assistant.help;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HelpTest {

    // Unusual values, so the test proves they come from the configuration and not from the text
    private static MockEnvironment configuration() {
        return new MockEnvironment()
                .withProperty("payments.transfer.daily-limit", "12345")
                .withProperty("payments.auth.max-login-attempts", "7")
                .withProperty("payments.auth.lock-minutes", "33")
                .withProperty("server.servlet.session.timeout", "21m")
                .withProperty("payments.contact-change.otp-validity-minutes", "11")
                .withProperty("payments.contact-change.max-otp-attempts", "4")
                .withProperty("payments.contact-change.cooling-period-hours", "36")
                .withProperty("payments.contact-change.cooling-period-limit", "7500")
                .withProperty("payments.customer.allowed-email-domains", "example.org,example.net");
    }

    private final HelpDocument document = new HelpDocument(configuration());
    private final HelpSearch search = new HelpSearch(document);

    private String section(String title) {
        return document.sections().stream().filter(s -> s.title().equals(title)).findFirst().orElseThrow().text();
    }

    @Test
    void helpUsesTheConfiguredRules() {
        assertThat(section("Daily transfer limit")).contains("INR 12345 a day");
        assertThat(section("Logging in and account lockout")).contains("After 7 wrong", "for 33 minutes", "after 21m");
        assertThat(section("Changing your email or phone number")).contains("valid for 11", "after 4 wrong");
        assertThat(section("Cooling period after a contact change")).contains("For 36 hours", "above INR 7500");
        assertThat(section("Allowed email domains")).contains("example.org,example.net");
        assertThat(document.sections()).allSatisfy(s -> assertThat(s.text()).doesNotContain("${"));
    }

    @Test
    void missingSettingStopsStartup() {
        assertThatThrownBy(() -> new HelpDocument(new MockEnvironment()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void developerNoteAtTheTopIsNotPartOfTheHelp() {
        assertThat(document.sections()).extracting(HelpSection::title).first().isEqualTo("Transfers");
        assertThat(document.sections()).allSatisfy(s -> assertThat(s.text()).doesNotContain("searchHelp"));
    }

    @Test
    void searchFindsTheBestMatchingSectionsFirst() {
        assertThat(titles("How do I change my phone number?")).first().isEqualTo("Changing your email or phone number");
        assertThat(titles("daily transfer limit")).first().isEqualTo("Daily transfer limit");
        assertThat(titles("why am I locked out")).first().isEqualTo("Logging in and account lockout");
        assertThat(titles("opening accounts")).first().isEqualTo("Opening an account");
    }

    @Test
    void searchReturnsAtMostTheRequestedNumber() {
        assertThat(search.search("account transfer limit email", 3)).hasSize(3);
    }

    @Test
    void searchWithNoUsefulWordsFindsNothing() {
        assertThat(search.search("how can I?", 3)).isEmpty();
        assertThat(search.search("pizza", 3)).isEmpty();
    }

    private List<String> titles(String topic) {
        return search.search(topic, 3).stream().map(HelpSection::title).toList();
    }
}
