package com.adrdevp.ledgerflow.config;

import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    public RestClient fxRestClient(LedgerFlowProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(2500));
        requestFactory.setReadTimeout(Duration.ofMillis(3000));

        RestClient.Builder builder = RestClient.builder().requestFactory(requestFactory);
        if (properties.fx() != null && properties.fx().apiBaseUrl() != null && !properties.fx().apiBaseUrl().isBlank()) {
            builder.baseUrl(properties.fx().apiBaseUrl());
        }
        return builder.build();
    }
}
