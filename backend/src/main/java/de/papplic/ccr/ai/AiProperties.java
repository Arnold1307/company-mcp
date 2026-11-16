package de.papplic.ccr.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.Map;

@ConfigurationProperties("kanon.ai")
public record AiProperties(
        DataBoundary maxDataBoundary,
        Budget budget,
        Map<String, Provider> providers,
        Map<String, Route> routes
) {
    public AiProperties {
        if (maxDataBoundary == null) maxDataBoundary = DataBoundary.EXTERNAL;
        if (budget == null) budget = new Budget(new BigDecimal("20"), new BigDecimal("2"));
        if (providers == null) providers = Map.of();
        if (routes == null) routes = Map.of();
    }

    public record Budget(BigDecimal dailyTotalEur, BigDecimal dailyPerUserEur) {}

    public record Price(BigDecimal inputPerMillion, BigDecimal outputPerMillion) {}

    public record Provider(
            ProviderType type,
            String baseUrl,
            String apiKey,
            DataBoundary dataBoundary,
            Map<String, Price> prices
    ) {
        public Provider {
            if (dataBoundary == null) dataBoundary = DataBoundary.EXTERNAL;
            if (prices == null) prices = Map.of();
        }
    }

    public record Route(
            String provider,
            String model,
            Double temperature,
            Integer maxTokens,
            Integer timeoutSeconds,
            String fallbackProvider,
            String fallbackModel
    ) {}
}
