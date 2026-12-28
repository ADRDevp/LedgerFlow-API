package com.adrdevp.ledgerflow.config;

import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean(name = "fxRestClient")
    public RestClient fxRestClient(LedgerFlowProperties properties) {
        int connectMs = (properties.fx() != null && properties.fx().connectTimeoutMs() > 0)
                ? properties.fx().connectTimeoutMs()
                : 2500;
        int readMs = (properties.fx() != null && properties.fx().readTimeoutMs() > 0)
                ? properties.fx().readTimeoutMs()
                : 3500;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readMs));

        RestClient.Builder builder = RestClient.builder().requestFactory(requestFactory);
        if (properties.fx() != null && properties.fx().apiBaseUrl() != null && !properties.fx().apiBaseUrl().isBlank()) {
            builder.baseUrl(properties.fx().apiBaseUrl().trim().replaceAll("/+$", ""));
        }
        return builder.build();
    }

    @Bean(name = "webhookRestClient")
    public RestClient webhookRestClient() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(requestFactory).build();
    }
}
