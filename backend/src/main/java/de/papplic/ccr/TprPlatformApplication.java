package de.papplic.ccr;

import de.papplic.ccr.gateway.GatewayProviderProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(GatewayProviderProperties.class)
public class TprPlatformApplication {
    public static void main(String[] args) {
        SpringApplication.run(TprPlatformApplication.class, args);
    }
}
