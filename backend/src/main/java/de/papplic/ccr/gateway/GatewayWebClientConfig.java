package de.papplic.ccr.gateway;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

@Configuration
public class GatewayWebClientConfig {

    @Bean
    WebClient.Builder gatewayWebClientBuilder() {
        return WebClient.builder();
    }
}
