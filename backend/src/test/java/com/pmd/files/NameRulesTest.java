package com.pmd.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.pmd.common.ApiException;

class NameRulesTest {

    @Test
    void validateTrimsSpaces() {
        assertThat(NameRules.validate("  Meeting notes  ")).isEqualTo("Meeting notes");
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "   ", ".", "..", "a/b", "a\\b", "a:b", "a*b", "a?b", "a\"b", "a<b", "a>b", "a|b", "bell\u0007" })
    void validateRejectsUnusableNames(String name) {
        assertThatThrownBy(() -> NameRules.validate(name))
                .isInstanceOf(ApiException.class)
                .extracting("code").isEqualTo("INVALID_NAME");
    }

    @Test
    void validateRejectsNull() {
        assertThatThrownBy(() -> NameRules.validate(null)).isInstanceOf(ApiException.class);
    }

    @Test
    void validateLengthLimit() {
        assertThat(NameRules.validate("a".repeat(255))).hasSize(255);
        assertThatThrownBy(() -> NameRules.validate("a".repeat(256))).isInstanceOf(ApiException.class);
    }

    @Test
    void fromUploadKeepsOnlyTheFileName() {
        assertThat(NameRules.fromUpload("C:\\fakepath\\report.pdf")).isEqualTo("report.pdf");
        assertThat(NameRules.fromUpload("docs/specs/report.pdf")).isEqualTo("report.pdf");
        assertThat(NameRules.fromUpload("report.pdf")).isEqualTo("report.pdf");
        assertThat(NameRules.fromUpload(null)).isEmpty();
    }

    @Test
    void extension() {
        assertThat(NameRules.extension("Report.PDF")).isEqualTo("pdf");
        assertThat(NameRules.extension("a.tar.gz")).isEqualTo("gz");
        assertThat(NameRules.extension("README")).isEmpty();
        assertThat(NameRules.extension(".gitignore")).isEmpty();
        assertThat(NameRules.extension("trailing.")).isEmpty();
    }

    @Test
    void nextAvailableKeepsAFreeName() {
        assertThat(NameRules.nextAvailable("report.pdf", Set.of("other.pdf"))).isEqualTo("report.pdf");
    }

    @Test
    void nextAvailableCountsUpBeforeTheExtension() {
        assertThat(NameRules.nextAvailable("report.pdf", Set.of("report.pdf"))).isEqualTo("report (1).pdf");
        assertThat(NameRules.nextAvailable("report.pdf", Set.of("report.pdf", "report (1).pdf")))
                .isEqualTo("report (2).pdf");
    }

    @Test
    void nextAvailableIgnoresCase() {
        assertThat(NameRules.nextAvailable("Report.PDF", Set.of("report.pdf"))).isEqualTo("Report (1).PDF");
    }

    @Test
    void nextAvailableSpecialShapes() {
        assertThat(NameRules.nextAvailable("a.tar.gz", Set.of("a.tar.gz"))).isEqualTo("a.tar (1).gz");
        assertThat(NameRules.nextAvailable(".env", Set.of(".env"))).isEqualTo(".env (1)");
        assertThat(NameRules.nextAvailable("README", Set.of("readme"))).isEqualTo("README (1)");
    }

    @Test
    void nextAvailableStaysWithinTheLengthLimit() {
        String longName = "x".repeat(251) + ".pdf"; // exactly 255
        String renamed = NameRules.nextAvailable(longName, Set.of(NameRules.key(longName)));
        assertThat(renamed).hasSize(255).endsWith(" (1).pdf");
    }

    @Test
    void nextAvailableWithAHugeExtension() {
        String name = "a." + "x".repeat(253);
        String renamed = NameRules.nextAvailable(name, Set.of(NameRules.key(name)));
        assertThat(renamed).hasSizeLessThanOrEqualTo(255).endsWith(" (1)");
    }
}
