package org.reactome.server.analysis.service.config;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The service sets an English default locale when its configuration is created, as the PDF
 * report's library did before the report was removed. On a JVM whose default is Turkish,
 * "i".toUpperCase() is not "I", and identifiers would no longer match.
 */
public class DefaultLocaleTest {

    @Test
    public void theConfigurationSetsAnEnglishDefaultLocale() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("tr", "TR"));
            new WebConfig();
            assertEquals(Locale.ENGLISH, Locale.getDefault());
            assertEquals("I", "i".toUpperCase());
        } finally {
            Locale.setDefault(before);
        }
    }
}
