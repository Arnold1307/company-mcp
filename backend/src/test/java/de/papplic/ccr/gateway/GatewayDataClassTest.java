package de.papplic.ccr.gateway;

import de.papplic.ccr.models.DataClassification;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayDataClassTest {

    @Test
    void parseHeader_missingDefaultsToConfidential() {
        assertThat(GatewayDataClass.parseHeader(null)).isEqualTo(DataClassification.CONFIDENTIAL);
        assertThat(GatewayDataClass.parseHeader("  ")).isEqualTo(DataClassification.CONFIDENTIAL);
    }

    @ParameterizedTest
    @CsvSource({
            "oeffentlich, PUBLIC",
            "intern, INTERNAL",
            "vertraulich, CONFIDENTIAL",
            "personenbezogen, RESTRICTED",
            "PUBLIC, PUBLIC",
            "INTERNAL, INTERNAL",
            "CONFIDENTIAL, CONFIDENTIAL",
            "RESTRICTED, RESTRICTED"
    })
    void parseHeader_mapsGermanAndEnglish(String header, DataClassification expected) {
        assertThat(GatewayDataClass.parseHeader(header)).isEqualTo(expected);
    }
}
