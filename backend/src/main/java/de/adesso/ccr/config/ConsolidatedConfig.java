package de.adesso.ccr.config;

import de.adesso.ccr.ai.AiProperties;
import de.adesso.ccr.ai.InternalAiGatewayHeaders;
import de.adesso.ccr.ai.InternalAiGatewayProperties;
import de.adesso.ccr.discover.GitProviderConfiguration;
import de.adesso.ccr.eval.EvalProperties;
import de.adesso.ccr.governance.GitLabProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties({
        AiProperties.class,
        InternalAiGatewayProperties.class,
        EvalProperties.class,
        GitLabProperties.class,
        GitProviderConfiguration.class
})
public class ConsolidatedConfig {

    @Bean
    Clock systemClock() {
        return Clock.systemUTC();
    }

    @Bean
    RestClientCustomizer internalAiGatewayRestClientCustomizer(InternalAiGatewayHeaders headers) {
        return headers.restClientCustomizer();
    }
}
