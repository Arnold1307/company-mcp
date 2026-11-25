package de.papplic.ccr.config;

import de.papplic.ccr.ai.AiProperties;
import de.papplic.ccr.ai.InternalAiGatewayHeaders;
import de.papplic.ccr.ai.InternalAiGatewayProperties;
import de.papplic.ccr.discover.GitProviderConfiguration;
import de.papplic.ccr.eval.EvalProperties;
import de.papplic.ccr.governance.GitLabProperties;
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
